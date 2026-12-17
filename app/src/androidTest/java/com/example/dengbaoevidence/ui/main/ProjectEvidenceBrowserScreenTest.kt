package com.example.dengbaoevidence.ui.main

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.dengbaoevidence.data.DataRepository
import com.example.dengbaoevidence.data.EvidenceDatabase
import com.example.dengbaoevidence.data.EvidenceConclusion
import com.example.dengbaoevidence.theme.DengBaoEvidenceTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class ProjectEvidenceBrowserScreenTest {
  @get:Rule val compose = createComposeRule()

  @Test
  fun opensFromProjectWithoutAnItemSelectedAndCanFilterAndOpenRecords() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val database = Room.inMemoryDatabaseBuilder(context, EvidenceDatabase::class.java).build()
    val repository = DataRepository(database)
    val projectId = runBlocking {
      val project = repository.createProject("取证浏览测试")
      val firewall = repository.createDeviceType("防火墙")
      val switch = repository.createDeviceType("交换机")
      repository.addTemplateItem(firewall, "日志转发")
      repository.addTemplateItem(switch, "日志转发")
      val first = repository.createDevice(project, "防火墙 01", firewall)
      val row = database.evidenceDao().getDeviceWithItems(first)!!.items.first { it.item.name == "日志转发" }
      repository.updateConclusion(row.item.id, EvidenceConclusion.NON_COMPLIANT)
      repository.createDevice(project, "交换机 01", switch)
      project
    }
    val viewModel = EvidenceViewModel(repository)
    try {
      compose.setContent {
        var browsing by remember { mutableStateOf(false) }
        DengBaoEvidenceTheme(darkTheme = false) {
          if (browsing) {
            ProjectEvidenceBrowserScreen(
              projectId = projectId,
              viewModel = viewModel,
              onBack = { browsing = false },
              onOpenItem = {},
              onOpenPhoto = {},
            )
          } else {
            ProjectScreen(
              projectId = projectId,
              viewModel = viewModel,
              onBack = {},
              onOpenDevice = {},
              onBrowseEvidence = { browsing = true },
            )
          }
        }
      }
      waitForText("按取证项浏览")
      compose.onNodeWithText("按取证项浏览").performClick()
      waitForText("全部设备类型")
      compose.onNodeWithText("日志转发").assertIsDisplayed()
      compose.onNodeWithText("命中 2 / 共 2 台").assertIsDisplayed()

      compose.onNodeWithText("符合").performClick()
      compose.onNodeWithText("日志转发").assertDoesNotExist()
      compose.onNodeWithText("不符合").performClick()
      compose.onNodeWithText("命中 1 / 共 2 台").assertIsDisplayed()
      compose.onNodeWithText("全部设备类型").performClick()
      waitForText("全选")
      compose.onNodeWithText("全选").performClick()
      compose.onNodeWithText("防火墙").performClick()
      compose.onNodeWithText("应用").performClick()
      waitForText("已选 1 类设备")
      compose.onNodeWithText("日志转发").performClick()
      compose.onNodeWithText("防火墙 01").assertIsDisplayed()
      compose.onNodeWithText("交换机 01").assertDoesNotExist()
    } finally {
      viewModel.viewModelScope.cancel()
      database.close()
    }
  }

  private fun waitForText(text: String) {
    compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
  }
}
