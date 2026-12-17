package com.example.dengbaoevidence.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class EvidenceEditsRoomTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val db = Room.inMemoryDatabaseBuilder(context, EvidenceDatabase::class.java).build()
  private val repo = DataRepository(db)
  private val dao = db.evidenceDao()
  private val directory = File(context.cacheDir, "evidence_edit_${System.nanoTime()}")
  private var project = 0L
  private lateinit var rows: List<EvidenceItemWithPhotos>
  private val a get() = rows[0].item.id
  private val b get() = rows[1].item.id
  private val c get() = rows[2].item.id

  @Before fun setUp() = runBlocking {
    check(directory.mkdir())
    project = repo.createProject("批量核查")
    val template = repo.createDeviceType("Linux")
    val id = repo.addTemplateItem(template, "有效期")
    repo.updateTemplateItem(id, "有效期", 0, true, 0, "查看配置")
    repo.addTemplateItem(template, "锁定")
    rows = (1..3).map { n ->
      val device = repo.createDevice(project, "主机$n", template)
      dao.getDeviceWithItems(device)!!.orderedItems.first()
    }
  }

  @After fun tearDown() {
    db.close()
    directory.deleteRecursively()
  }

  private suspend fun row(id: Long) = dao.getItemsWithPhotos(listOf(id)).single()
  private suspend fun plan(source: Long? = null) = repo.previewBatchEvidenceUpdate(project,
    rows.first().item.batchGroup("Linux"), setOf(a,b,c), setOf(a,b), "90 天", EvidenceConclusion.NON_COMPLIANT, source)
  private suspend fun add(id: Long, name: String): PhotoEntity {
    val file = File(directory, name).apply { writeText("原图 $name") }
    return dao.getPhoto(repo.registerPhoto(id, file, ProjectPackageImporter.sha256(file)))!!
  }

  @Test fun previewProtectsSourceAndCommitsAndUndoesOnlyBlankRows() = runBlocking {
    repo.updateNote(c, "90 天")
    val original = add(c, "source.jpg")
    val preview = plan(c)
    assertTrue(runCatching { repo.applyBatchEvidenceUpdate(preview, false) }.isFailure)
    assertTrue(runCatching { repo.applyBatchEvidenceUpdate(preview, true, setOf(b)) }.isFailure)
    val change = repo.applyBatchEvidenceUpdate(preview, true)
    assertEquals(2, change.count)
    assertEquals(1, change.skipped)
    for (id in listOf(a,b)) {
      assertEquals("90 天", row(id).item.note)
      assertEquals(EvidenceConclusion.NON_COMPLIANT, row(id).item.conclusion)
      assertTrue(row(id).photos.isEmpty())
    }
    assertEquals(original, row(c).photos.single())
    repo.undoEvidenceEdit(change)
    assertTrue(row(a).canReceiveBatchNote())
    assertTrue(row(b).canReceiveBatchNote())
    assertEquals("90 天", row(c).item.note)
    assertTrue(runCatching { repo.undoEvidenceEdit(change) }.isFailure)
  }

  @Test fun stalePhotoWithoutUpdatedAtChangeAbortsWholeBatch() = runBlocking {
    val preview = plan()
    add(b, "late.jpg")
    assertEquals(rows[1].item.updatedAt, row(b).item.updatedAt)
    assertTrue(runCatching { repo.applyBatchEvidenceUpdate(preview, true) }.isFailure)
    assertEquals(rows.first(), row(a))
    assertEquals("", row(b).item.note)
  }

  @Test fun laterSourceOrManualChangesInvalidatePreviewOrUndo() = runBlocking {
    repo.updateNote(c, "90 天")
    val preview = plan(c)
    repo.updateNote(c, "来源已更新")
    assertTrue(runCatching { repo.applyBatchEvidenceUpdate(preview, true) }.isFailure)
    val edit = repo.applyBatchEvidenceUpdate(plan(), true)
    repo.updateNote(b, "单台修改")
    assertTrue(runCatching { repo.undoEvidenceEdit(edit) }.isFailure)
    assertEquals("90 天", row(a).item.note)
    assertEquals("单台修改", row(b).item.note)
  }

  @Test fun writeFailureOnLastTargetRollsBackEarlierTargets() = runBlocking {
    val preview = plan()
    db.openHelper.writableDatabase.execSQL("""CREATE TRIGGER reject_second BEFORE UPDATE ON evidence_items
      WHEN OLD.id = $b BEGIN SELECT RAISE(ABORT, 'test'); END""")
    assertTrue(runCatching { repo.applyBatchEvidenceUpdate(preview, true) }.isFailure)
    assertEquals(rows[0], row(a))
    assertEquals(rows[1], row(b))
  }

  @Test fun moveAndReorderPreserveOriginalDataIdentityAndDerivedCounts() = runBlocking {
    val dest = dao.getDeviceWithItems(rows.first().item.deviceId)!!.orderedItems[1].item.id
    val original = add(a, "move.jpg")
    val other = add(dest, "keep.jpg")
    assertTrue(runCatching { repo.movePhoto(original.id, row(a), row(b)) }.isFailure)
    val move = repo.movePhoto(original.id, row(a), row(dest))
    assertTrue(row(a).state.needsKeyScreenshot(true))
    assertTrue(row(dest).isRecorded)
    assertEquals(original.copy(evidenceItemId = dest, sortOrder = 1), dao.getPhoto(original.id))
    assertEquals(dest, repo.observePhotoDevice(original.id).first().single().items.single { r ->
      r.photos.any { it.id == original.id }
    }.item.id)
    repo.cleanupOrphanedProjectImports(directory)
    assertEquals(original.sha256, ProjectPackageImporter.sha256(File(original.path)))
    val order = repo.reorderPhotos(row(dest), listOf(original.id, other.id))
    assertEquals(original.copy(evidenceItemId = dest), row(dest).orderedPhotos.first())
    assertEquals(original.sha256, ProjectPackageImporter.sha256(File(original.path)))
    assertTrue(runCatching { repo.undoEvidenceEdit(move) }.isFailure)
    repo.undoEvidenceEdit(order)
    assertEquals(listOf(other.id, original.id), row(dest).orderedPhotos.map { it.id })
    repo.undoEvidenceEdit(move)
    assertEquals(original, row(a).photos.single())
    assertEquals(other, row(dest).photos.single())
    assertFalse(row(a).state.needsKeyScreenshot(true))
    assertEquals(original.sha256, ProjectPackageImporter.sha256(File(original.path)))
  }

  @Test fun orphanSweepUsesReferencesAfterMoveAndNewPhotoBlocksUndo() = runBlocking {
    val dest = dao.getDeviceWithItems(rows.first().item.deviceId)!!.orderedItems[1].item.id
    val imports = File(directory, "import_00000000-0000-0000-0000-000000000000").apply { mkdirs() }
    val file = File(imports, "proof.png").apply { writeText("proof") }
    val photo = repo.registerPhoto(a, file, ProjectPackageImporter.sha256(file))
    val move = repo.movePhoto(photo, row(a), row(dest))
    repo.cleanupOrphanedProjectImports(directory)
    assertTrue(file.isFile)
    add(a, "later.png")
    assertTrue(runCatching { repo.undoEvidenceEdit(move) }.isFailure)
    assertEquals(dest, dao.getPhoto(photo)?.evidenceItemId)
    assertEquals("proof", file.readText())
  }
}
