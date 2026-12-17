package com.example.dengbaoevidence.ui.main

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import androidx.compose.material3.TextButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CameraScreen(
  itemId: Long,
  viewModel: EvidenceViewModel,
  onBack: () -> Unit,
  onPhotoSaved: () -> Unit,
) {
  val context = LocalContext.current
  var pendingPhotoPath by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
  val owner = LocalLifecycleOwner.current
  var captureState by remember(itemId) {
    mutableStateOf(if (pendingPhotoPath == null) Capture.LAUNCH else Capture.RECOVER)
  }
  var errorMessage by remember(itemId) { mutableStateOf<String?>(null) }
  // A result re-delivered to a restored screen must still go through recovery.
  val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
    captureState = when {
      !captured -> Capture.CANCEL
      captureState == Capture.WAIT -> Capture.SAVE
      else -> Capture.RECOVER
    }
  }

  DisposableEffect(owner, itemId) {
    var leftForCamera = false
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_PAUSE && captureState == Capture.WAIT) leftForCamera = true
      if (event == Lifecycle.Event.ON_RESUME && leftForCamera && captureState == Capture.WAIT) {
        captureState = Capture.RECOVER
      }
    }
    owner.lifecycle.addObserver(observer)
    onDispose { owner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(itemId, captureState) {
    val action = captureState
    val file = pendingPhotoPath?.let(::File)
    try {
      when (action) {
        Capture.LAUNCH -> {
          val output = withContext(Dispatchers.IO) { createPhotoFile(context, itemId) }
          val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", output)
          pendingPhotoPath = output.absolutePath
          captureState = Capture.WAIT
          cameraLauncher.launch(uri)
        }
        Capture.SAVE, Capture.RECOVER, Capture.CANCEL -> {
          // Wait for the external camera and pending ActivityResult before examining the file.
          owner.lifecycle.withResumed { }
          if (captureState != action) return@LaunchedEffect
          val registered = file?.let { viewModel.registeredPhoto(it) }
          if (registered != null) {
            check(registered.evidenceItemId == itemId) { "照片归属不一致，未修改原图" }
            viewModel.clearPhotoStatus(itemId)
            onPhotoSaved()
            return@LaunchedEffect
          }
          val valid = file != null && withContext(Dispatchers.IO) { file.isFile && file.length() > 0 }
          when {
            !valid && action == Capture.CANCEL -> captureState = Capture.DISCARD
            !valid -> {
              errorMessage = "没有找到有效照片，请重试"
              captureState = Capture.ERROR
            }
            action == Capture.SAVE -> {
              viewModel.registerCapturedPhoto(itemId, requireNotNull(file))
              onPhotoSaved()
            }
            else -> captureState = Capture.REVIEW
          }
        }
        Capture.DISCARD, Capture.RETRY -> {
          val discarded = file == null || viewModel.discardCapture(file)
          viewModel.clearPhotoStatus(itemId)
          pendingPhotoPath = null
          if (!discarded) onPhotoSaved()
          else if (action == Capture.RETRY) {
            errorMessage = null
            captureState = Capture.LAUNCH
          } else onBack()
        }
        else -> Unit
      }
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      errorMessage = error.message ?: "拍摄失败，请重试"
      captureState = if (file != null && action in listOf(Capture.SAVE, Capture.RECOVER, Capture.CANCEL))
        Capture.REVIEW else Capture.ERROR
    }
  }

  val canLeave = captureState == Capture.ERROR || captureState == Capture.REVIEW
  fun leave() {
    if (captureState == Capture.REVIEW) captureState = Capture.CONFIRM_DISCARD
    else if (captureState == Capture.ERROR) onBack()
    else if (captureState == Capture.CONFIRM_DISCARD) captureState = Capture.REVIEW
  }
  BackHandler { leave() }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .safeDrawingPadding(),
  ) {
    IconButton(
      onClick = ::leave,
      enabled = canLeave,
      modifier = Modifier.align(Alignment.TopStart),
    ) {
      Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
    }

    Column(
      modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      when (captureState) {
        Capture.REVIEW -> {
          Text(errorMessage ?: "找到尚未登记的拍摄照片")
          Button(onClick = { captureState = Capture.SAVE }) { Text("继续保存") }
          TextButton(onClick = ::leave) { Text("放弃") }
        }
        Capture.CONFIRM_DISCARD -> {
          Text("放弃后将删除这张未登记的照片，确认放弃？")
          Button(onClick = { captureState = Capture.REVIEW }) { Text("返回") }
          TextButton(onClick = { captureState = Capture.DISCARD }) { Text("确认放弃") }
        }
        Capture.ERROR -> {
          Text(errorMessage ?: "拍摄失败，请重试")
          Button(onClick = { captureState = Capture.RETRY }) { Text("重新拍摄") }
        }
        else -> {
          CircularProgressIndicator()
          Spacer(Modifier.height(16.dp))
          Text(when (captureState) {
            Capture.SAVE -> "正在保存照片"
            Capture.RECOVER -> "正在检查拍照记录"
            else -> "正在打开系统相机"
          })
        }
      }
    }
  }
}

private enum class Capture { LAUNCH, WAIT, RECOVER, SAVE, CANCEL, REVIEW, CONFIRM_DISCARD, DISCARD, RETRY, ERROR }

private fun createPhotoFile(context: Context, itemId: Long): File {
  val directory = File(context.filesDir, "originals/item_$itemId").apply { mkdirs() }
  return File(directory, "IMG_${System.currentTimeMillis()}_${UUID.randomUUID()}.jpg")
}
