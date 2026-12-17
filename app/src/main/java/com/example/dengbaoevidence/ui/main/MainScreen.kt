package com.example.dengbaoevidence.ui.main

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.dengbaoevidence.data.AppSettings
import com.example.dengbaoevidence.data.DeviceTypeWithItems
import com.example.dengbaoevidence.data.DeviceWithItems
import com.example.dengbaoevidence.data.EvidenceConclusion
import com.example.dengbaoevidence.data.EvidenceItemWithPhotos
import com.example.dengbaoevidence.data.ProjectSummary
import com.example.dengbaoevidence.data.ProjectSupplementPlan
import com.example.dengbaoevidence.data.conclusion
import com.example.dengbaoevidence.data.persistExportDirectory
import com.example.dengbaoevidence.theme.LocalEvidenceColors
import com.example.dengbaoevidence.theme.LocalSpacing
import com.example.dengbaoevidence.theme.tabular
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.example.dengbaoevidence.data.EvidenceFilter
import com.example.dengbaoevidence.data.hasScreenshotRequirement
import com.example.dengbaoevidence.data.isProjectOverview
import com.example.dengbaoevidence.data.progressPercent
import kotlinx.coroutines.flow.distinctUntilChanged

private val PageBackground: Color
  @Composable get() = MaterialTheme.colorScheme.background
private val Success: Color
  @Composable get() = LocalEvidenceColors.current.success
private val Danger: Color
  @Composable get() = LocalEvidenceColors.current.danger

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(
  viewModel: EvidenceViewModel,
  onOpenProject: (Long) -> Unit,
  onOpenTemplates: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val projects by viewModel.projects.collectAsStateWithLifecycle()
  var showCreateDialog by rememberSaveable { mutableStateOf(false) }

  Scaffold(
    containerColor = PageBackground,
    topBar = {
      PageTopBar(title = "我的项目", subtitle = "共 ${projects.size} 个项目") {
        IconButton(onClick = onOpenSettings) {
          Icon(Icons.Default.Settings, contentDescription = "设置")
        }
      }
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = { showCreateDialog = true },
        icon = { Icon(Icons.Default.Add, contentDescription = null) },
        text = { Text("新建项目") },
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
      )
    },
    bottomBar = {
      RootBottomBar(
        selected = RootTab.EVIDENCE,
        onOpenEvidence = {},
        onOpenTemplates = onOpenTemplates,
      )
    },
  ) { padding ->
    if (projects.isEmpty()) {
      EmptyState(
        icon = { Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(42.dp)) },
        title = "还没有项目",
        supporting = "点击右下角创建本次测评项目",
        modifier = Modifier.fillMaxSize().padding(padding),
      )
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(PageMargin, LocalSpacing.current.xs, PageMargin, 96.dp),
        verticalArrangement = Arrangement.spacedBy(LocalSpacing.current.m),
      ) {
        items(projects, key = { it.project.id }) { project ->
          ProjectRow(project = project, onClick = { onOpenProject(project.project.id) })
        }
      }
    }
  }

  if (showCreateDialog) {
    ProjectDetailsDialog(
      onDismiss = { showCreateDialog = false },
      onConfirm = { name, sLevel, aLevel ->
        showCreateDialog = false
        viewModel.createProject(name, sLevel, aLevel, onOpenProject)
      },
    )
  }
}

