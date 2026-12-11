package com.example.dengbaoevidence.ui.main

import com.example.dengbaoevidence.data.DeviceEntity
import com.example.dengbaoevidence.data.DeviceWithItems
import com.example.dengbaoevidence.data.EvidenceItemEntity
import com.example.dengbaoevidence.data.EvidenceItemWithPhotos
import com.example.dengbaoevidence.data.PhotoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectEvidenceBrowserTest {
  @Test
  fun groupsOnlySelectedDeviceTypesAndRetainsEachOriginalRecord() {
    val firewall = device(1, "防火墙", "日志转发", "管理口")
    val switch = device(2, "交换机", " 日志转发 ")
    val server = device(3, "服务器", "日志转发", "账户")
    val devices = listOf(firewall, switch, server)

    val grouped = groupEvidenceByName(devices, setOf("防火墙", "交换机"))

    assertEquals(setOf("日志转发", "管理口"), grouped.keys)
    val records = grouped.getValue("日志转发")
    assertEquals(listOf(1L, 2L), records.map { it.device.id })
    assertSame(firewall.items.first(), records[0].evidence)
    assertSame(switch.items.first(), records[1].evidence)
    assertTrue(groupEvidenceByName(devices, emptySet()).isEmpty())
    assertEquals(listOf(3L), groupEvidenceByName(devices, setOf("服务器")).getValue("日志转发").map { it.device.id })
  }

  private fun device(id: Long, type: String, vararg names: String): DeviceWithItems {
    val device = DeviceEntity(id = id, projectId = 1, name = "$type$id", typeName = type, createdAt = 1)
    val items = names.mapIndexed { index, name ->
      val itemId = id * 10 + index
      val item = EvidenceItemEntity(
        id = itemId, deviceId = id, name = name, displayOrder = index, isKeyScreenshot = false, wordOrder = null,
        excludedFromProgress = false, isTemporary = false, note = "备注 $itemId", updatedAt = 1,
      )
      EvidenceItemWithPhotos(item, listOf(PhotoEntity(itemId, itemId, "photo-$itemId.jpg", 1, 0, "")))
    }
    return DeviceWithItems(device, items)
  }
}
