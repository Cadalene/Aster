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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dengbaoevidence.data.BatchEvidencePlan
import com.example.dengbaoevidence.data.BatchGroup
import com.example.dengbaoevidence.data.EvidenceConclusion
import com.example.dengbaoevidence.data.batchGroup
import com.example.dengbaoevidence.data.batchLockReason
import com.example.dengbaoevidence.data.excludedFromBatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val DeviceEvidence.group get() = evidence.item.batchGroup(device.typeName)
private val DeviceEvidence.id get() = evidence.item.id
private val choices = linkedMapOf(
  null to "保持原结论",
  EvidenceConclusion.COMPLIANT to "符合",
  EvidenceConclusion.NON_COMPLIANT to "不符合",
)

@Composable
internal fun BatchEvidenceEditor(
  projectId: Long,
  visible: List<DeviceEvidence>,
  all: List<DeviceEvidence>,
  viewModel: EvidenceViewModel,
  modifier: Modifier,
  onApplied: () -> Unit,
) {
  val groups = remember(visible) { visible.groupBy { it.group } }
  var selected by remember { mutableStateOf<BatchGroup?>(null) }
  val group = selected?.takeIf { it in groups } ?: groups.keys.singleOrNull()
  Column(modifier.padding(horizontal = PageMargin)) {
    if (groups.size > 1) {
      Text("同名项已按设备类型和核查方式分组，不可混用。", style = MaterialTheme.typography.bodySmall)
      if (group != null) TextButton(onClick = { selected = null }) { Text("切换分组") }
    }
    if (group == null) {
      LazyColumn {
        items(groups.keys.toList()) { option ->
          TextButton(onClick = { selected = option }, modifier = Modifier.fillMaxWidth()) {
            Text("${option.typeName} · ${groups.getValue(option).size} 台\n${option.verificationMethod.ifBlank { "未填写核查方式" }}")
          }
        }
      }
    } else key(group) {
      BatchGroupEditor(projectId, group, groups.getValue(group), all.filter { it.group == group }, viewModel, onApplied)
    }
  }
}