@Composable
private fun ProjectRow(project: ProjectSummary, onClick: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  val spacing = LocalSpacing.current
  Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = colors.surface) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(spacing.l),
      horizontalArrangement = Arrangement.spacedBy(spacing.m),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        modifier = Modifier.size(48.dp),
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shape = MaterialTheme.shapes.medium,
      ) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Folder, contentDescription = null) }
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(project.project.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
          "S${project.project.sLevel}A${project.project.aLevel} · ${project.deviceCount} 台设备 · ${formatDate(project.project.createdAt)}",
          style = MaterialTheme.typography.bodySmall.tabular(),
          color = colors.onSurfaceVariant,
        )
      }
      Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.outline)
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(
  projectId: Long,
  viewModel: EvidenceViewModel,
  onBack: () -> Unit,
  onOpenDevice: (Long) -> Unit,
  onBrowseEvidence: () -> Unit,
  onOpenMissing: (Long) -> Unit = onOpenDevice,
  onCreateTemplate: (Long) -> Unit = {},
  onImportTemplate: () -> Unit = {},
) {
  val project by remember(viewModel, projectId) { viewModel.observeProject(projectId) }.collectAsStateWithLifecycle(initialValue = null)
  val devices by remember(viewModel, projectId) { viewModel.observeDevices(projectId) }.collectAsStateWithLifecycle(initialValue = emptyList())
  val templates by viewModel.deviceTypes.collectAsStateWithLifecycle()
  val loaded by viewModel.templatesLoaded.collectAsStateWithLifecycle()
  val selectableTemplates = remember(templates) { templates.filterNot { it.template.isSystemTemplate } }
  var newTemplate by rememberSaveable { mutableStateOf(false) }
  var missingPicker by rememberSaveable { mutableStateOf(false) }
  val missingDevices = remember(devices) { devices.filter { it.missingKeyScreenshotCount > 0 } }
  val context = LocalContext.current
  val deviceListState = rememberLazyListState()
  val restoreScrollPosition = remember(projectId) { mutableStateOf(false) }
  var expandedTypes by remember(projectId) {
    mutableStateOf(AppSettings.expandedDeviceTypes(context, projectId))
  }
  var showCreateDialog by rememberSaveable { mutableStateOf(false) }
  var showProjectDetailsDialog by rememberSaveable { mutableStateOf(false) }
  var supplements by remember(projectId) { mutableStateOf<ProjectSupplementPlan?>(null) }
  var supplementBusy by remember(projectId) { mutableStateOf(false) }
  var showExportSheet by rememberSaveable { mutableStateOf(false) }
  var showDeleteExportReminder by rememberSaveable { mutableStateOf(false) }
  var showDeleteFinalDialog by rememberSaveable { mutableStateOf(false) }
  var deletingProject by remember(projectId) { mutableStateOf(false) }
  val exportState by viewModel.exportProgress.collectAsStateWithLifecycle()
  val projectImport by viewModel.projectImport.collectAsStateWithLifecycle()
  val importBusy by viewModel.projectImportBusy.collectAsStateWithLifecycle()
  val projectImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.prepareProjectImport(projectId, context, uri)
  }
  val exportingWord = exportState?.kind == ExportKind.WORD && exportState?.projectId == projectId
  val exportingPackage = exportState?.kind == ExportKind.PROJECT_PACKAGE && exportState?.projectId == projectId
  val exportProgress = exportState?.percent ?: 0
  val exportProgressMessage = exportState?.message.orEmpty()
  var pendingDefaultExport by rememberSaveable { mutableStateOf<DefaultExportTarget?>(null) }
  var pickerExport by rememberSaveable { mutableStateOf<DefaultExportTarget?>(null) }
  var pickerSetsDefault by rememberSaveable { mutableStateOf(false) }
  var compressWordImages by rememberSaveable { mutableStateOf(false) }

  LaunchedEffect(projectId, devices.size, expandedTypes) {
    if (!restoreScrollPosition.value && devices.isNotEmpty()) {
      val saved = AppSettings.projectListScrollPosition(context, projectId)
      deviceListState.scrollToItem(saved.index, saved.offset)
      restoreScrollPosition.value = true
    }
  }

  LaunchedEffect(projectId) {
    snapshotFlow {
      if (restoreScrollPosition.value && !deviceListState.isScrollInProgress)
        deviceListState.firstVisibleItemIndex to deviceListState.firstVisibleItemScrollOffset
      else null
    }.distinctUntilChanged().collect { position ->
      position?.let { (index, offset) -> AppSettings.setProjectListScrollPosition(context, projectId, index, offset) }
    }
  }

  fun openDeviceFromProject(deviceId: Long) {
    AppSettings.setProjectListScrollPosition(
      context,
      projectId,
      deviceListState.firstVisibleItemIndex,
      deviceListState.firstVisibleItemScrollOffset,
    )
    onOpenDevice(deviceId)
  }
  fun startExport(target: DefaultExportTarget, directory: Uri, useSubdirectory: Boolean) {
    when (target) {
      DefaultExportTarget.PROJECT_PACKAGE -> viewModel.exportProjectPackage(projectId, context, directory, useSubdirectory)
      DefaultExportTarget.WORD -> viewModel.exportKeyScreenshotsWord(projectId, context, directory, useSubdirectory, compressWordImages)
    }
  }
  val exportDirectoryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    val target = pickerExport
    pickerExport = null
    if (uri != null && target != null) {
      val ready = runCatching {
        if (pickerSetsDefault) {
          persistExportDirectory(context, uri)
        }
      }.isSuccess
      if (ready) startExport(target, uri, pickerSetsDefault) else viewModel.reportExportLocationError()
    }
  }
  val grouped = devices.groupBy { it.device.typeName }
  val exportBusy = exportState != null
  val projectActionsEnabled = project != null && !exportBusy && !importBusy && projectImport == null && !supplementBusy
  val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
  val spacing = LocalSpacing.current

  Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    containerColor = PageBackground,
    topBar = {
      PageTopBar(
        title = project?.name ?: "项目",
        subtitle = project?.let { "S${it.sLevel}A${it.aLevel} · 创建于 ${formatDate(it.createdAt)}" },
        onBack = onBack,
        scrollBehavior = scrollBehavior,
      ) {
        IconButton(onClick = { showExportSheet = true }, enabled = projectActionsEnabled) {
          Icon(Icons.Default.IosShare, contentDescription = "导出")
        }
        OverflowMenu(
          actions = buildList {
            add(OverflowAction("导入项目浏览包", Icons.Default.FileDownload) {
              projectImportPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            })
            add(OverflowAction("编辑项目信息", Icons.Default.Edit) { showProjectDetailsDialog = true })
            if (project?.let { it.sLevel == 3 || it.aLevel == 3 } == true) {
              add(OverflowAction("补齐等级取证项", Icons.Default.Add) {
                supplementBusy = true
                viewModel.previewProjectSupplements(projectId) { preview ->
                  supplements = preview
                  supplementBusy = false
                }
              })
            }
            add(OverflowAction("删除项目", Icons.Default.DeleteOutline, destructive = true) { showDeleteExportReminder = true })
          },
          enabled = projectActionsEnabled,
        )
      }
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = { if (projectActionsEnabled) showCreateDialog = true },
        icon = { Icon(Icons.Default.Add, contentDescription = null) },
        text = { Text("添加设备") },
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
      )
    },
  ) { padding ->
    LazyColumn(
      state = deviceListState,
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(PageMargin, spacing.xs, PageMargin, 96.dp),
      verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
      if (exportingPackage || exportingWord) {
        item(key = "export_progress") {
          ProjectExportProgress(
            title = if (exportingPackage) "正在导出项目浏览包" else "正在导出 Word",
            progress = exportProgress,
            message = exportProgressMessage,
          )
        }
      }
      if (devices.isEmpty()) {
        item(key = "empty") {
          EmptyState(
            icon = { Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(42.dp)) },
            title = "还没有设备",
            supporting = "添加设备后会自动复制对应的取证项模板",
            modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
          )
        }
      } else {
        item(key = "overview") {
          ProjectOverview(devices) {
            if (missingDevices.size == 1) onOpenMissing(missingDevices.single().device.id)
            else missingPicker = true
          }
        }
        item(key = "devices_label") {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("设备", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onBrowseEvidence, enabled = project != null) { Text("按取证项浏览") }
          }
        }
      }
      grouped.forEach { (typeName, typeDevices) ->
        val expanded = typeName in expandedTypes
        item(key = "group_$typeName") {
          DeviceGroupCard(
            typeName = typeName,
            devices = typeDevices,
            expanded = expanded,
            onToggle = {
              expandedTypes = if (expanded) expandedTypes - typeName else expandedTypes + typeName
              AppSettings.setDeviceTypeExpanded(context, projectId, typeName, !expanded)
            },
            onOpenDevice = ::openDeviceFromProject,
          )
        }
      }
    }
  }

  if (importBusy && projectImport == null) {
    AlertDialog(onDismissRequest = {}, title = { Text("正在校验项目浏览包") },
      text = { Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp))
        Text("正在检查数据和原图完整性，请稍候…")
      } }, confirmButton = {})
  }
  projectImport?.takeIf { it.projectId == projectId }?.let { pending ->
    ProjectImportDialog(pending, importBusy, project?.name.orEmpty(), viewModel)
  }

  if (showExportSheet) {
    ProjectExportSheet(
      enabled = projectActionsEnabled,
      onDismiss = { showExportSheet = false },
      onSelect = { target ->
        showExportSheet = false
        compressWordImages = false
        pendingDefaultExport = target
      },
    )
  }

  if (missingPicker) {
    AlertDialog(
      onDismissRequest = { missingPicker = false },
      title = { Text("缺关键截图的设备") },
      text = {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
          items(missingDevices, key = { it.device.id }) { row ->
            TextButton(onClick = { missingPicker = false; onOpenMissing(row.device.id) }) {
              Text("${row.device.name} · 缺 ${row.missingKeyScreenshotCount} 项")
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = { missingPicker = false }) { Text("关闭") } },
    )
  }
  if (newTemplate) {
    NameDialog("新建设备类型模板", "设备类型名称", "创建", onDismiss = { newTemplate = false },
      onConfirm = { name ->
        newTemplate = false
        viewModel.createDeviceType(name, onCreated = onCreateTemplate)
      })
  }
  if (showCreateDialog) {
    CreateDeviceDialog(
      loaded = loaded,
      lastId = remember(projectId) { AppSettings.lastTemplateId(context, projectId) },
      onCreateTemplate = { showCreateDialog = false; newTemplate = true },
      onImportTemplate = { showCreateDialog = false; onImportTemplate() },
      templates = selectableTemplates,
      onDismiss = { showCreateDialog = false },
      onConfirm = { name, templateId ->
        showCreateDialog = false
        viewModel.createDevice(projectId, name, templateId) { deviceId ->
          AppSettings.setLastTemplate(context, projectId, templateId)
          onOpenDevice(deviceId)
        }
      },
    )
  }

  if (showProjectDetailsDialog) {
    project?.let { current ->
      ProjectDetailsDialog(
        initialName = current.name,
        initialSLevel = current.sLevel,
        initialALevel = current.aLevel,
        onDismiss = { showProjectDetailsDialog = false },
        onConfirm = { name, sLevel, aLevel ->
          showProjectDetailsDialog = false
          viewModel.updateProjectDetails(projectId, name, sLevel, aLevel)
        },
      )
    }
  }

  supplements?.let { preview ->
    ProjectSupplementsDialog(
      preview = preview,
      onDismiss = { supplements = null },
      onConfirm = {
        supplements = null
        supplementBusy = true
        viewModel.applyProjectSupplements(preview) { supplementBusy = false }
      },
    )
  }

  if (showDeleteExportReminder) {
    val photoCount = devices.sumOf { device -> device.items.sumOf { item -> item.photos.size } }
    AlertDialog(
      onDismissRequest = { showDeleteExportReminder = false },
      title = { Text("删除项目前先确认") },
      text = {
        Text(
          "删除项目会同时删除原始取证照片。请先确认已经导出“项目浏览包 ZIP”完成留存；浏览包的 originals 目录包含全部原图。当前项目共有 $photoCount 张原始照片。",
        )
      },
      confirmButton = {
        TextButton(onClick = {
          showDeleteExportReminder = false
          showDeleteFinalDialog = true
        }) { Text("已导出，继续") }
      },
      dismissButton = {
        TextButton(onClick = { showDeleteExportReminder = false }) { Text("取消，先去导出") }
      },
    )
  }

  if (showDeleteFinalDialog) {
    val itemCount = devices.sumOf { device -> device.items.size }
    val photoCount = devices.sumOf { device -> device.items.sumOf { item -> item.photos.size } }
    DeleteConfirmationDialog(
      title = "确认永久删除项目？",
      message = "此操作不可撤销，将永久删除项目、${devices.size} 台设备、$itemCount 个取证项、$photoCount 张原始照片，以及备注和符合性记录。请确认继续删除。",
      deleting = deletingProject,
      onDismiss = { showDeleteFinalDialog = false },
      onConfirm = {
        deletingProject = true
        viewModel.deleteProject(projectId) { deleted ->
          deletingProject = false
          if (deleted) {
            showDeleteFinalDialog = false
            AppSettings.clearProjectUiState(context, projectId)
            onBack()
          }
        }
      },
    )
  }

  pendingDefaultExport?.let { target ->
    val exportName = if (target == DefaultExportTarget.PROJECT_PACKAGE) "项目浏览包 ZIP" else "关键设备截图 Word"
    AlertDialog(
      onDismissRequest = { pendingDefaultExport = null },
      title = { Text("选择导出位置") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
          Text(if (AppSettings.exportRootTreeUri(context) == null) "尚未设置默认导出位置，请先选择一个目录。" else "是否将${exportName}保存到默认导出位置？")
          if (target == DefaultExportTarget.WORD) {
            Row(
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(compressWordImages, role = Role.Switch) { compressWordImages = it },
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("压缩截图")
                Text("缩小本次导出的 Word 文件", style = MaterialTheme.typography.bodySmall)
              }
              Switch(checked = compressWordImages, onCheckedChange = null)
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = {
          pendingDefaultExport = null
          val root = AppSettings.exportRootTreeUri(context)
          if (root == null) {
            pickerExport = target
            pickerSetsDefault = true
            exportDirectoryPicker.launch(null)
          } else startExport(target, root, true)
        }) { Text("保存到默认位置") }
      },
      dismissButton = {
        Row {
          TextButton(onClick = { pendingDefaultExport = null }) { Text("取消") }
          TextButton(onClick = {
            pendingDefaultExport = null
            pickerExport = target
            pickerSetsDefault = false
            exportDirectoryPicker.launch(null)
          }) { Text("选择其他位置") }
        }
      },
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectExportSheet(
  enabled: Boolean,
  onDismiss: () -> Unit,
  onSelect: (DefaultExportTarget) -> Unit,
) {
  val spacing = LocalSpacing.current
  ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
    Column(modifier = Modifier.navigationBarsPadding().padding(bottom = spacing.m)) {
      Text(
        "导出项目文件",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = PageMargin, vertical = spacing.s),
      )
      ActionRow(
        icon = Icons.Default.Folder,
        title = "项目浏览包 ZIP",
        supporting = "在电脑浏览器中离线查看。originals 保存全部原图，thumbnails 仅用于网页预览。",
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button) { onSelect(DefaultExportTarget.PROJECT_PACKAGE) },
      )
      ActionRow(
        icon = Icons.AutoMirrored.Filled.Notes,
        title = "关键设备截图 Word",
        supporting = "按设备汇总关键截图。设置了 Word 模板时，内容追加在模板末尾。",
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button) { onSelect(DefaultExportTarget.WORD) },
      )
    }
  }
}

