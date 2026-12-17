package com.example.dengbaoevidence.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.dengbaoevidence.data.DeviceWithItems
import com.example.dengbaoevidence.data.EvidenceItemWithPhotos
import com.example.dengbaoevidence.data.PhotoEntity
import java.io.File

internal data class PhotoPosition(val record: EvidenceItemWithPhotos, val photos: List<PhotoEntity>, val index: Int) {
  val photo get() = photos[index]
  fun neighborAfterRemoval() = (photos.getOrNull(index + 1) ?: photos.getOrNull(index - 1))?.id
}

internal fun DeviceWithItems.locatePhoto(photoId: Long): PhotoPosition? {
  val row = items.firstOrNull { it.photos.any { photo -> photo.id == photoId } } ?: return null
  val ordered = row.orderedPhotos
  return PhotoPosition(row, ordered, ordered.indexOfFirst { it.id == photoId })
}

// Freeze the rows shown when opening the dialog. A changed Room emission must not retarget a click.
internal sealed interface PhotoEditor {
  data class Move(val device: DeviceWithItems, val selected: PhotoPosition) : PhotoEditor
  data class Order(val selected: PhotoPosition) : PhotoEditor
}

@Composable
internal fun PhotoEditorDialog(editor: PhotoEditor, viewModel: EvidenceViewModel, dismiss: () -> Unit) {
  when (editor) {
    is PhotoEditor.Move -> {
      val from = editor.selected.record
      val destinations = remember(editor) { editor.device.orderedItems.filterNot { it.item.id == from.item.id } }
      var target by remember(editor) { mutableStateOf<EvidenceItemWithPhotos?>(null) }
      AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("移动到其他取证项") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${editor.device.device.name} · ${from.item.name} · 第 ${editor.selected.index + 1} 张")
            Text("照片将从原项移出，放到目标项末尾。原图文件不变。", style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 320.dp)) {
              items(destinations, key = { it.item.id }) { row ->
                Row(Modifier.fillMaxWidth().clickable { target = row }.padding(vertical = 12.dp),
                  verticalAlignment = Alignment.CenterVertically) {
                  RadioButton(selected = target == row, onClick = null)
                  Text(row.item.name, Modifier.weight(1f).padding(horizontal = 8.dp))
                  Text("${row.photos.size} 张", style = MaterialTheme.typography.bodySmall)
                }
              }
            }
            target?.let { row ->
              Text("移至：${row.item.name}" + if (row.item.isNotApplicable) "（已标为不适用）" else "")
            }
          }
        },
        confirmButton = {
          TextButton(enabled = target != null, onClick = {
            target?.let { viewModel.movePhoto(editor.selected.photo.id, from, it) }
            dismiss()
          }) { Text("确认移动") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
      )
    }
    is PhotoEditor.Order -> {
      val current = editor.selected
      var draft by remember(editor) { mutableStateOf(current.photos) }
      fun move(from: Int, to: Int) {
        draft = draft.toMutableList().apply { add(to, removeAt(from)) }
      }
      AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("调整照片顺序") },
        text = {
          LazyColumn(Modifier.heightIn(max = 420.dp)) {
            itemsIndexed(draft, key = { _, photo -> photo.id }) { index, photo ->
              Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(model = File(photo.path), contentDescription = "第 ${index + 1} 张",
                  modifier = Modifier.size(60.dp), contentScale = ContentScale.Crop)
                Text("${index + 1}" + if (photo.id == current.photo.id) " · 当前" else "",
                  modifier = Modifier.weight(1f).padding(start = 8.dp),
                  color = if (photo.id == current.photo.id) MaterialTheme.colorScheme.primary else Color.Unspecified)
                IconButton(enabled = index > 0, onClick = { move(index, index - 1) }) {
                  Icon(Icons.Default.ArrowUpward, "上移第 ${index + 1} 张")
                }
                IconButton(enabled = index < draft.lastIndex, onClick = { move(index, index + 1) }) {
                  Icon(Icons.Default.ArrowDownward, "下移第 ${index + 1} 张")
                }
              }
            }
          }
        },
        confirmButton = {
          TextButton(enabled = draft != current.photos, onClick = {
            viewModel.reorderPhotos(current.record, draft.map { it.id })
            dismiss()
          }) { Text("保存顺序") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
      )
    }
  }
}
