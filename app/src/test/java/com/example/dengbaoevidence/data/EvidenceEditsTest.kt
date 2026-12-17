package com.example.dengbaoevidence.data

import com.example.dengbaoevidence.ui.main.ItemSaves
import com.example.dengbaoevidence.ui.main.SaveStatus
import org.junit.Assert.*
import org.junit.Test

class EvidenceEditsTest {
  private val item = EvidenceItemEntity(1, 2, "策略", 0, true, 1, false, false, updatedAt = 5, verificationMethod = "A")
  private val blank = EvidenceItemWithPhotos(item, emptyList())
  private val device = DeviceEntity(2, 3, "设备", "Linux", 1)
  private val target = EvidenceSnapshot(device, blank)
  private val photo = PhotoEntity(9, 1, "keep.jpg", 12, 0, "hash")

  @Test fun onlyIdleUnprotectedBlankRowsAreEligible() {
    assertTrue(blank.canReceiveBatchNote())
    assertTrue(blank.copy(item = item.copy(note = " \n")).canReceiveBatchNote())
    assertFalse(blank.canReceiveBatchNote(busy = true))
    assertFalse(blank.copy(photos = listOf(photo)).canReceiveBatchNote())
    listOf(item.copy(note = "已核查"), item.copy(name = " 其他 "), item.copy(isCompliant = false),
      item.copy(isNotApplicable = true), item.copy(excludedFromProgress = true), item.copy(isTemporary = true))
      .forEach { assertFalse(blank.copy(item = it).canReceiveBatchNote()) }
    assertFalse(ItemSaves(note = SaveStatus.SAVED).blocksBatch)
    assertTrue(ItemSaves(note = SaveStatus.SAVING).blocksBatch)
    assertTrue(ItemSaves(conclusion = SaveStatus.SAVING).blocksBatch)
    assertTrue(ItemSaves(photo = SaveStatus.SAVING).blocksBatch)
    assertTrue(ItemSaves(note = SaveStatus.FAILED).blocksBatch)
  }

  @Test fun recordsOnlyTextAndSkipsProtectedUnselectedAndBusyRows() {
    fun row(id: Long) = EvidenceSnapshot(device.copy(id = id), blank.copy(item = item.copy(id = id, deviceId = id)))
    val source = row(4).copy(record = EvidenceItemWithPhotos(
      item.copy(id = 4, deviceId = 4, note = "90 天", isCompliant = false), listOf(photo.copy(evidenceItemId = 4))))
    val plan = buildBatchPlan(3, target.group, listOf(target, source, row(5), row(6)), setOf(1,4,5), "90 天",
      null, source, setOf(5))
    assertEquals(listOf(target), plan.targets)
    assertEquals(3, plan.skipped)
    assertNull(plan.conclusion)
    assertTrue(plan.targets.single().record.photos.isEmpty())
    assertEquals("90 天", plan.note)
  }

  @Test fun rejectsMixedGroupsInvalidSourceAndNotApplicable() {
    fun preview(other: EvidenceSnapshot = target, text: String = "内容", conclusion: EvidenceConclusion? = null,
      source: EvidenceSnapshot? = null) = buildBatchPlan(3, target.group, listOf(other), setOf(1), text, conclusion, source, emptySet())
    listOf(target.copy(device = device.copy(projectId = 8)), target.copy(device = device.copy(typeName = "Windows")),
      target.copy(record = blank.copy(item = item.copy(name = "策略二"))),
      target.copy(record = blank.copy(item = item.copy(verificationMethod = "B")))).forEach {
      assertTrue(runCatching { preview(it) }.isFailure)
    }
    assertTrue(runCatching { preview(text = "  ") }.isFailure)
    assertTrue(runCatching { preview(conclusion = EvidenceConclusion.NOT_APPLICABLE) }.isFailure)
    assertTrue(runCatching { preview(source = target) }.isFailure)
    assertEquals(EvidenceConclusion.NON_COMPLIANT, preview(conclusion = EvidenceConclusion.NON_COMPLIANT).conclusion)
  }

  @Test fun reorderRejectsDuplicateMissingUnchangedAndForeignIds() {
    val rows = listOf(photo, photo.copy(id = 42))
    validatePhotoOrder(rows, listOf(42,9))
    listOf(listOf(9L,9L), listOf(42L), listOf(9L,42L), listOf(9L,99L)).forEach {
      assertTrue(runCatching { validatePhotoOrder(rows, it) }.isFailure)
    }
  }
}