@Composable
private fun ProjectExportProgress(title: String, progress: Int, message: String) {
  val spacing = LocalSpacing.current
  val colors = MaterialTheme.colorScheme
  SectionCard {
    Row(
      horizontalArrangement = Arrangement.spacedBy(spacing.s),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
      Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
      CountText("$progress%")
    }
    Spacer(Modifier.height(spacing.s))
    SlimProgress(progress / 100f, colors.primary)
    if (message.isNotBlank()) {
      Spacer(Modifier.height(spacing.xs))
      Text(message, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
  }
}

@Composable
private fun ProjectOverview(devices: List<DeviceWithItems>, onMissing: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  val evidenceColors = LocalEvidenceColors.current
  val spacing = LocalSpacing.current
  val recorded = devices.sumOf { it.recordedCount }
  val total = devices.sumOf { it.totalCount }
  val progress = if (total == 0) 0f else recorded.toFloat() / total
  val animated by animateFloatAsState(progress, label = "project progress")
  val progressColor = if (progress >= 1f) evidenceColors.success else colors.primary
  val missing = devices.count { it.missingKeyScreenshotCount > 0 }
  val unable = devices.count { !it.device.requiresEvidence }

  SectionCard {
    Row(
      horizontalArrangement = Arrangement.spacedBy(spacing.l),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
          progress = { animated },
          modifier = Modifier.size(76.dp),
          color = progressColor,
          trackColor = evidenceColors.progressTrack,
          strokeWidth = 8.dp,
          strokeCap = StrokeCap.Round,
          gapSize = 0.dp,
        )
        Text(
          buildAnnotatedString {
            val percent = progressPercent(recorded, total)
            if (percent == null) append("—") else {
              append(percent.toString())
              withStyle(SpanStyle(fontSize = MaterialTheme.typography.labelSmall.fontSize)) { append("%") }
            }
          },
          modifier = Modifier.widthIn(max = 57.dp),
          style = MaterialTheme.typography.titleMedium.tabular(),
          color = progressColor,
          maxLines = 1,
          autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 16.sp),
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
          buildAnnotatedString {
            if (total == 0) { append("暂无计入进度的取证项"); return@buildAnnotatedString }
            append("已记录 ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(recorded.toString()) }
            append(" 项，共 $total 项")
          },
          style = MaterialTheme.typography.bodyMedium.tabular(),
        )
        OverviewStat("${devices.size} 台设备", colors.primary, colors.onSurfaceVariant)
        if (missing > 0) {
          TextButton(onClick = onMissing, contentPadding = PaddingValues(0.dp)) {
            OverviewStat("$missing 台缺关键截图 ›", evidenceColors.danger, evidenceColors.danger)
          }
        } else if (total > 0 && devices.any { it.hasScreenshotRequirement() }) {
          OverviewStat("关键截图已齐", evidenceColors.success, evidenceColors.success)
        }
        if (unable > 0) OverviewStat("$unable 台提醒已关闭", evidenceColors.warning, evidenceColors.warning)
      }
    }
  }
}

