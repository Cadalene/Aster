package com.example.dengbaoevidence.ui.main

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.dengbaoevidence.data.DataRepository
import com.example.dengbaoevidence.data.EvidenceDatabase
import com.example.dengbaoevidence.theme.DengBaoEvidenceTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class EvidenceNoteEditingTest {
  @get:Rule val compose = createComposeRule()
  private lateinit var database: EvidenceDatabase
  private lateinit var repository: DataRepository
  private lateinit var viewModel: EvidenceViewModel
  private var itemId = 0L
  private val field get() = compose.onNode(hasSetTextAction())

  @Before
  fun setup() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    database = Room.inMemoryDatabaseBuilder(context, EvidenceDatabase::class.java).build()
    repository = DataRepository(database)
    val template = repository.createDeviceType("输入测试类型")
    repository.addTemplateItem(template, "备注输入")
    val project = repository.createProject("输入测试项目")
    val device = repository.createDevice(project, "输入测试设备", template)
    itemId = requireNotNull(database.evidenceDao().getDeviceWithItems(device)).items.first { it.item.name == "备注输入" }.item.id
    viewModel = EvidenceViewModel(repository)
    compose.setContent {
      DengBaoEvidenceTheme(darkTheme = false) {
        EvidenceItemScreen(itemId, viewModel, onBack = {}, onCapture = {}, onOpenPhoto = {})
      }
    }
    compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1 }
  }

  @After
  fun teardown() {
    viewModel.viewModelScope.cancel()
    database.close()
  }

  @Test
  fun insertsBracketsAtCursorAndKeepsCursorThroughAutomaticSaving() {
    field.performTextInput("设备配置正常")
    field.performTextInputSelection(TextRange(4))
    field.performTextInput("（）")
    field.assertTextEquals("设备配置（）正常")
    field.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(6)))
    field.performTextInputSelection(TextRange(5))
    field.performTextInput("已核查")
    val expected = "设备配置（已核查）正常"
    field.assertTextEquals(expected)
    waitForSaved(expected)
    field.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(8)))
    field.performTextInputSelection(TextRange(4))
    compose.runOnIdle { assertEquals(SaveStatus.SAVED, viewModel.saveStatuses.value[itemId]?.note) }
    field.performTextInput("()")
    waitForSaved("设备配置()（已核查）正常")
  }

  private fun waitForSaved(expected: String) {
    compose.waitUntil(5_000) {
      runBlocking { database.evidenceDao().getEvidenceItem(itemId)?.note == expected } &&
        viewModel.saveStatuses.value[itemId]?.note == SaveStatus.SAVED
    }
  }
}
