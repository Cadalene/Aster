package com.example.dengbaoevidence.ui.main

import com.example.dengbaoevidence.PhotoViewer
import com.example.dengbaoevidence.data.DeviceEntity
import com.example.dengbaoevidence.data.DeviceWithItems
import com.example.dengbaoevidence.data.EvidenceItemEntity
import com.example.dengbaoevidence.data.EvidenceItemWithPhotos
import com.example.dengbaoevidence.data.PhotoEntity
import org.junit.Assert.*
import org.junit.Test

class PhotoPositionTest {
  private val device = DeviceEntity(1, 1, "Linux-1", "Linux", 1)
  private fun row(id: Long, vararg ids: Long) = EvidenceItemWithPhotos(
    EvidenceItemEntity(id, 1, "取证项$id", 0, false, null, false, false, updatedAt = 0),
    ids.mapIndexed { order, photoId -> PhotoEntity(photoId, id, "$photoId.jpg", 1, order, "hash") }.reversed())
  private fun find(vararg rows: EvidenceItemWithPhotos) =
    DeviceWithItems(device, rows.toList()).locatePhoto(PhotoViewer(9000000000L).photoId)

  @Test fun identitySurvivesMoveAndReorderAndNeverFallsBackToAnUnrelatedImage() {
    val id = 9000000000L
    assertEquals(1, find(row(1, 2, id, 4))!!.index)
    assertEquals(0, find(row(1, id, 4, 2))!!.index)
    val moved = find(row(1, 2, 4), row(8, 6, 7, id))!!
    assertEquals(id, moved.photo.id)
    assertEquals(8L, moved.record.item.id)
    assertEquals(2, moved.index)
    assertNull(find(row(1, 2, 4)))
  }

  @Test fun removalSelectsNextThenPreviousThenCloses() {
    val id = 9000000000L
    assertEquals(5L, find(row(1, 4, id, 5))!!.neighborAfterRemoval())
    assertEquals(4L, find(row(1, 4, id))!!.neighborAfterRemoval())
    assertNull(find(row(1, id))!!.neighborAfterRemoval())
  }
}