@Composable
private fun OverviewStat(text: String, dot: Color, color: Color) {
  Row(
    horizontalArrangement = Arrangement.spacedBy(LocalSpacing.current.s),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(6.dp).background(dot, CircleShape))
    Text(text, style = MaterialTheme.typography.bodySmall.tabular(), color = color)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceGroupCard(
  typeName: String,
  devices: List<DeviceWithItems>,
  expanded: Boolean,
  onToggle: () -> Unit,
  onOpenDevice: (Long) -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val evidenceColors = LocalEvidenceColors.current
  val spacing = LocalSpacing.current
  val incomplete = devices.count { it.missingKeyScreenshotCount > 0 }
  val unable = devices.count { !it.device.requiresEvidence }
  val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "group expansion")

  Surface(color = colors.surface, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
    Column {
      Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).padding(spacing.l),
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FlowRow(
          modifier = Modifier.weight(1f),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalArrangement = Arrangement.spacedBy(spacing.xs),
          itemVerticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.padding(end = spacing.s)) {
            Text(typeName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${devices.size} 台", style = MaterialTheme.typography.bodySmall.tabular(), color = colors.onSurfaceVariant)
          }
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
          ) {
            if (unable > 0) StatusChip("提醒已关闭 $unable", evidenceColors.warning, evidenceColors.warningSoft)
            if (incomplete > 0) {
              StatusChip("缺截图 $incomplete", evidenceColors.danger, evidenceColors.dangerSoft)
            } else if (devices.any { it.totalCount > 0 && it.hasScreenshotRequirement() }) {
              StatusChip("截图完整", evidenceColors.success, evidenceColors.successSoft)
            }
          }
        }
        Icon(
          Icons.Default.ExpandMore,
          contentDescription = if (expanded) "折叠" else "展开",
          modifier = Modifier.rotate(rotation),
          tint = colors.onSurfaceVariant,
        )
      }
      AnimatedVisibility(visible = expanded) {
        Column {
          devices.forEach { device ->
            HorizontalDivider(color = evidenceColors.divider)
            key(device.device.id) {
              DeviceRow(device = device, onClick = { onOpenDevice(device.device.id) })
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceRow(device: DeviceWithItems, onClick: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  val evidenceColors = LocalEvidenceColors.current
  val spacing = LocalSpacing.current
  val progress = if (device.totalCount == 0) 0f else device.recordedCount.toFloat() / device.totalCount
  val progressColor = if (progress >= 1f) evidenceColors.success else colors.primary

  Row(
    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(spacing.l),
    horizontalArrangement = Arrangement.spacedBy(spacing.m),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
      Row(
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FlowRow(
          modifier = Modifier.weight(1f),
          horizontalArrangement = Arrangement.spacedBy(spacing.s),
          verticalArrangement = Arrangement.spacedBy(spacing.xs),
          itemVerticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            device.device.name,
            style = MaterialTheme.typography.titleSmall,
            color = if (device.device.requiresEvidence) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (!device.device.requiresEvidence) FilledTag("提醒已关闭", evidenceColors.warning, evidenceColors.warningSoft)
        }
        CountText("${device.recordedCount}/${device.totalCount}", color = if (progress >= 1f) progressColor else colors.onSurfaceVariant)
      }
      SlimProgress(progress, progressColor)
      if (device.missingKeyScreenshotCount > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Default.Error, contentDescription = null, tint = evidenceColors.danger, modifier = Modifier.size(16.dp))
          Text(
            "${device.missingKeyScreenshotCount} 项关键截图未拍摄",
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = evidenceColors.danger,
          )
        }
      }
    }
    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.outline)
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceScreen(
  deviceId: Long,
  viewModel: EvidenceViewModel,
  onBack: () -> Unit,
  onOpenItem: (Long) -> Unit,
  onCapture: (Long) -> Unit,
  onOpenPhoto: (Long) -> Unit,
  missingOnly: Boolean = false,
) {
  val device by remember(viewModel, deviceId) { viewModel.observeDevice(deviceId) }.collectAsStateWithLifecycle(initialValue = null)
  var showAddDialog by rememberSaveable { mutableStateOf(false) }
  var showRenameDialog by rememberSaveable { mutableStateOf(false) }
  var filter by rememberSaveable(deviceId) {
    mutableStateOf(if (missingOnly) EvidenceFilter.MISSING_KEY else EvidenceFilter.ALL)
  }
  val itemListState = rememberLazyListState()
  var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
  var deletingDevice by remember(deviceId) { mutableStateOf(false) }

  val spacing = LocalSpacing.current
  Scaffold(
    containerColor = PageBackground,
    topBar = {
      PageTopBar(
        title = device?.device?.name ?: "设备",
        subtitle = device?.device?.typeName,
        onBack = onBack,
      ) {
        IconButton(onClick = { showAddDialog = true }, enabled = device != null) {
          Icon(Icons.Default.Add, contentDescription = "临时添加取证项")
        }
        if (device?.device?.isProjectOverview == false) OverflowMenu(
          actions = listOf(
            OverflowAction("修改设备名称", Icons.Default.Edit) { showRenameDialog = true },
            OverflowAction("删除设备", Icons.Default.DeleteOutline, destructive = true) { showDeleteDialog = true },
          ),
          enabled = device != null,
        )
      }
    },
  ) { padding ->
    val current = device
    if (current == null) {
      Box(Modifier.fillMaxSize().padding(padding))
    } else {
      val orderedItems = remember(current, filter) {
        current.orderedItems.filter { filter.matches(it, current.device.requiresEvidence) }
      }
      LazyColumn(
        state = itemListState,
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(PageMargin, spacing.xs, PageMargin, 32.dp),
      ) {
        item {
          DeviceProgressHeader(
            device = current,
            onRequiresEvidenceChange = { viewModel.setDeviceRequiresEvidence(deviceId, it) },
          )
        }
        if (current.items.isNotEmpty()) {
          item(key = "filters") {
            EvidenceFilterChips(
              listOf(EvidenceFilter.ALL, EvidenceFilter.UNRECORDED, EvidenceFilter.MISSING_KEY, EvidenceFilter.NON_COMPLIANT),
              filter,
            ) { filter = it; itemListState.requestScrollToItem(0) }
          }
          if (orderedItems.isEmpty()) {
            item(key = "no_results") {
              Text("没有符合筛选条件的取证项", modifier = Modifier.padding(vertical = spacing.m))
            }
          }
        }
        itemsIndexed(orderedItems, key = { _, evidence -> evidence.item.id }) { index, evidence ->
          EvidenceRow(
            evidence = evidence,
            requiresEvidence = current.device.requiresEvidence,
            shape = groupedRowShape(index, orderedItems.size),
            showDivider = index > 0,
            onClick = { onOpenItem(evidence.item.id) },
            onCapture = { onCapture(evidence.item.id) },
            onOpenPhoto = onOpenPhoto,
          )
        }
      }
    }
  }

  if (showAddDialog) {
    NameDialog(
      title = "临时添加取证项",
      label = "取证项名称",
      confirmText = "添加",
      onDismiss = { showAddDialog = false },
      onConfirm = { name ->
        showAddDialog = false
        viewModel.addTemporaryItem(deviceId, name, onOpenItem)
      },
    )
  }

  if (showRenameDialog) {
    device?.let { current ->
      NameDialog(
        title = "修改设备名称",
        label = "设备名称",
        confirmText = "保存",
        initialName = current.device.name,
        onDismiss = { showRenameDialog = false },
        onConfirm = { name ->
          showRenameDialog = false
          viewModel.renameDevice(deviceId, name)
        },
      )
    }
  }

  if (showDeleteDialog) {
    device?.let { current ->
      val photoCount = current.items.sumOf { item -> item.photos.size }
      DeleteConfirmationDialog(
        title = "删除这台设备？",
        message = "将删除 ${current.items.size} 个取证项和 $photoCount 张原始照片。此操作无法撤销。",
        deleting = deletingDevice,
        onDismiss = { showDeleteDialog = false },
        onConfirm = {
          deletingDevice = true
          viewModel.deleteDevice(deviceId) { deleted ->
            deletingDevice = false
            if (deleted) {
              showDeleteDialog = false
              onBack()
            }
          }
        },
      )
    }
  }
}

@Composable
private fun DeleteConfirmationDialog(
  title: String,
  message: String,
  deleting: Boolean,
  onDismiss: () -> Unit,
  onConfirm: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = { if (!deleting) onDismiss() },
    title = { Text(title) },
    text = { Text(message) },
    confirmButton = {
      TextButton(onClick = onConfirm, enabled = !deleting) {
        if (deleting) {
          CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
          Text("删除", color = Danger)
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !deleting) { Text("取消") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceProgressHeader(device: DeviceWithItems, onRequiresEvidenceChange: (Boolean) -> Unit) {
  val colors = MaterialTheme.colorScheme
  val evidenceColors = LocalEvidenceColors.current
  val spacing = LocalSpacing.current
  val items = device.progressItems
  val recorded = items.filter { it.isRecorded }
  val counts = recorded.groupingBy { it.item.conclusion }.eachCount()
  val segments = listOf(
    ProgressSegment("符合", counts[EvidenceConclusion.COMPLIANT] ?: 0, evidenceColors.success),
    ProgressSegment("不符合", counts[EvidenceConclusion.NON_COMPLIANT] ?: 0, evidenceColors.danger),
    ProgressSegment("不适用", counts[EvidenceConclusion.NOT_APPLICABLE] ?: 0, evidenceColors.notApplicable),
    ProgressSegment("未记录", items.size - recorded.size, evidenceColors.progressTrack),
  )

  SectionCard {
    Column(verticalArrangement = Arrangement.spacedBy(spacing.m)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("取证进度", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text(
          buildAnnotatedString {
            append(recorded.size.toString())
            withStyle(SpanStyle(color = colors.onSurfaceVariant, fontSize = MaterialTheme.typography.bodyMedium.fontSize)) {
              append(" / ${items.size}")
            }
          },
          style = MaterialTheme.typography.titleLarge.tabular(),
          color = if (items.isNotEmpty() && recorded.size == items.size) evidenceColors.success else colors.primary,
        )
      }
      val segmentShape = RoundedCornerShape(3.dp)
      if (items.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(10.dp).background(evidenceColors.progressTrack, segmentShape))
      } else {
        Row(
          modifier = Modifier.fillMaxWidth().height(10.dp).clearAndSetSemantics {
            progressBarRangeInfo = ProgressBarRangeInfo(recorded.size.toFloat(), 0f..items.size.toFloat())
          },
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          segments.filter { it.count > 0 }.forEach { segment ->
            Box(Modifier.weight(segment.count.toFloat()).height(10.dp).background(segment.color, segmentShape))
          }
        }
      }
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
      ) {
        segments.forEach { segment ->
          Row(
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(Modifier.size(8.dp).background(segment.color, RoundedCornerShape(2.dp)))
            Text(
              buildAnnotatedString {
                append("${segment.label} ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(segment.count.toString()) }
              },
              style = MaterialTheme.typography.bodySmall.tabular(),
              color = colors.onSurfaceVariant,
            )
          }
        }
      }
      if (device.missingKeyScreenshotCount > 0) {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          color = evidenceColors.dangerSoft,
          contentColor = evidenceColors.danger,
          shape = MaterialTheme.shapes.medium,
        ) {
          Row(
            modifier = Modifier.padding(spacing.m),
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(Icons.Default.Error, contentDescription = null, modifier = Modifier.size(16.dp))
            Text("${device.missingKeyScreenshotCount} 项关键截图还没拍", style = MaterialTheme.typography.bodySmall.tabular())
          }
        }
      }
      HorizontalDivider(color = evidenceColors.divider)
      Row(horizontalArrangement = Arrangement.spacedBy(spacing.s), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
          Text("本设备需要取证", style = MaterialTheme.typography.titleSmall)
          Text(
            "关闭后不再提醒缺关键截图，不影响取证进度",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
          )
        }
        Switch(
          checked = device.device.requiresEvidence,
          onCheckedChange = onRequiresEvidenceChange,
          modifier = Modifier.semantics { contentDescription = "本设备需要取证" },
        )
      }
    }
  }
}

private data class ProgressSegment(val label: String, val count: Int, val color: Color)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EvidenceRow(
  evidence: EvidenceItemWithPhotos,
  requiresEvidence: Boolean,
  shape: Shape,
  showDivider: Boolean,
  onClick: () -> Unit,
  onCapture: () -> Unit,
  onOpenPhoto: (Long) -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val evidenceColors = LocalEvidenceColors.current
  val spacing = LocalSpacing.current
  val item = evidence.item
  val photos = remember(evidence.photos) { evidence.orderedPhotos }
  val missingKey = evidence.state.needsKeyScreenshot(requiresEvidence)
  val noncompliant = item.conclusion == EvidenceConclusion.NON_COMPLIANT
  val (statusText, statusColor) = when {
    noncompliant -> (if (evidence.isRecorded) "不符合" else "不符合 · 待补证据") to evidenceColors.danger
    !evidence.isRecorded && missingKey -> "关键截图未拍" to evidenceColors.danger
    !evidence.isRecorded -> "未记录" to evidenceColors.pending
    item.isNotApplicable -> "不适用" to evidenceColors.notApplicable
    else -> "符合" to evidenceColors.success
  }
  val statusTextColor = if ((!evidence.isRecorded && !missingKey && !noncompliant) || item.isNotApplicable) {
    colors.onSurfaceVariant
  } else statusColor

  Surface(onClick = onClick, shape = shape, color = colors.surface, modifier = Modifier.fillMaxWidth()) {
    Column {
      if (showDivider) {
        HorizontalDivider(modifier = Modifier.padding(start = 38.dp), color = evidenceColors.divider)
      }
      Row(
        modifier = Modifier.padding(horizontal = spacing.l, vertical = spacing.m),
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        StatusDot(statusColor, hollow = !evidence.isRecorded)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              item.name,
              style = MaterialTheme.typography.bodyLarge,
              fontWeight = FontWeight.Medium,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            if (item.isKeyScreenshot) {
              OutlinedTag("关键", evidenceColors.keyScreenshot)
            } else if (item.isTemporary) {
              FilledTag("临时", colors.onSurfaceVariant, evidenceColors.neutralSoft)
            }
          }
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
          ) {
            Text(statusText, style = MaterialTheme.typography.labelMedium, color = statusTextColor)
            if (evidence.photos.isNotEmpty()) {
              EvidenceMeta(Icons.Default.Image, "${evidence.photos.size} 张")
            }
            if ((evidence.isRecorded || noncompliant) && missingKey) {
              Text("缺关键截图", style = MaterialTheme.typography.labelMedium, color = evidenceColors.danger)
            }
          }
          if (item.note.isNotBlank()) {
            Text(
              item.note,
              style = MaterialTheme.typography.bodySmall,
              color = colors.onSurfaceVariant,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        // The surrounding 48 dp box gives the camera a full touch target.
        Box(
          modifier = Modifier.size(48.dp).clickable(role = Role.Button, onClick = onCapture)
            .semantics { contentDescription = "拍摄${item.name}" },
          contentAlignment = Alignment.Center,
        ) {
          Surface(
            modifier = Modifier.size(46.dp),
            shape = MaterialTheme.shapes.medium,
            color = if (missingKey) colors.primary else colors.primaryContainer,
            contentColor = if (missingKey) colors.onPrimary else colors.onPrimaryContainer,
          ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.CameraAlt, contentDescription = null) }
          }
        }
      }
      if (photos.isNotEmpty()) {
        EvidenceThumbnails(
          photos = photos,
          description = item.name,
          onOpenPhoto = onOpenPhoto,
          modifier = Modifier.padding(bottom = spacing.m),
          contentPadding = PaddingValues(horizontal = spacing.l),
        )
      }
    }
  }
}

@Composable
private fun EvidenceMeta(icon: ImageVector, text: String) {
  val color = MaterialTheme.colorScheme.onSurfaceVariant
  Row(
    horizontalArrangement = Arrangement.spacedBy(LocalSpacing.current.xs),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
    Text(text, style = MaterialTheme.typography.labelMedium.tabular(), color = color)
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EvidenceItemScreen(
  itemId: Long,
  viewModel: EvidenceViewModel,
  onBack: () -> Unit,
  onCapture: () -> Unit,
  onOpenPhoto: (Long) -> Unit,
) {
  val evidence by remember(viewModel, itemId) { viewModel.observeEvidenceItem(itemId) }.collectAsStateWithLifecycle(initialValue = null)
  val statuses by viewModel.saveStatuses.collectAsStateWithLifecycle()
  val current = evidence

  if (current == null) {
    Scaffold(
      containerColor = PageBackground,
      topBar = { PageTopBar(title = "取证项", onBack = onBack) },
    ) { padding ->
      Box(Modifier.fillMaxSize().padding(padding))
    }
    return
  }

  var note by rememberSaveable(current.item.id, stateSaver = TextFieldValue.Saver) {
    mutableStateOf(TextFieldValue(viewModel.pendingNote(itemId) ?: current.item.note))
  }
  var draftDirty by rememberSaveable(itemId) { mutableStateOf(false) }
  val saves = statuses[itemId] ?: ItemSaves()
  // Reconcile only when a saved editor is first attached, never on each IME composition.
  var reviewDraft by remember(itemId) {
    mutableStateOf(draftDirty && viewModel.pendingNote(itemId) == null && note.text != current.item.note)
  }
  LaunchedEffect(itemId, current.item.note, saves.note) {
    if (note.text == current.item.note) draftDirty = false
    else if (!draftDirty && viewModel.pendingNote(itemId) == null) note = TextFieldValue(current.item.note)
  }
  if (reviewDraft) {
    AlertDialog(
      onDismissRequest = {},
      title = { Text("发现未保存的备注") },
      text = {
        Text("草稿：${note.text}\n\n已保存：${current.item.note}", Modifier.verticalScroll(rememberScrollState()))
      },
      confirmButton = { TextButton(onClick = {
        reviewDraft = false
        viewModel.updateNote(itemId, note.text)
      }) { Text("保存草稿") } },
      dismissButton = { TextButton(onClick = {
        reviewDraft = false
        draftDirty = false
        note = TextFieldValue(current.item.note)
      }) { Text("保留已保存内容") } },
    )
  }
  val context = LocalContext.current
  val gallery by viewModel.gallerySave.collectAsStateWithLifecycle()
  val isImporting = gallery != null
  val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
    if (uris.isNotEmpty()) viewModel.importPhotos(itemId, context.applicationContext, uris)
  }
  fun openGallery() {
    if (!isImporting) importLauncher.launch("image/*")
  }
  BackHandler { onBack() }

  val colors = MaterialTheme.colorScheme
  val evidenceColors = LocalEvidenceColors.current
  val spacing = LocalSpacing.current
  val haptics = LocalHapticFeedback.current
  val showConclusionIcon = LocalDensity.current.fontScale <= 1.3f
  val imeVisible = WindowInsets.isImeVisible
  Scaffold(
    containerColor = PageBackground,
    topBar = {
      PageTopBar(title = current.item.name, onBack = onBack) {
        SaveStatusLabel(saves, { viewModel.updateNote(itemId, note.text) },
          { viewModel.retryConclusion(itemId) }, ::openGallery)
      }
    },
    bottomBar = {
      if (!imeVisible) {
        EvidencePhotoActions(
          hasPhotos = current.photos.isNotEmpty(),
          isImporting = isImporting,
          onOpenGallery = ::openGallery,
          onCapture = onCapture,
        )
      }
    },
  ) { padding ->
    Column(
      modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
        .verticalScroll(rememberScrollState()).padding(horizontal = PageMargin).padding(top = spacing.xs, bottom = spacing.xl),
      verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
      if (current.item.verificationMethod.isNotBlank()) {
        var expanded by rememberSaveable(itemId) { mutableStateOf(false) }
        SectionCard {
          TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
            Text(if (expanded) "核查方式 · 收起" else "核查方式 · 展开")
          }
          SelectionContainer {
            Text(current.item.verificationMethod, style = MaterialTheme.typography.bodyMedium,
              maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
          }
        }
      }
      SectionCard {
        Text("核查结论", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(spacing.s))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          listOf(
            EvidenceConclusion.COMPLIANT to "符合",
            EvidenceConclusion.NON_COMPLIANT to "不符合",
            EvidenceConclusion.NOT_APPLICABLE to "不适用",
          ).forEachIndexed { index, (conclusion, label) ->
            val selected = current.item.conclusion == conclusion
            val (container, content) = when (conclusion) {
              EvidenceConclusion.COMPLIANT -> evidenceColors.successSoft to evidenceColors.success
              EvidenceConclusion.NON_COMPLIANT -> evidenceColors.dangerSoft to evidenceColors.danger
              EvidenceConclusion.NOT_APPLICABLE -> evidenceColors.neutralSoft to colors.onSurfaceVariant
            }
            SegmentedButton(
              selected = selected,
              onClick = {
                if (!selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                viewModel.updateConclusion(itemId, conclusion)
              },
              shape = SegmentedButtonDefaults.itemShape(index = index, count = 3),
              colors = SegmentedButtonDefaults.colors(activeContainerColor = container, activeContentColor = content),
              contentPadding = PaddingValues(horizontal = spacing.s, vertical = spacing.s),
              label = { Text(label) },
              icon = {
                if (selected && showConclusionIcon) {
                  Icon(
                    when (conclusion) {
                      EvidenceConclusion.COMPLIANT -> Icons.Default.CheckCircle
                      EvidenceConclusion.NON_COMPLIANT -> Icons.Default.Error
                      EvidenceConclusion.NOT_APPLICABLE -> Icons.Default.RemoveCircleOutline
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                  )
                }
              },
            )
          }
        }
      }

      SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("取证照片", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
          CountText("${current.photos.size} 张")
        }
        Spacer(Modifier.height(spacing.m))
        if (current.photos.isEmpty()) {
          Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 112.dp)
              .border(1.dp, evidenceColors.photoBorder, MaterialTheme.shapes.medium).padding(spacing.m),
            verticalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Icon(Icons.Default.Image, contentDescription = null, tint = colors.onSurfaceVariant)
            Text("还没有照片", style = MaterialTheme.typography.titleSmall)
            Text(
              "用下方按钮拍摄或从相册导入",
              style = MaterialTheme.typography.bodySmall,
              color = colors.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
          }
        } else {
          LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
            itemsIndexed(current.orderedPhotos, key = { _, photo -> photo.id }) { index, photo ->
              Box(
                modifier = Modifier.size(width = 142.dp, height = 106.dp)
                  .clip(MaterialTheme.shapes.medium).background(evidenceColors.neutralSoft)
                  .clickable(role = Role.Button) { onOpenPhoto(photo.id) },
              ) {
                AsyncImage(
                  model = File(photo.path),
                  contentDescription = "第 ${index + 1} 张取证照片",
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.fillMaxSize(),
                )
                FilledTag(
                  text = "${index + 1}",
                  foreground = Color.White,
                  background = Color.Black.copy(alpha = 0.66f),
                  modifier = Modifier.padding(6.dp),
                )
              }
            }
          }
        }
      }

      SectionCard {
        Row(
          horizontalArrangement = Arrangement.spacedBy(spacing.xs),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null, modifier = Modifier.size(18.dp))
          Text("文字备注", style = MaterialTheme.typography.titleSmall)
          Text("（选填）", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.height(spacing.s))
        OutlinedTextField(
          value = note,
          onValueChange = { updated ->
            val textChanged = note.text != updated.text
            note = updated
            // Keep IME composition and selection even when the text itself is unchanged.
            if (textChanged) {
              draftDirty = true
              viewModel.updateNote(itemId, updated.text)
            }
          },
          modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused) viewModel.flushNote(itemId) },
          minLines = 4,
          maxLines = 10,
          placeholder = { Text("记录无法拍照的核查过程或补充说明") },
          supportingText = { Text("自动保存") },
          shape = MaterialTheme.shapes.medium,
        )
      }
    }
  }
}

