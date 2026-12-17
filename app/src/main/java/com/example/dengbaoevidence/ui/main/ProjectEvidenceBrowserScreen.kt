package com.example.dengbaoevidence.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.dengbaoevidence.data.DeviceEntity
import com.example.dengbaoevidence.data.DeviceWithItems
import com.example.dengbaoevidence.data.EvidenceFilter
import com.example.dengbaoevidence.data.EvidenceConclusion
import com.example.dengbaoevidence.data.EvidenceItemWithPhotos
import com.example.dengbaoevidence.data.PhotoEntity
import com.example.dengbaoevidence.data.conclusion
import com.example.dengbaoevidence.data.normalizedProjectImportName
import com.example.dengbaoevidence.theme.LocalEvidenceColors
import com.example.dengbaoevidence.theme.LocalSpacing
import java.io.File

internal data class DeviceEvidence(val device: DeviceEntity, val evidence: EvidenceItemWithPhotos)

internal fun groupEvidenceByName(
  devices: List<DeviceWithItems>,
  selectedTypes: Set<String>,
): Map<String, List<DeviceEvidence>> =
  devices.filter { it.device.typeName in selectedTypes }
    .flatMap { device -> device.orderedItems.map { DeviceEvidence(device.device, it) } }
    .groupBy { normalizedProjectImportName(it.evidence.item.name) }
    .toSortedMap()

