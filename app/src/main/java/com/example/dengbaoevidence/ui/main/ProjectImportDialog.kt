package com.example.dengbaoevidence.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.example.dengbaoevidence.data.EvidenceConclusion
import com.example.dengbaoevidence.data.ProjectImportMode
import com.example.dengbaoevidence.data.SourceItemKey

@Composable
internal fun ProjectImportDialog(
  pending: PendingProjectImport,
  busy: Boolean,
  targetProjectName: String,
  viewModel: EvidenceViewModel,
) {
  val context = LocalContext.current
  val archive = pending.archive
  var selectedIds by rememberSaveable(archive.file.path) { mutableStateOf(archive.devices.map { it.id }.toLongArray()) }
  val selected = selectedIds.toSet()
  var expandedProject by remember(archive.file) { mutableStateOf(true) }
  var expandedTypes by remember(archive.file) { mutableStateOf(emptySet<String>()) }
  var mode by rememberSaveable(archive.file.path) { mutableStateOf(pending.mode) }
  var incomingItemIds by rememberSaveable(archive.file.path, pending.plan != null) { mutableStateOf(longArrayOf()) }
  val incomingConclusions = pending.plan?.conflicts.orEmpty().filter { it.sourceItemId in incomingItemIds }
    .map { SourceItemKey(it.sourceDeviceId, it.sourceItemId) }.toSet()
  val plan = pending.plan
  val groups = remember(archive) { archive.devices.groupBy { it.typeName } }

  fun toggle(ids: Set<Long>) { selectedIds = (if (selected.containsAll(ids)) selected - ids else selected + ids).toLongArray() }

  AlertDialog(
    onDismissRequest = { if (!busy) viewModel.cancelProjectImport() },
    title = { Text(if (plan == null) "选择导入设备" else "确认导入预览") },
    text = {
      LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
          Text("导入到：$targetProjectName", style = MaterialTheme.typography.titleSmall)
          Text("来源：${archive.projectName}", style = MaterialTheme.typography.bodySmall)
        }
        if (plan == null) {
          item {
            Text("只导入勾选的设备，不修改项目名称或本机模板库。", style = MaterialTheme.typography.bodySmall)
            Text("导入内容", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            ImportModeRow("完整导入（图片、备注、符合程度）", mode == ProjectImportMode.COMPLETE, !busy) { mode = ProjectImportMode.COMPLETE }
            ImportModeRow("仅图片与备注（不修改符合程度）", mode == ProjectImportMode.PHOTOS_AND_NOTES, !busy) { mode = ProjectImportMode.PHOTOS_AND_NOTES }
          }
          item {
            ImportGroupRow(archive.projectName, archive.devices.map { it.id }.toSet(), selected, expandedProject, !busy,
              onSelect = { toggle(archive.devices.map { it.id }.toSet()) }, onExpand = { expandedProject = !expandedProject })
          }
          if (expandedProject) groups.forEach { (type, devices) ->
            item(key = "type_$type") {
              ImportGroupRow(type, devices.map { it.id }.toSet(), selected, type in expandedTypes, !busy,
                modifier = Modifier.padding(start = 12.dp), onSelect = { toggle(devices.map { it.id }.toSet()) },
                onExpand = { expandedTypes = if (type in expandedTypes) expandedTypes - type else expandedTypes + type })
            }
            if (type in expandedTypes) items(devices, key = { it.id }) { device ->
              Row(modifier = Modifier.fillMaxWidth().padding(start = 24.dp)
                .clickable(enabled = !busy) { toggle(setOf(device.id)) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = device.id in selected, onCheckedChange = null, enabled = !busy)
                Column(modifier = Modifier.weight(1f)) {
                  Text(device.name)
                  Text("${device.items.size} 项 · ${device.items.sumOf { it.photos.size }} 张照片", style = MaterialTheme.typography.bodySmall)
                }
              }
            }
          }
          item { Text("已选择 ${selected.size} / ${archive.devices.size} 台设备", style = MaterialTheme.typography.bodySmall) }
        } else {
          item {
            Text(if (mode == ProjectImportMode.COMPLETE) "完整导入" else "仅导入图片与备注", style = MaterialTheme.typography.titleSmall)
            Text("新增 ${plan.devices.count { it.targetDeviceId == null }} 台设备，合并 ${plan.devices.count { it.targetDeviceId != null }} 台设备；新增 ${plan.items.count { it.targetItemId == null }} 个取证项。")
            Text("新增 ${plan.photosToImport.size - plan.repairs.size} 张照片，恢复 ${plan.restoredCount} 张缺失或损坏的原图，跳过 ${plan.duplicatePhotoCount} 张同项重复照片。")
            Text("原有照片保留，备注以空行分隔追加并避免重复；本机已有取证项的配置保持原样。", style = MaterialTheme.typography.bodySmall)
            if (mode == ProjectImportMode.PHOTOS_AND_NOTES) {
              Text("已有取证项的符合程度保持不变；新增取证项使用默认“符合”。", style = MaterialTheme.typography.bodySmall)
            } else {
              Text("本机有证据、标为不符合或不适用的项默认保留结论。来源空白不覆盖，其他冲突可逐项选择。", style = MaterialTheme.typography.bodySmall)
            }
          }
          items(plan.devices, key = { "device_${it.sourceDevice.id}" }) { action ->
            Text("${if (action.targetDeviceId == null) "新增" else "合并"}：${action.sourceDevice.typeName} / ${action.targetName}", style = MaterialTheme.typography.bodySmall)
            if (action.renamedToAvoidDuplicate) Text("为避免同名，${action.sourceDevice.name} → ${action.targetName}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
          items(plan.items.filter { it.renamedToAvoidDuplicate }, key = { "rename_${it.sourceItem.id}" }) { action ->
            Text("重名取证项：${action.sourceItem.name} → ${action.targetName}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
          if (mode == ProjectImportMode.COMPLETE && plan.conflicts.isNotEmpty()) {
            item { HorizontalDivider(); Text("符合程度冲突（${plan.conflicts.size}）", style = MaterialTheme.typography.titleSmall) }
            items(plan.conflicts, key = { "conflict_${it.sourceItemId}" }) { conflict ->
              val key = SourceItemKey(conflict.sourceDeviceId, conflict.sourceItemId)
              Column {
                Text("${conflict.deviceName} / ${conflict.itemName}", style = MaterialTheme.typography.titleSmall)
                Text("本机：${conclusionText(conflict.local)}；导入：${conclusionText(conflict.incoming)}", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) {
                  incomingItemIds = (if (key in incomingConclusions) incomingItemIds.toSet() - key.itemId else incomingItemIds.toSet() + key.itemId).toLongArray()
                }, verticalAlignment = Alignment.CenterVertically) {
                  Checkbox(checked = key in incomingConclusions, onCheckedChange = null, enabled = !busy)
                  Text("此项改用导入结论", style = MaterialTheme.typography.bodySmall)
                }
              }
            }
          }
        }
        if (busy) item { CircularProgressIndicator(); Text("正在处理，请稍候…") }
      }
    },
    confirmButton = {
      TextButton(enabled = !busy && selected.isNotEmpty(), onClick = {
        if (plan == null) viewModel.previewProjectImport(selected, mode)
        else viewModel.confirmProjectImport(context, incomingConclusions)
      }) { Text(if (plan == null) "预览导入" else "确认导入") }
    },
    dismissButton = {
      Row {
        TextButton(enabled = !busy, onClick = viewModel::cancelProjectImport) { Text("取消") }
        if (plan != null) TextButton(enabled = !busy, onClick = viewModel::editProjectImportSelection) { Text("返回选择") }
      }
    },
  )
}

@Composable
private fun ImportModeRow(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
  Row(modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
    RadioButton(selected = selected, onClick = null, enabled = enabled)
    Text(label, style = MaterialTheme.typography.bodySmall)
  }
}

@Composable
private fun ImportGroupRow(
  name: String, ids: Set<Long>, selected: Set<Long>, expanded: Boolean, enabled: Boolean,
  modifier: Modifier = Modifier, onSelect: () -> Unit, onExpand: () -> Unit,
) {
  val count = ids.count { it in selected }
  Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    TriStateCheckbox(state = when (count) { 0 -> ToggleableState.Off; ids.size -> ToggleableState.On; else -> ToggleableState.Indeterminate },
      onClick = onSelect, enabled = enabled && ids.isNotEmpty())
    Text("$name（$count/${ids.size}）", modifier = Modifier.weight(1f).clickable(enabled = enabled, onClick = onExpand), style = MaterialTheme.typography.titleSmall)
    IconButton(enabled = enabled, onClick = onExpand) {
      Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = if (expanded) "收起$name" else "展开$name")
    }
  }
}

private fun conclusionText(value: EvidenceConclusion): String = when (value) {
  EvidenceConclusion.COMPLIANT -> "符合"
  EvidenceConclusion.NON_COMPLIANT -> "不符合"
  EvidenceConclusion.NOT_APPLICABLE -> "不适用"
}