@Composable
private fun EvidencePhotoActions(
  hasPhotos: Boolean,
  isImporting: Boolean,
  onOpenGallery: () -> Unit,
  onCapture: () -> Unit,
) {
  val spacing = LocalSpacing.current
  Surface(color = MaterialTheme.colorScheme.surface) {
    Column {
      HorizontalDivider(color = LocalEvidenceColors.current.divider)
      Row(
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = PageMargin, vertical = spacing.s),
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedButton(
          onClick = onOpenGallery,
          enabled = !isImporting,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp),
          shape = MaterialTheme.shapes.medium,
          contentPadding = PaddingValues(spacing.s),
        ) {
          if (isImporting) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(spacing.xs))
          }
          Text(if (isImporting) "导入中" else "从相册导入", textAlign = TextAlign.Center)
        }
        Button(
          onClick = onCapture,
          enabled = !isImporting,
          modifier = Modifier.weight(1.25f).heightIn(min = 48.dp),
          shape = MaterialTheme.shapes.medium,
          contentPadding = PaddingValues(spacing.s),
        ) {
          Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(spacing.xs))
          Text(if (hasPhotos) "继续拍摄" else "拍摄照片", textAlign = TextAlign.Center)
        }
      }
    }
  }
}

@Composable
private fun SaveStatusLabel(saves: ItemSaves, retryNote: () -> Unit, retryConclusion: () -> Unit, retryPhoto: () -> Unit) {
  val states = listOf(saves.note, saves.conclusion, saves.photo)
  when {
    saves.note == SaveStatus.FAILED -> TextButton(onClick = retryNote) { Text("重试备注", color = Danger) }
    saves.conclusion == SaveStatus.FAILED -> TextButton(onClick = retryConclusion) { Text("重试结论", color = Danger) }
    saves.photo == SaveStatus.FAILED -> TextButton(onClick = retryPhoto) { Text("重新选图", color = Danger) }
    SaveStatus.SAVING in states -> Text("保存中", style = MaterialTheme.typography.labelMedium)
    SaveStatus.SAVED in states -> Text("已保存", style = MaterialTheme.typography.labelMedium, color = Success)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EvidenceFilterChips(options: List<EvidenceFilter>, selected: EvidenceFilter, onSelect: (EvidenceFilter) -> Unit) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    options.forEach { option ->
      FilterChip(selected = selected == option, onClick = { onSelect(option) }, label = { Text(option.label) })
    }
  }
}

