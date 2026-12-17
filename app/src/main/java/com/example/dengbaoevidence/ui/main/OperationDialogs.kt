package com.example.dengbaoevidence.ui.main

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dengbaoevidence.data.AppSettings
import com.example.dengbaoevidence.data.UpdateCheck

private fun Context.openExternal(intent: Intent) {
  try {
    startActivity(intent)
  } catch (_: Exception) {
    Toast.makeText(this, "无法打开，请在系统文件管理器或浏览器中查看", Toast.LENGTH_SHORT).show()
  }
}

internal fun VerifiedExport.fileIntent(share: Boolean): Intent {
  val intent = if (share) Intent(Intent.ACTION_SEND).setType(mimeType).putExtra(Intent.EXTRA_STREAM, uri)
    else Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeType)
  return intent.apply {
    clipData = ClipData.newRawUri(name, uri)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  }
}

@Composable
internal fun OperationDialogs(viewModel: EvidenceViewModel) {
  val context = LocalContext.current
  val exported by viewModel.verifiedExport.collectAsStateWithLifecycle()
  val update by viewModel.availableUpdate.collectAsStateWithLifecycle()
  val result = exported
  if (result != null) {
    AlertDialog(
      onDismissRequest = viewModel::dismissExport,
      title = { Text("导出完成 · 已回读校验") },
      text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
          Text(result.message)
          SelectionContainer { Text(result.name, style = MaterialTheme.typography.titleMedium) }
          Text(Formatter.formatFileSize(context, result.bytes))
          Text("文件可能包含客户资料。外发前请核对授权、接收人及所选应用。", color = MaterialTheme.colorScheme.error)
          TextButton(onClick = { context.openExternal(result.fileIntent(false)) }) { Text("打开文件") }
          TextButton(onClick = {
            context.openExternal(Intent.createChooser(result.fileIntent(true), "分享已校验的文件"))
          }) { Text("分享") }
          TextButton(onClick = {
            // Launch the system picker at the parent; never grant the parent URI to a recipient.
            context.openExternal(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
              addCategory(Intent.CATEGORY_OPENABLE)
              type = "*/*"
              putExtra(DocumentsContract.EXTRA_INITIAL_URI, result.directory)
            })
          }) { Text("查看位置") }
          SelectionContainer { Text(result.directory.lastPathSegment.orEmpty(), style = MaterialTheme.typography.bodySmall) }
        }
      },
      confirmButton = { TextButton(onClick = viewModel::dismissExport) { Text("完成") } },
    )
  } else update?.let { release ->
    AlertDialog(
      onDismissRequest = viewModel::dismissUpdate,
      title = { Text("发现新版本 v${release.version}") },
      text = { Text(release.summary, Modifier.verticalScroll(rememberScrollState())) },
      confirmButton = {
        TextButton(onClick = {
          if (UpdateCheck.allowedUrl(release.url)) {
            context.openExternal(Intent(Intent.ACTION_VIEW, release.url.toUri()))
          }
          viewModel.dismissUpdate()
        }) { Text("前往 GitHub 下载") }
      },
      dismissButton = {
        Column(Modifier.fillMaxWidth()) {
          TextButton(onClick = {
            AppSettings.ignoreVersion(context, release.version)
            viewModel.dismissUpdate()
          }) { Text("忽略本版本") }
          TextButton(onClick = viewModel::dismissUpdate) { Text("关闭") }
        }
      },
    )
  }
}