internal fun filterEvidenceGroups(groups: Map<String, List<DeviceEvidence>>, filter: EvidenceFilter) =
  groups.mapValues { (_, rows) -> rows.filter { filter.matches(it.evidence, it.device.requiresEvidence) } }
    .filterValues { it.isNotEmpty() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProjectEvidenceBrowserScreen(
  projectId: Long,
  viewModel: EvidenceViewModel,
  onBack: () -> Unit,
  onOpenItem: (Long) -> Unit,
  onOpenPhoto: (Long) -> Unit,
) {
  val projectFlow = remember(projectId, viewModel) { viewModel.observeProject(projectId) }
  val deviceFlow = remember(projectId, viewModel) { viewModel.observeDevices(projectId) }
  val project by projectFlow.collectAsStateWithLifecycle(initialValue = null)
  val devices: List<DeviceWithItems>? by deviceFlow.collectAsStateWithLifecycle(initialValue = null)
  val deviceTypes = remember(devices) { devices.orEmpty().map { it.device.typeName }.distinct() }
  var typeFilter by rememberSaveable(projectId) { mutableStateOf<List<String>?>(null) }
  val selectedTypes = remember(deviceTypes, typeFilter) {
    typeFilter?.toSet()?.intersect(deviceTypes.toSet()) ?: deviceTypes.toSet()
  }
  var status by rememberSaveable(projectId) { mutableStateOf(EvidenceFilter.ALL) }
  val allGroups = remember(devices, selectedTypes) { groupEvidenceByName(devices.orEmpty(), selectedTypes) }
  val groups = remember(allGroups, status) { filterEvidenceGroups(allGroups, status) }
  var showTypeFilter by rememberSaveable(projectId) { mutableStateOf(false) }
  var selectedName by rememberSaveable(projectId) { mutableStateOf<String?>(null) }
  val selected = selectedName?.let(groups::get)
  var batchMode by remember(selectedName) { mutableStateOf(false) }
  val undo by viewModel.batchUndo.collectAsStateWithLifecycle()
  val editing by viewModel.editing.collectAsStateWithLifecycle()
  val backToNames: () -> Unit = {
    if (!editing) {
      if (batchMode) batchMode = false else selectedName = null
    }
  }
  BackHandler(enabled = selected != null, onBack = backToNames)
  val spacing = LocalSpacing.current
  val listState = rememberLazyListState()
  Scaffold(
    topBar = {
      PageTopBar(
        title = selected?.first()?.evidence?.item?.name?.trim() ?: "按取证项浏览",
        subtitle = if (batchMode && selected != null) "批量记录 · ${project?.name.orEmpty()}" else project?.name,
        onBack = if (selected == null) onBack else backToNames,
      ) {
        if (selected != null && !batchMode) {
          TextButton(onClick = { batchMode = true }, enabled = !editing) { Text("批量记录") }
        }
        undo?.takeIf { !batchMode && it.projectId == projectId }?.let { edit ->
          TextButton(onClick = { viewModel.undoEdit(edit) }, enabled = !editing) { Text("撤销批量") }
        }
      }
    },
  ) { padding ->
    val content = Modifier.fillMaxSize().padding(padding)
    if (devices == null) {
      Box(content, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else if (selected != null && batchMode) {
      BatchEvidenceEditor(projectId, selected, allGroups.getValue(requireNotNull(selectedName)),
        viewModel, content, onApplied = { batchMode = false })
    } else if (selected != null) {
      key(selectedName) {
        LazyColumn(
          modifier = content,
          contentPadding = PaddingValues(PageMargin, spacing.s),
          verticalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
          items(selected, key = { it.evidence.item.id }) { record ->
            EvidenceComparisonCard(
              record = record,
              onOpenItem = { onOpenItem(record.evidence.item.id) },
              onOpenPhoto = onOpenPhoto,
            )
          }
        }
      }
    } else {
      Column(content) {
        if (deviceTypes.isNotEmpty()) {
          OutlinedButton(
            onClick = { showTypeFilter = true },
            modifier = Modifier.padding(horizontal = PageMargin, vertical = spacing.xs),
          ) {
            Icon(Icons.Default.FilterList, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
              if (selectedTypes.size == deviceTypes.size) "全部设备类型" else "已选 ${selectedTypes.size} 类设备",
              modifier = Modifier.padding(start = spacing.s),
            )
          }
        }
        Box(Modifier.padding(horizontal = PageMargin)) {
          EvidenceFilterChips(listOf(EvidenceFilter.ALL, EvidenceFilter.NON_COMPLIANT, EvidenceFilter.COMPLIANT,
            EvidenceFilter.NOT_APPLICABLE, EvidenceFilter.UNRECORDED), status) {
            status = it
            selectedName = null
            listState.requestScrollToItem(0)
          }
        }
        LazyColumn(
          state = listState,
          modifier = Modifier.weight(1f),
          contentPadding = PaddingValues(PageMargin, spacing.s),
          verticalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
          if (groups.isEmpty()) {
            item {
              Text(if (deviceTypes.isEmpty()) "本项目还没有设备" else "当前筛选条件下没有取证项")
            }
          }
          items(groups.entries.toList(), key = { it.key }) { (name, records) ->
            Surface(
              onClick = { selectedName = name },
              shape = MaterialTheme.shapes.medium,
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(spacing.l),
                horizontalArrangement = Arrangement.spacedBy(spacing.m),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(records.first().evidence.item.name.trim(), modifier = Modifier.weight(1f))
                val count = records.distinctBy { it.device.id }.size
                val total = allGroups.getValue(name).distinctBy { it.device.id }.size
                Text("命中 $count / 共 $total 台", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Default.ChevronRight, contentDescription = null)
              }
            }
          }
        }
      }
    }
  }
  if (showTypeFilter && deviceTypes.isNotEmpty() && selected == null) {
    EvidenceTypeFilterSheet(
      deviceTypes = deviceTypes,
      selectedTypes = selectedTypes,
      onDismiss = { showTypeFilter = false },
      onApply = { selectedTypesToApply ->
        typeFilter = if (selectedTypesToApply.size == deviceTypes.size) null else ArrayList(selectedTypesToApply)
        selectedName = null
        listState.requestScrollToItem(0)
        showTypeFilter = false
      },
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EvidenceTypeFilterSheet(
  deviceTypes: List<String>,
  selectedTypes: Set<String>,
  onDismiss: () -> Unit,
  onApply: (Set<String>) -> Unit,
) {
  var draftTypes by rememberSaveable(deviceTypes, selectedTypes) { mutableStateOf<List<String>>(ArrayList(selectedTypes)) }
  val draftSelection = draftTypes.toSet()
  val allState = when (draftSelection.size) {
    0 -> ToggleableState.Off
    deviceTypes.size -> ToggleableState.On
    else -> ToggleableState.Indeterminate
  }
  val spacing = LocalSpacing.current
  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = spacing.m)) {
      Text("设备类型", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = PageMargin))
      Row(
        modifier = Modifier.fillMaxWidth()
          .triStateToggleable(allState, role = Role.Checkbox) {
            draftTypes = if (allState == ToggleableState.On) arrayListOf() else ArrayList(deviceTypes)
          }
          .padding(horizontal = PageMargin),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TriStateCheckbox(allState, onClick = null, modifier = Modifier.size(48.dp))
        Text("全选")
      }
      LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 360.dp)) {
        items(deviceTypes, key = { it }) { type ->
          val checked = type in draftSelection
          Row(
            modifier = Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) { selected ->
              draftTypes = ArrayList(if (selected) draftTypes + type else draftTypes - type)
            }.padding(horizontal = PageMargin),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Checkbox(checked, onCheckedChange = null, modifier = Modifier.size(48.dp))
            Text(type, modifier = Modifier.padding(vertical = spacing.xs))
          }
        }
      }
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = spacing.s),
        horizontalArrangement = Arrangement.spacedBy(spacing.s, Alignment.End),
      ) {
        TextButton(onClick = onDismiss) { Text("取消") }
        Button(onClick = { onApply(draftSelection) }, enabled = draftSelection.isNotEmpty()) { Text("应用") }
      }
    }
  }
}