@Composable
private fun ProjectDetailsDialog(
  initialName: String? = null,
  initialSLevel: Int = 2,
  initialALevel: Int = 2,
  onDismiss: () -> Unit,
  onConfirm: (String, Int, Int) -> Unit,
) {
  var name by rememberSaveable { mutableStateOf(initialName.orEmpty()) }
  var sLevel by rememberSaveable { mutableIntStateOf(initialSLevel) }
  var aLevel by rememberSaveable { mutableIntStateOf(initialALevel) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initialName == null) "新建项目" else "编辑项目信息") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("项目名称") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        ProjectLevelSelector("S", sLevel) { sLevel = it }
        ProjectLevelSelector("A", aLevel) { aLevel = it }
        if (initialName != null) {
          Text("等级用于之后添加的设备。已有设备可从项目菜单补齐取证项。", style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      TextButton(onClick = { onConfirm(name.trim(), sLevel, aLevel) }, enabled = name.isNotBlank()) {
        Text(if (initialName == null) "创建" else "保存")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
  )
}

@Composable
private fun ProjectSupplementsDialog(
  preview: ProjectSupplementPlan,
  onDismiss: () -> Unit,
  onConfirm: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("补齐等级取证项") },
    text = {
      if (preview.devices.isEmpty()) {
        Text("当前没有可补齐的取证项。")
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("将为 ${preview.devices.size} 台设备添加 ${preview.itemCount} 个缺失的取证项。")
          LazyColumn(modifier = Modifier.heightIn(max = 240.dp)) {
            items(preview.devices, key = { it.device.id }) { (device, additions) ->
              Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(device.name, modifier = Modifier.weight(1f))
                Text("+${additions.size} 项")
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = if (preview.devices.isEmpty()) onDismiss else onConfirm) {
        Text(if (preview.devices.isEmpty()) "关闭" else "确认补齐")
      }
    },
    dismissButton = { if (preview.devices.isNotEmpty()) TextButton(onClick = onDismiss) { Text("取消") } },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectLevelSelector(prefix: String, selectedLevel: Int, onSelect: (Int) -> Unit) {
  SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
    (2..3).forEach { level ->
      SegmentedButton(
        selected = selectedLevel == level,
        onClick = { onSelect(level) },
        shape = SegmentedButtonDefaults.itemShape(index = level - 2, count = 2),
        label = { Text("$prefix$level") },
      )
    }
  }
}

@Composable
private fun NameDialog(
  title: String,
  label: String,
  confirmText: String,
  initialName: String = "",
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  var name by rememberSaveable(title, initialName) { mutableStateOf(initialName) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text(confirmText) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateDeviceDialog(
  loaded: Boolean,
  lastId: Long,
  onCreateTemplate: () -> Unit,
  onImportTemplate: () -> Unit,
  templates: List<DeviceTypeWithItems>,
  onDismiss: () -> Unit,
  onConfirm: (String, Long) -> Unit,
) {
  var name by rememberSaveable { mutableStateOf("") }
  var selectedId by rememberSaveable(templates) { mutableStateOf(templates.firstOrNull { it.template.id == lastId }?.template?.id ?: templates.firstOrNull()?.template?.id) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("添加设备") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("设备名称") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("设备类型", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!loaded) {
          Text("正在加载设备类型…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (templates.isEmpty()) {
          Text("暂无普通设备模板，请先创建或导入。")
          TextButton(onClick = onCreateTemplate) { Text("新建模板") }
          TextButton(onClick = onImportTemplate) { Text("前往设置导入模板 JSON") }
        } else {
          Column(
            modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
          ) {
            templates.forEach { template ->
              Row(
                modifier = Modifier.fillMaxWidth().clickable { selectedId = template.template.id }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                RadioButton(
                  selected = selectedId == template.template.id,
                  onClick = { selectedId = template.template.id },
                )
                Spacer(Modifier.width(6.dp))
                Text(template.template.name)
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = { selectedId?.let { onConfirm(name.trim(), it) } },
        enabled = name.isNotBlank() && templates.any { it.template.id == selectedId },
      ) { Text("添加") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
  )
}

private fun formatDate(timestamp: Long): String =
  DateTimeFormatter.ofPattern("yyyy年M月d日")
    .withZone(ZoneId.systemDefault())
    .format(Instant.ofEpochMilli(timestamp))

private enum class DefaultExportTarget { PROJECT_PACKAGE, WORD }
