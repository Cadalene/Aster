package com.example.dengbaoevidence.ui.main

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.dengbaoevidence.data.DataRepository
import com.example.dengbaoevidence.data.EvidenceDatabase
import com.example.dengbaoevidence.theme.DengBaoEvidenceTheme
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class EvidenceEditorScreenTest {
  @get:Rule val compose = createComposeRule()
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val db = Room.inMemoryDatabaseBuilder(context, EvidenceDatabase::class.java).build()
  private val repo = DataRepository(db)
  private lateinit var vm: EvidenceViewModel
  private var project = 0L
  private lateinit var rows: List<DeviceEvidence>
  private val files = mutableListOf<File>()

  @Before fun setup() = runBlocking {
    project = repo.createProject("测试")
    val type = repo.createDeviceType("Linux")
    repo.addTemplateItem(type, "有效期")
    repo.addTemplateItem(type, "锁定")
    repeat(3) { repo.createDevice(project, "主机$it", type) }
    rows = groupEvidenceByName(repo.getProjectExportData(project).devices, setOf("Linux")).getValue("有效期")
    vm = EvidenceViewModel(repo)
  }

  @After fun close() {
    vm.viewModelScope.cancel()
    db.close()
    files.forEach { it.delete() }
  }

  private fun waitText(value: String) {
    compose.waitUntil(5000) { compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
  }

  @Test fun reuseIsTextOnlyAndRequiresExplicitVerification() {
    val source = rows.first().evidence.item
    runBlocking { repo.updateNote(source.id, "90 天") }
    val all = runBlocking {
      groupEvidenceByName(repo.getProjectExportData(project).devices, setOf("Linux")).getValue("有效期")
    }
    compose.setContent {
      DengBaoEvidenceTheme(darkTheme = false) {
        BatchEvidenceEditor(project, all, all, vm, Modifier.fillMaxSize(), onApplied = {})
      }
    }
    compose.onNodeWithText("复用已有备注").performClick()
    compose.onNodeWithText("90 天").performClick()
    compose.onNodeWithText("全选可填项").performScrollTo().performClick()
    compose.onNodeWithText("预览变更 · 已选 2 台").performClick()
    waitText("确认写入")
    compose.onNodeWithText("确认写入").assertIsNotEnabled()
    compose.onNodeWithText("空白项默认符合，写入备注后将显示为「符合」。").assertExists()
    compose.onNodeWithText("已逐台核查所选设备配置").performScrollTo().performClick()
    compose.onNodeWithText("确认写入").assertIsEnabled().performClick()
    compose.waitUntil(5000) { vm.batchUndo.value != null && !vm.editing.value }
    val edit = requireNotNull(vm.batchUndo.value)
    assertEquals(2, edit.count)
    assertEquals(1, edit.skipped)
    compose.runOnIdle { vm.undoEdit(edit) }
    compose.waitUntil(5000) { vm.batchUndo.value == null }
    runBlocking {
      assertEquals("90 天", db.evidenceDao().getEvidenceItem(source.id)?.note)
      all.filterNot { it.evidence.item.id == source.id }.forEach {
        assertEquals("", db.evidenceDao().getEvidenceItem(it.evidence.item.id)?.note)
      }
    }
  }

  @Test fun photoIdentityFollowsReorderMoveAndUndo() {
    val first = rows.first()
    val item = first.evidence.item.id
    fun device() = runBlocking { db.evidenceDao().getDeviceWithItems(first.device.id)!! }
    fun addPhoto(): Long {
      val file = File.createTempFile("photo-id", ".png", context.cacheDir)
      files += file
      val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
      file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
      bitmap.recycle()
      return runBlocking { repo.commitCapture(item, file) }
    }
    val left = addPhoto()
    val selected = addPhoto()
    compose.setContent {
      DengBaoEvidenceTheme(darkTheme = false) { PhotoViewerScreen(selected, vm) {} }
    }
    waitText("第 2 张，共 2 张")
    val original = device().orderedItems.first()
    runBlocking { repo.reorderPhotos(original, listOf(selected, left)) }
    waitText("第 1 张，共 2 张")
    val ordered = device().orderedItems
    val change = runBlocking { repo.movePhoto(selected, ordered[0], ordered[1]) }
    waitText("${first.device.name} · 锁定")
    compose.onNodeWithText("第 1 张，共 1 张").assertIsDisplayed()
    runBlocking { repo.undoEvidenceEdit(change) }
    waitText("${first.device.name} · 有效期")
    compose.onNodeWithText("第 1 张，共 2 张").assertIsDisplayed()
  }
}
