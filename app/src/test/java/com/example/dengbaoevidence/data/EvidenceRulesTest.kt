package com.example.dengbaoevidence.data

import org.junit.Assert.*
import org.junit.Test

class EvidenceRulesTest {
  @Test fun countAndScreenshotBoundaries() {
    assertNull(progressPercent(0, 0))
    assertEquals(99, progressPercent(199, 200))
    assertEquals(100, progressPercent(200, 200))
    val empty = EvidenceState(EvidenceConclusion.COMPLIANT, "  ", 0, true)
    assertFalse(empty.isRecorded)
    assertTrue(empty.needsKeyScreenshot(true))
    assertFalse(empty.needsKeyScreenshot(false))
    assertTrue(empty.copy(note = "文字").needsKeyScreenshot(true))
    assertFalse(empty.copy(photoCount = 1).needsKeyScreenshot(true))
    assertTrue(empty.copy(photoCount = 1).hasProtectedConclusion)
    val na = empty.copy(conclusion = EvidenceConclusion.NOT_APPLICABLE)
    assertTrue(na.isRecorded)
    assertFalse(na.needsKeyScreenshot(true))
    val failed = empty.copy(conclusion = EvidenceConclusion.NON_COMPLIANT)
    assertTrue(failed.hasProtectedConclusion)
    assertFalse(failed.isRecorded)
  }

  @Test fun otherAlwaysFollowsSupplementsAndTemporaryItemsWithoutRewritingRows() {
    val device = DeviceEntity(1, 1, "1", "Linux", 0)
    val items = listOf("基础", "其他", "临时", "S3", "A3").mapIndexed { order, name ->
      EvidenceItemWithPhotos(EvidenceItemEntity(order.toLong()+1, 1, name, order,
        false, null, name=="其他", name=="临时", updatedAt=1), emptyList())
    }
    val ordered = DeviceWithItems(device, items).orderedItems
    assertEquals(listOf("基础", "临时", "S3", "A3", "其他"), ordered.map { it.item.name })
    assertEquals(1, ordered.last().item.displayOrder)
  }

  @Test fun rejectsTemplatesWithoutAnItemsArray() {
    listOf("", ""","items":null""", ""","items":{}""", ""","items":"x"""").forEach { suffix ->
      assertTrue(runCatching {
        TemplateTransfer.decode("""{"formatVersion":1,"templates":[{"name":"Linux"$suffix}]}""")
      }.isFailure)
    }
    val blank = TemplateTransfer.decode("""{"formatVersion":1,"templates":[{"name":"Linux","items":[]}]}""")
    assertEquals("其他", blank.templates.single().items.single().name)
  }
}