@Composable
private fun BatchGroupEditor(
  projectId: Long,
  group: BatchGroup,
  rows: List<DeviceEvidence>,
  all: List<DeviceEvidence>,
  vm: EvidenceViewModel,
  onApplied: () -> Unit,
) {
  val saves by vm.saveStatuses.collectAsStateWithLifecycle()
  val gallery by vm.gallerySave.collectAsStateWithLifecycle()
  val editing by vm.editing.collectAsStateWithLifecycle()
  fun busy(id: Long) = gallery?.itemId == id || saves[id]?.blocksBatch == true || vm.pendingNote(id) != null
  val reasons = rows.associate { it.id to it.evidence.batchLockReason(busy(it.id)) }
  val allowed = rows.filter { reasons[it.id] == null }
  val sources = all.filter { !it.evidence.item.excludedFromBatch() && it.evidence.item.note.isNotBlank() && !busy(it.id) }
  var checked by remember { mutableStateOf(emptySet<Long>()) }
  val targets = checked.intersect(allowed.map { it.id }.toSet())
  var note by rememberSaveable { mutableStateOf("") }
  var sourceId by rememberSaveable { mutableStateOf<Long?>(null) }
  var choosingSource by remember { mutableStateOf(false) }
  var conclusion by rememberSaveable { mutableStateOf<EvidenceConclusion?>(null) }
  var preview by remember { mutableStateOf<BatchEvidencePlan?>(null) }
  var loading by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  val enabled = !editing && !loading
  val scope = rememberCoroutineScope()
  Column(Modifier.fillMaxWidth()) {
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      item {
        Text("${group.typeName} · ${rows.size} 台", style = MaterialTheme.typography.titleMedium)
        Text("核查方式：${group.verificationMethod.ifBlank { "未填写" }}", style = MaterialTheme.typography.bodySmall)
        Text("仅写入勾选的空白项，不会复制照片。", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("填写统一备注", Modifier.weight(1f))
          TextButton(enabled = enabled && sources.isNotEmpty(), onClick = { choosingSource = true }) {
            Text("复用已有备注")
          }
        }
        sourceId?.let { id ->
          val source = sources.find { it.id == id }
          Text("备注来源：${source?.device?.name ?: "来源已变化，请重新选择"} · 仅复用文字")
        }
        OutlinedTextField(value = note, onValueChange = { note = it; sourceId = null }, enabled = enabled,
          modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5, label = { Text("统一备注") })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          choices.forEach { (choice, label) ->
            Row(Modifier.clickable(enabled = enabled, role = Role.RadioButton) { conclusion = choice }.padding(vertical = 14.dp),
              verticalAlignment = Alignment.CenterVertically) {
              RadioButton(selected = choice == conclusion, onClick = null)
              Text(label, style = MaterialTheme.typography.labelMedium)
            }
          }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("可填 ${allowed.size} · 锁定 ${rows.size - allowed.size}", Modifier.weight(1f))
          TextButton(enabled = enabled, onClick = {
            checked = if (targets.isEmpty()) allowed.filter { it.device.requiresEvidence }.map { it.id }.toSet() else emptySet()
          }) { Text(if (targets.isEmpty()) "全选可填项" else "取消选择") }
        }
      }
      items(rows, key = { it.id }) { row ->
        val reason = reasons[row.id]
        Row(Modifier.fillMaxWidth().toggleable(row.id in targets, enabled = enabled && reason == null, role = Role.Checkbox) {
          checked = if (it) targets + row.id else targets - row.id
        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
          Checkbox(row.id in targets, onCheckedChange = null, enabled = enabled && reason == null)
          Text(row.device.name, Modifier.weight(1f).padding(horizontal = 10.dp))
          Text(when {
            reason != null -> "锁定 · $reason"
            !row.device.requiresEvidence -> "提醒已关闭 · 需单选"
            else -> "空白"
          }, style = MaterialTheme.typography.bodySmall)
        }
      }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(
      enabled = enabled && targets.isNotEmpty() && note.isNotBlank(),
      modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
      onClick = {
        loading = true
        error = null
        scope.launch {
          try {
            preview = vm.previewBatchEvidenceUpdate(projectId, group, rows.map { it.id }.toSet(),
              targets, note, conclusion, sourceId)
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (failure: Exception) {
            error = failure.message ?: "无法预览，请重新选择"
          } finally { loading = false }
        }
      },
    ) { Text(if (loading) "正在核对记录…" else "预览变更 · 已选 ${targets.size} 台") }
  }
  if (choosingSource) {
    AlertDialog(
      onDismissRequest = { choosingSource = false },
      title = { Text("从同组设备复用备注") },
      text = {
        LazyColumn(Modifier.heightIn(max = 380.dp)) {
          items(sources, key = { it.id }) { source ->
            Column(Modifier.fillMaxWidth().clickable {
              sourceId = source.id
              note = source.evidence.item.note
              choosingSource = false
            }.padding(vertical = 12.dp)) {
              Text(source.device.name, style = MaterialTheme.typography.titleSmall)
              Text(source.evidence.item.note)
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = { choosingSource = false }) { Text("取消") } },
    )
  }
  preview?.let { plan ->
    var verified by remember(plan) { mutableStateOf(false) }
    AlertDialog(
      onDismissRequest = { preview = null },
      title = { Text("确认批量记录") },
      text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("${plan.group.typeName} · ${plan.targets.first().record.item.name}")
          Text("核查方式：${plan.group.verificationMethod.ifBlank { "未填写" }}")
          plan.source?.let { Text("备注来源：${it.device.name}（不复制照片）") }
          Text(plan.note)
          Text("核查结论：${choices[plan.conclusion]}")
          if (plan.conclusion == null) Text("空白项默认符合，写入备注后将显示为「符合」。", color = MaterialTheme.colorScheme.primary)
          Text("将写入 ${plan.targets.size} 台，本组跳过 ${plan.skipped} 项（含未选及锁定项）")
          Text(plan.targets.joinToString("、") { it.device.name })
          Row(Modifier.fillMaxWidth().toggleable(verified, role = Role.Checkbox) { verified = it }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Checkbox(verified, onCheckedChange = null)
            Text("已逐台核查所选设备配置", Modifier.padding(start = 8.dp))
          }
        }
      },
      confirmButton = {
        TextButton(enabled = verified && enabled, onClick = {
          preview = null
          vm.applyBatchEvidenceUpdate(plan, verified, onApplied)
        }) { Text("确认写入") }
      },
      dismissButton = { TextButton(onClick = { preview = null }) { Text("返回修改") } },
    )
  }
}
