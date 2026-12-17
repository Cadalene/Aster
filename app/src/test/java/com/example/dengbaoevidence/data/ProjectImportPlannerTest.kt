package com.example.dengbaoevidence.data

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ProjectImportPlannerTest {
  @get:org.junit.Rule val files = org.junit.rules.TemporaryFolder()

  private fun item(id: Long = 1, name: String = "核查项", photos: List<ProjectImportPhoto> = emptyList()) = ProjectImportItem(
    id, name, 0, true, 2, false, false, false, false, "导入备注", "核查方式", 10, photos,
  )
  private fun photo(id: Long, hash: String) = ProjectImportPhoto(id, "originals/$id.jpg", hash, 1, 10, id.toInt(), "jpg")
  private fun device(id: Long = 1, name: String = "FW", type: String = "防火墙", items: List<ProjectImportItem> = listOf(item())) =
    ProjectImportDevice(id, name, type, 1, true, items)
  private fun archive(vararg devices: ProjectImportDevice) = ProjectImportArchive(File("unused.zip"), 1, "项目", 1, devices.toList())
  private fun local(name: String = "FW", type: String = "防火墙", note: String = "本机备注", photos: List<PhotoEntity> = emptyList()) = DeviceWithItems(
    DeviceEntity(10, 5, name, type, 1), listOf(EvidenceItemWithPhotos(
      EvidenceItemEntity(20, 10, "核查项", 4, false, null, false, false, note = note, updatedAt = 1), photos)),
  )

  @Test fun mergesUniqueNamesAndReportsOnlyRecordedConclusionConflicts() {
    val incoming = archive(device())
    val recorded = ProjectImportPlanner.build(5, incoming, listOf(local()))
    assertEquals(10L, recorded.devices.single().targetDeviceId)
    assertEquals(20L, recorded.items.single().targetItemId)
    assertEquals(1, recorded.conflicts.size)
    val empty = ProjectImportPlanner.build(5, incoming, listOf(local(note = "  ")))
    assertTrue(empty.conflicts.isEmpty())
  }

  @Test fun comparesNormalizedNamesAndKeepsDifferentDeviceTypesSeparate() {
    val matched = ProjectImportPlanner.build(5, archive(device(name = " fw ")), listOf(local()))
    assertEquals(10L, matched.devices.single().targetDeviceId)
    val separate = ProjectImportPlanner.build(5, archive(device(type = "交换机")), listOf(local()))
    assertNull(separate.devices.single().targetDeviceId)
    assertEquals("FW（导入）", separate.devices.single().targetName)
    assertTrue(separate.devices.single().renamedToAvoidDuplicate)
  }

  @Test fun ambiguousHistoricalNamesAreAddedUnderUniqueNamesWithoutMerging() {
    val source = archive(device(), device(2, items = listOf(item(2))))
    val plan = ProjectImportPlanner.build(5, source, listOf(local()))
    assertEquals(listOf("FW（导入）", "FW（导入2）"), plan.devices.map { it.targetName })
    assertTrue(plan.devices.all { it.targetDeviceId == null })
    val duplicates = ProjectImportPlanner.build(5, archive(device(items = listOf(item(), item(2)))), listOf(local()))
    assertEquals(listOf("核查项（导入）", "核查项（导入2）"), duplicates.items.map { it.targetName })
    assertTrue(duplicates.items.all { it.targetItemId == null })
  }

  @Test fun deduplicatesHashesWithinOneItemButNotAcrossItemsOrDevices() {
    val original = files.newFile().apply { writeBytes(byteArrayOf(42)) }
    val hash = ProjectPackageImporter.sha256(original)
    val other = "b".repeat(64)
    val incoming = archive(device(items = listOf(item(photos = listOf(photo(1, hash), photo(2, other), photo(3, other))),
      item(2, "另一个取证项", listOf(photo(4, hash))))), device(2, "另一台设备", items = listOf(item(3, photos = listOf(photo(5, hash))))))
    val plan = ProjectImportPlanner.build(5, incoming, listOf(local(photos = listOf(PhotoEntity(1, 20, original.absolutePath, 1, 0, hash.uppercase())))))
    assertEquals(2, plan.duplicatePhotoCount)
    assertEquals(setOf(2L, 4L, 5L), plan.photosToImport.map { it.photoId }.toSet())
  }

  @Test fun missingEmptyAndSameLengthCorruptOriginalsAreRecoveredNotSkipped() {
    val file = files.newFile().apply { writeBytes(byteArrayOf(1)) }
    val hash = ProjectPackageImporter.sha256(file)
    val row = PhotoEntity(3, 20, file.absolutePath, 1, 0, hash)
    val source = archive(device(items = listOf(item(photos = listOf(photo(1, hash), photo(2, hash))))))
    listOf(byteArrayOf(2), byteArrayOf(), null).forEach { bytes ->
      if (bytes == null) file.delete() else file.writeBytes(bytes)
      val plan = ProjectImportPlanner.build(5, source, listOf(local(photos = listOf(row))))
      assertEquals(mapOf(SourcePhotoKey(1, 1, 1) to listOf(row)), plan.repairs)
      assertEquals(1, plan.photosToImport.size)
      assertEquals(1, plan.duplicatePhotoCount)
    }
  }

  @Test fun protectedConclusionsAndBlankSourcesMatchTheCommitRule() {
    for (localConclusion in EvidenceConclusion.entries) for (incoming in EvidenceConclusion.entries) {
      for (localProof in listOf(false,true)) for (sourceProof in listOf(false,true)) {
        val base = local(note = if (localProof) "本机" else "")
        val original = base.items.single()
        val target = original.copy(item = original.item.copy(
          isCompliant = localConclusion != EvidenceConclusion.NON_COMPLIANT,
          isNotApplicable = localConclusion == EvidenceConclusion.NOT_APPLICABLE))
        val source = item().copy(note = if (sourceProof) "来源" else "",
          isCompliant = incoming != EvidenceConclusion.NON_COMPLIANT,
          isNotApplicable = incoming == EvidenceConclusion.NOT_APPLICABLE)
        val plan = ProjectImportPlanner.build(5, archive(device(items = listOf(source))),
          listOf(base.copy(items = listOf(target))))
        val protected = localProof || localConclusion != EvidenceConclusion.COMPLIANT
        val meaningful = sourceProof || incoming != EvidenceConclusion.COMPLIANT
        assertEquals(protected && meaningful && incoming != localConclusion, plan.conflicts.isNotEmpty())
        assertEquals(!protected && meaningful, target.state.canAcceptIncomingConclusion(source.state))
        assertEquals(meaningful, target.state.canAcceptIncomingConclusion(source.state, true))
      }
    }
  }

  @Test fun notesAppendWithBlankLineAndRepeatedImportsDoNotGrowNotes() {
    assertEquals("甲\n\n乙", appendImportedNote("甲", "乙"))
    assertEquals("甲\n\n乙", appendImportedNote("甲\n\n乙", "乙"))
    assertEquals("甲\n\n乙\n\n丙", appendImportedNote("甲\n\n乙\n\n丙", "乙"))
    assertEquals("乙\n\n甲", appendImportedNote("乙\n\n甲", "乙"))
    assertEquals("甲", appendImportedNote("甲", " \n"))
    assertEquals("乙", appendImportedNote("", "乙"))
    assertEquals("甲\n\n乙\n丙", appendImportedNote("甲", "乙\n丙"))
  }
}