@Composable
private fun EvidenceComparisonCard(
  record: DeviceEvidence,
  onOpenItem: () -> Unit,
  onOpenPhoto: (Long) -> Unit,
) {
  val (device, evidence) = record
  val item = evidence.item
  val colors = LocalEvidenceColors.current
  val spacing = LocalSpacing.current
  val (status, color) = when (item.conclusion) {
    EvidenceConclusion.NON_COMPLIANT -> "不符合" to colors.danger
    EvidenceConclusion.NOT_APPLICABLE -> "不适用" to colors.notApplicable
    EvidenceConclusion.COMPLIANT -> if (evidence.isRecorded) "符合" to colors.success else "未记录" to MaterialTheme.colorScheme.onSurfaceVariant
  }
  SectionCard {
    Row(
      modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpenItem),
      horizontalArrangement = Arrangement.spacedBy(spacing.s),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(device.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
      Text(status, color = color, style = MaterialTheme.typography.labelMedium)
      Icon(Icons.Default.ChevronRight, contentDescription = "打开取证记录")
    }
    Text(device.typeName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (item.note.isNotBlank()) {
      Text(item.note, modifier = Modifier.padding(top = spacing.s), style = MaterialTheme.typography.bodyMedium)
    }
    if (evidence.photos.isNotEmpty()) {
      EvidenceThumbnails(evidence.orderedPhotos, device.name, onOpenPhoto, Modifier.padding(top = spacing.s))
    }
  }
}

@Composable
internal fun EvidenceThumbnails(
  photos: List<PhotoEntity>,
  description: String,
  onOpenPhoto: (Long) -> Unit,
  modifier: Modifier = Modifier,
  contentPadding: PaddingValues = PaddingValues(),
) {
  LazyRow(
    modifier = modifier.fillMaxWidth(),
    contentPadding = contentPadding,
    horizontalArrangement = Arrangement.spacedBy(LocalSpacing.current.s),
  ) {
    itemsIndexed(photos, key = { _, photo -> photo.id }) { index, photo ->
      AsyncImage(
        model = File(photo.path),
        contentDescription = "查看${description}第 ${index + 1} 张照片",
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(64.dp).clip(MaterialTheme.shapes.small)
          .clickable(role = Role.Button) { onOpenPhoto(photo.id) },
      )
    }
  }
}
