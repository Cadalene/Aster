package com.example.dengbaoevidence.data

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ProjectPackageImporterTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private lateinit var database: EvidenceDatabase
  private lateinit var repository: DataRepository
  private lateinit var directory: File
  private lateinit var original: File
  private var project = 0L
  private var device = 0L
  private var item = 0L
  private val dao get() = database.evidenceDao()
  private val originals get() = File(directory, "originals").apply { mkdirs() }

  @Before fun setup() = runBlocking {
    directory = File(context.cacheDir, "project_import_test_${System.nanoTime()}").apply { mkdirs() }
    original = File(directory, "source.png")
    val bitmap = Bitmap.createBitmap(12, 10, Bitmap.Config.ARGB_8888)
    original.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    bitmap.recycle()
    original.setLastModified(1_000)
    database = Room.inMemoryDatabaseBuilder(context, EvidenceDatabase::class.java).build()
    repository = DataRepository(database)
    val template = repository.createDeviceType("防火墙")
    repository.addTemplateItem(template, "核查项")
    project = repository.createProject("目标项目")
    device = repository.createDevice(project, "FW", template)
    item = requireNotNull(dao.getDeviceWithItems(device)).items.first { it.item.name == "核查项" }.item.id
  }

  @After fun teardown() { database.close(); directory.deleteRecursively() }

  private fun incoming(): ProjectExportData {
    val sourceItem = EvidenceItemEntity(100, 50, "核查项", 5, true, 3, false, false,
      isCompliant = false, note = "导入备注", updatedAt = 200, verificationMethod = "来源配置")
    val photos = listOf(PhotoEntity(1000, 100, original.path, 100, 0, ProjectPackageImporter.sha256(original)),
      PhotoEntity(1001, 100, original.path, 100, 1, ProjectPackageImporter.sha256(original)))
    return ProjectExportData(ProjectEntity(9, "来源项目", 1), listOf(
      DeviceWithItems(DeviceEntity(50, 9, "FW", "防火墙", 100), listOf(
        EvidenceItemWithPhotos(sourceItem, photos),
        EvidenceItemWithPhotos(sourceItem.copy(id = 101, name = "新增核查项", displayOrder = 6), emptyList()),
      )),
      DeviceWithItems(DeviceEntity(51, 9, "未选择的设备", "交换机", 100), listOf(
        EvidenceItemWithPhotos(sourceItem.copy(id = 102, deviceId = 51), emptyList()),
      )),
    ))
  }

  private fun archive(data: ProjectExportData = incoming()): ProjectImportArchive {
    val zip = File(directory, "package_${System.nanoTime()}.zip")
    ProjectPackageExporter.export(context, data, zip)
    return ProjectPackageImporter.read(zip)
  }
  private suspend fun localItem() = requireNotNull(dao.getDeviceWithItems(device)).items.first { it.item.id == item }
  private fun rewrite(file: File, replace: (String, ByteArray) -> ByteArray?): File {
    val output = File(directory, "changed_${System.nanoTime()}.zip")
    ZipFile(file).use { source -> ZipOutputStream(output.outputStream()).use { zip ->
      source.entries().asSequence().forEach { entry ->
        val data = replace(entry.name, source.getInputStream(entry).use { it.readBytes() })
        if (data != null) { zip.putNextEntry(ZipEntry(entry.name)); zip.write(data); zip.closeEntry() }
      }
    } }
    return output
  }

  @Test fun partialImportPreservesRecordedConclusionAndConfigAndIsIdempotent() = runBlocking {
    val beforeBytes = original.readBytes()
    val beforeTime = original.lastModified()
    repository.updateNote(item, "本机备注")
    repository.registerPhoto(item, original, ProjectPackageImporter.sha256(original))
    val old = localItem()
    val source = archive()
    val plan = repository.previewProjectImport(project, source, setOf(50))
    assertEquals(1, plan.conflicts.size)
    assertEquals(2, plan.duplicatePhotoCount)
    val first = repository.importProjectPackage(source, plan, ProjectImportMode.COMPLETE, emptySet(), originals)
    assertEquals(0, first.photosAdded)
    assertEquals("本机备注\n\n导入备注", localItem().item.note)
    assertEquals(EvidenceConclusion.COMPLIANT, localItem().item.conclusion)
    assertEquals(old.item.isKeyScreenshot, localItem().item.isKeyScreenshot)
    assertEquals(old.item.displayOrder, localItem().item.displayOrder)
    assertEquals(old.item.verificationMethod, localItem().item.verificationMethod)
    assertTrue(requireNotNull(dao.getDeviceWithItems(device)).items.first { it.item.name == "新增核查项" }.item.isTemporary)
    assertFalse(dao.getDevices(project).any { it.device.name == "未选择的设备" })
    val snapshot = repository.getProjectExportData(project)
    val second = repository.previewProjectImport(project, source, setOf(50))
    repository.importProjectPackage(source, second, ProjectImportMode.COMPLETE, emptySet(), originals)
    assertEquals(snapshot, repository.getProjectExportData(project))
    assertArrayEquals(beforeBytes, original.readBytes())
    assertEquals(beforeTime, original.lastModified())
  }

  @Test fun explicitConflictChoiceChangesOnlySelectedConclusion() = runBlocking {
    repository.updateNote(item, "保留备注")
    val source = archive()
    val plan = repository.previewProjectImport(project, source, setOf(50))
    repository.importProjectPackage(source, plan, ProjectImportMode.COMPLETE, setOf(SourceItemKey(50, 100)), originals)
    assertEquals(EvidenceConclusion.NON_COMPLIANT, localItem().item.conclusion)
    assertEquals("保留备注\n\n导入备注", localItem().item.note)
    assertEquals(1, localItem().photos.size)
    assertArrayEquals(original.readBytes(), File(localItem().photos.single().path).readBytes())
  }

  @Test fun conclusionOnlyLocalChangeIsProtectedUnlessExplicitlyChanged() = runBlocking {
    repository.updateConclusion(item, EvidenceConclusion.NOT_APPLICABLE)
    val source = archive()
    val plan = repository.previewProjectImport(project, source, setOf(50))
    assertEquals(1, plan.conflicts.size)
    repository.importProjectPackage(source, plan, ProjectImportMode.COMPLETE, emptySet(), originals)
    assertEquals(EvidenceConclusion.NOT_APPLICABLE, localItem().item.conclusion)
    assertEquals("导入备注", localItem().item.note)
    val next = repository.previewProjectImport(project, source, setOf(50))
    repository.importProjectPackage(source, next, ProjectImportMode.COMPLETE, setOf(SourceItemKey(50,100)), originals)
    assertEquals(EvidenceConclusion.NON_COMPLIANT, localItem().item.conclusion)
  }

  @Test fun emptyIncomingCannotClearManualFailure() = runBlocking {
    repository.updateConclusion(item, EvidenceConclusion.NON_COMPLIANT)
    val data = incoming()
    val first = data.devices.first()
    val row = first.items.first()
    val blank = row.copy(item = row.item.copy(isCompliant = true, note = ""), photos = emptyList())
    val source = archive(data.copy(devices = listOf(first.copy(items = listOf(blank)))))
    val plan = repository.previewProjectImport(project, source, setOf(50))
    assertTrue(plan.conflicts.isEmpty())
    repository.importProjectPackage(source, plan, ProjectImportMode.COMPLETE, emptySet(), originals)
    assertEquals(EvidenceConclusion.NON_COMPLIANT, localItem().item.conclusion)
  }

  @Test fun restoresMissingFileWithoutDuplicatingPhotoIdentity() = runBlocking {
    val local = File(directory, "missing.png")
    original.copyTo(local)
    val photoId = repository.commitCapture(item, local)
    assertEquals(photoId, repository.commitCapture(item, local))
    assertFalse(repository.discardCapture(local))
    val another = File(directory, "another.png")
    original.copyTo(another)
    val secondId = repository.commitCapture(item, another)
    another.writeText("damaged")
    assertTrue(local.delete())
    val source = archive()
    val plan = repository.previewProjectImport(project, source, setOf(50))
    assertEquals(1, plan.repairs.size)
    val result = repository.importProjectPackage(source, plan, ProjectImportMode.COMPLETE, emptySet(), originals)
    assertEquals(2, result.photosRestored)
    val restored = localItem().orderedPhotos
    assertEquals(listOf(photoId, secondId), restored.map { it.id })
    assertEquals(2, restored.map { it.path }.distinct().size)
    restored.forEach { assertArrayEquals(original.readBytes(), File(it.path).readBytes()) }
  }

  @Test fun photosAndNotesModePreservesExistingConclusionAndDefaultsNewItems() = runBlocking {
    repository.updateConclusion(item, EvidenceConclusion.NOT_APPLICABLE)
    val source = archive()
    val plan = repository.previewProjectImport(project, source, setOf(50, 51))
    repository.importProjectPackage(source, plan, ProjectImportMode.PHOTOS_AND_NOTES, emptySet(), originals)
    assertEquals(EvidenceConclusion.NOT_APPLICABLE, localItem().item.conclusion)
    val newItem = requireNotNull(dao.getDeviceWithItems(device)).items.first { it.item.name == "新增核查项" }
    assertEquals(EvidenceConclusion.COMPLIANT, newItem.item.conclusion)
    val newDevice = dao.getDevices(project).first { it.device.name == "未选择的设备" }
    assertTrue(newDevice.items.all { it.item.conclusion == EvidenceConclusion.COMPLIANT })
    assertTrue(newDevice.items.all { !it.item.isTemporary && it.item.verificationMethod == "来源配置" })
  }

  @Test fun failedTransactionRollsBackRecordsAndCleansOnlyNewPhotos() = runBlocking {
    repository.registerPhoto(item, original, ProjectPackageImporter.sha256(original))
    val source = archive(incoming().let { data -> data.copy(devices = data.devices.map { d ->
      d.copy(device = d.device.copy(name = "新增${d.device.name}"))
    }) })
    val plan = repository.previewProjectImport(project, source, setOf(50))
    val snapshot = repository.getProjectExportData(project)
    val before = original.readBytes()
    assertTrue(runCatching {
      repository.importProjectPackage(source, plan, ProjectImportMode.COMPLETE, emptySet(), originals) { throw IOException("模拟提交失败") }
    }.isFailure)
    assertEquals(snapshot, repository.getProjectExportData(project))
    assertTrue(originals.listFiles().orEmpty().isEmpty())
    assertArrayEquals(before, original.readBytes())
  }

  @Test fun stalePreviewAndChangedArchiveRejectBeforeCommitting() = runBlocking {
    val source = archive()
    val plan = repository.previewProjectImport(project, source, setOf(50))
    repository.updateNote(item, "预览后的新备注")
    val snapshot = repository.getProjectExportData(project)
    assertTrue(runCatching { repository.importProjectPackage(source, plan, ProjectImportMode.COMPLETE, emptySet(), originals) }.isFailure)
    assertEquals(snapshot, repository.getProjectExportData(project))
    assertTrue(originals.listFiles().orEmpty().isEmpty())
    val changed = rewrite(source.file) { name, bytes -> if (name.startsWith("originals/")) byteArrayOf(1, 2, 3) else bytes }
    changed.copyTo(source.file, overwrite = true)
    assertTrue(runCatching { repository.importProjectPackage(source, plan, ProjectImportMode.COMPLETE, emptySet(), originals) }.isFailure)
    assertEquals(snapshot, repository.getProjectExportData(project))
  }

  @Test fun rejectsMissingPhotosWrongHashesManifestMismatchTraversalAndBackupZip() = runBlocking {
    val source = archive()
    val missing = rewrite(source.file) { name, bytes -> if (name.startsWith("originals/")) null else bytes }
    val wrongHash = rewrite(source.file) { name, bytes -> if (name == "data.js") bytes.toString(Charsets.UTF_8)
      .replace(ProjectPackageImporter.sha256(original), "a".repeat(64)).toByteArray() else bytes }
    val wrongManifest = rewrite(source.file) { name, bytes -> if (name == "manifest.json") bytes.toString(Charsets.UTF_8)
      .replace("来源项目", "篡改项目").toByteArray() else bytes }
    val traversal = File(directory, "traversal.zip").also { file -> ZipOutputStream(file.outputStream()).use {
      it.putNextEntry(ZipEntry("../bad")); it.write(1); it.closeEntry()
    } }
    val backup = File(directory, "backup.zip").also { file -> ZipOutputStream(file.outputStream()).use {
      it.putNextEntry(ZipEntry("项目/浏览包.zip")); it.write(source.file.readBytes()); it.closeEntry()
    } }
    val snapshot = repository.getProjectExportData(project)
    listOf(missing, wrongHash, wrongManifest, traversal, backup).forEach { file ->
      assertTrue(file.name, runCatching { ProjectPackageImporter.read(file) }.isFailure)
    }
    assertEquals(snapshot, repository.getProjectExportData(project))
  }

  @Test fun orphanRecoveryKeepsReferencedPhotosAndUnrelatedDirectories() = runBlocking {
    val source = archive()
    repository.importProjectPackage(source, repository.previewProjectImport(project, source, setOf(50)), ProjectImportMode.COMPLETE, emptySet(), originals)
    val referenced = File(localItem().photos.single().path)
    val stray = File(referenced.parentFile, "stray.tmp").apply { writeText("unfinished") }
    val orphan = File(originals, "import_00000000-0000-0000-0000-000000000000").apply { mkdirs() }
    File(orphan, "unfinished.png").writeText("unfinished")
    val unrelated = File(originals, "item_unrelated").apply { mkdirs() }
    File(unrelated, "keep").writeText("keep")
    repository.cleanupOrphanedProjectImports(originals)
    assertTrue(referenced.isFile)
    assertFalse(stray.exists())
    assertFalse(orphan.exists())
    assertTrue(File(unrelated, "keep").isFile)
  }

  @Test fun uniqueDeviceAndItemNamesAreCheckedInsideTransactions() = runBlocking {
    val template = repository.createDeviceType("其他类型")
    assertTrue(runCatching { repository.createDevice(project, " fw ", template) }.isFailure)
    val second = repository.createDevice(project, "FW2", template)
    assertTrue(runCatching { repository.renameDevice(second, " FW ") }.isFailure)
    assertTrue(runCatching { repository.addTemporaryEvidenceItem(device, " 核查项 ") }.isFailure)
    repository.addTemporaryEvidenceItem(device, "临时项")
    assertTrue(runCatching { repository.addTemporaryEvidenceItem(device, "临时项") }.isFailure)
  }
}
