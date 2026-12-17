package com.example.dengbaoevidence.ui.main

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dengbaoevidence.data.AppSettings
import com.example.dengbaoevidence.data.BackupSpaceMonitor.Companion.formatBytes
import com.example.dengbaoevidence.data.TemplateConflictStrategy
import com.example.dengbaoevidence.data.WordTemplateStore
import com.example.dengbaoevidence.data.persistExportDirectory
import com.example.dengbaoevidence.theme.AppAppearance
import com.example.dengbaoevidence.theme.ClassicEvidenceColors
import com.example.dengbaoevidence.theme.LocalEvidenceColors
import com.example.dengbaoevidence.theme.LocalSpacing
import com.example.dengbaoevidence.theme.PaperBlueEvidenceColors
import java.io.File

private val SettingsPageBackground: Color
  @Composable get() = MaterialTheme.colorScheme.background

private const val ASTER_PROJECT_ADDRESS = "github.com/Cadalene/Aster"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
  viewModel: EvidenceViewModel,
  appearance: AppAppearance,
  onAppearanceChange: (AppAppearance) -> Unit,
  onBack: () -> Unit,
  onOpenEvidence: () -> Unit,
  onOpenTemplates: () -> Unit,
  onOpenFeatureGuide: () -> Unit,
) {
  val context = LocalContext.current
  val uriHandler = LocalUriHandler.current
  fun openProjectLink(path: String = "") {
    try {
      uriHandler.openUri("https://$ASTER_PROJECT_ADDRESS$path")
    } catch (_: IllegalArgumentException) {
      android.widget.Toast.makeText(context, "无法打开网页，请检查是否已安装浏览器", android.widget.Toast.LENGTH_SHORT).show()
    }
  }
  var autoUpdate by remember { mutableStateOf(AppSettings.autoCheck(context)) }
  val checkingUpdate by viewModel.checkingUpdate.collectAsStateWithLifecycle()
  val appVersion = remember(context) {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "未知"
  }
  var exportRootUri by remember { mutableStateOf(AppSettings.exportRootTreeUri(context)) }
  val exportState by viewModel.exportProgress.collectAsStateWithLifecycle()
  val backupPreflight by viewModel.backupPreflight.collectAsStateWithLifecycle()
  val wordTemplateBusy by viewModel.wordTemplateBusy.collectAsStateWithLifecycle()
  val wordTemplateRevision by viewModel.wordTemplateRevision.collectAsStateWithLifecycle()
  val wordTemplateName = remember(wordTemplateRevision) { WordTemplateStore.name(context) }
  var showRemoveWordTemplate by rememberSaveable { mutableStateOf(false) }
  var showStorageInfo by rememberSaveable { mutableStateOf(false) }
  val exportingTemplates = exportState?.kind == ExportKind.TEMPLATES
  val backingUp = exportState?.kind == ExportKind.BACKUP
  val exportBusy = exportState != null || backupPreflight != null || wordTemplateBusy
  val backupProgress = exportState?.percent ?: 0
  val backupMessage = exportState?.message.orEmpty()
  var importingTemplates by remember { mutableStateOf(false) }
  var pendingExport by rememberSaveable { mutableStateOf<SettingsExportTarget?>(null) }
  var pickerExport by rememberSaveable { mutableStateOf<SettingsExportTarget?>(null) }
  var pickerSetsDefault by rememberSaveable { mutableStateOf(true) }
  var pendingTemplateImport by remember { mutableStateOf<PendingTemplateImport?>(null) }
  var conflictStrategy by remember { mutableStateOf(TemplateConflictStrategy.SKIP) }
  val originalPhotoDirectory = remember(context) { File(context.filesDir, "originals").absolutePath }
  fun startExport(target: SettingsExportTarget, directory: Uri, useSubdirectory: Boolean) {
    when (target) {
      SettingsExportTarget.TEMPLATES -> viewModel.exportDeviceTypeTemplates(context, directory, useSubdirectory)
      SettingsExportTarget.BACKUP -> viewModel.prepareBackup(context, directory, useSubdirectory)
    }
  }
  val directoryPicker = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocumentTree(),
  ) { uri ->
    val target = pickerExport
    pickerExport = null
    if (uri != null) {
      val ready = runCatching {
        if (pickerSetsDefault) {
          persistExportDirectory(context, uri)
          exportRootUri = uri
        }
      }.isSuccess
      if (ready) {
        target?.let { startExport(it, uri, pickerSetsDefault) }
      } else {
        viewModel.reportExportLocationError()
      }
    }
  }
  val templateImporter = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    uri ?: return@rememberLauncherForActivityResult
    importingTemplates = true
    viewModel.previewTemplateImport(context, uri) { preview ->
      importingTemplates = false
      if (preview != null) {
        conflictStrategy = TemplateConflictStrategy.SKIP
        pendingTemplateImport = preview
      }
    }
  }

  val wordTemplatePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    uri?.let { viewModel.importWordTemplate(context, it) }
  }

  Scaffold(
    containerColor = SettingsPageBackground,
    topBar = {
      PageTopBar(title = "设置", onBack = onBack)
    },
    bottomBar = {
      RootBottomBar(
        selected = null,
        onOpenEvidence = onOpenEvidence,
        onOpenTemplates = onOpenTemplates,
      )
    },
  ) { padding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(PageMargin, LocalSpacing.current.xs, PageMargin, LocalSpacing.current.xl),
      verticalArrangement = Arrangement.spacedBy(LocalSpacing.current.m),
    ) {
      item(key = "appearance_title") { SettingsGroupTitle("外观") }
      item(key = "appearance") {
        SectionCard(contentPadding = 0.dp, modifier = Modifier.selectableGroup()) {
          AppearanceChoiceRow(
            appearance = AppAppearance.PAPER_BLUE,
            selected = appearance == AppAppearance.PAPER_BLUE,
            onClick = { onAppearanceChange(AppAppearance.PAPER_BLUE) },
          )
          SettingsDivider()
          AppearanceChoiceRow(
            appearance = AppAppearance.CLASSIC,
            selected = appearance == AppAppearance.CLASSIC,
            onClick = { onAppearanceChange(AppAppearance.CLASSIC) },
          )
        }
      }
      item(key = "export_title") { SettingsGroupTitle("备份与导出") }
      item(key = "export") {
        SectionCard(contentPadding = 0.dp) {
          SettingsActionRow(
            icon = Icons.Default.Backup,
            title = "备份当前数据",
            supporting = "导出全部项目、照片和模板",
            enabled = !exportBusy && !importingTemplates,
            busy = backingUp,
            onClick = { pendingExport = SettingsExportTarget.BACKUP },
          )
          if (backingUp) {
            Column(
              modifier = Modifier.padding(horizontal = LocalSpacing.current.l).padding(bottom = LocalSpacing.current.l),
              verticalArrangement = Arrangement.spacedBy(LocalSpacing.current.s),
            ) {
              SlimProgress(backupProgress / 100f, MaterialTheme.colorScheme.primary)
              Row(horizontalArrangement = Arrangement.spacedBy(LocalSpacing.current.s)) {
                Text(backupMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                CountText("$backupProgress%")
              }
            }
          }
          SettingsDivider()
          SettingsActionRow(
            icon = Icons.Default.Folder,
            title = "默认导出位置",
            supporting = exportRootUri?.let(::displayDirectory) ?: "未设置，导出时选择保存位置",
            enabled = !exportBusy,
            onClick = {
              pickerExport = null
              pickerSetsDefault = true
              directoryPicker.launch(exportRootUri)
            },
          )
        }
      }
      item(key = "templates_title") { SettingsGroupTitle("模板管理") }
      item(key = "templates") {
        SectionCard(contentPadding = 0.dp) {
          Row(
            Modifier.fillMaxWidth().padding(LocalSpacing.current.l),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(Modifier.weight(1f)) {
              Text("启动时自动检查更新")
              Text("每 24 小时仅查询一次 GitHub 发布信息，不上传取证资料。", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = autoUpdate, onCheckedChange = {
              autoUpdate = it
              AppSettings.setAutoCheck(context, it)
            })
          }
          SettingsDivider()
          SettingsActionRow(
            icon = Icons.Default.FileDownload,
            title = "手动检查更新",
            supporting = if (checkingUpdate) "正在检查…" else "仅打开 GitHub 发布页，不在应用内安装",
            enabled = !checkingUpdate,
            busy = checkingUpdate,
            onClick = { viewModel.checkUpdate(context, manual = true) },
          )
          SettingsDivider()
          SettingsActionRow(
            icon = Icons.Default.Description,
            title = "Word 导出模板",
            supporting = if (wordTemplateBusy) "正在校验并保存模板…" else wordTemplateName ?: "未设置，使用默认文档格式",
            enabled = !exportBusy,
            busy = wordTemplateBusy,
            onClick = { wordTemplatePicker.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) },
          )
          if (wordTemplateName != null) {
            Row(modifier = Modifier.fillMaxWidth().padding(end = LocalSpacing.current.s), horizontalArrangement = Arrangement.End) {
              TextButton(enabled = !exportBusy, onClick = { showRemoveWordTemplate = true }) { Text("移除模板") }
            }
          }
          SettingsDivider()
          SettingsActionRow(
            icon = Icons.Default.FileUpload,
            title = "导入设备类型模板",
            supporting = if (importingTemplates) "正在校验模板文件…" else "从 JSON 文件导入，不影响已有设备",
            enabled = !exportBusy && !importingTemplates,
            busy = importingTemplates,
            onClick = { templateImporter.launch(arrayOf("application/json", "text/plain")) },
          )
          SettingsDivider()
          SettingsActionRow(
            icon = Icons.Default.FileDownload,
            title = "导出设备类型模板",
            supporting = if (exportingTemplates) "${exportState?.percent}% · ${exportState?.message}" else "将全部设备类型和取证项保存为 JSON",
            enabled = !exportBusy && !importingTemplates,
            busy = exportingTemplates,
            onClick = { pendingExport = SettingsExportTarget.TEMPLATES },
          )
        }
      }
      item(key = "storage_title") { SettingsGroupTitle("存储信息") }
      item(key = "storage") {
        SectionCard(contentPadding = 0.dp) {
          SettingsActionRow(
            icon = Icons.Default.Info,
            title = "照片与存储说明",
            supporting = "查看原图保存位置与导出说明",
            onClick = { showStorageInfo = true },
          )
        }
      }
      item(key = "about_title") { SettingsGroupTitle("关于 Aster") }
      item(key = "about") {
        SectionCard(contentPadding = 0.dp) {
          Text(
            "当前版本 $appVersion",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(LocalSpacing.current.l),
          )
          SettingsDivider()
          Row(
            Modifier.fillMaxWidth().padding(LocalSpacing.current.l),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(Modifier.weight(1f)) {
              Text("启动时自动检查更新")
              Text("每 24 小时仅查询一次 GitHub 发布信息，不上传取证资料。", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = autoUpdate, onCheckedChange = {
              autoUpdate = it
              AppSettings.setAutoCheck(context, it)
            })
          }
          SettingsDivider()
          SettingsActionRow(
            icon = Icons.Default.FileDownload,
            title = "手动检查更新",
            supporting = if (checkingUpdate) "正在检查…" else "仅打开 GitHub 发布页，不在应用内安装",
            enabled = !checkingUpdate,
            busy = checkingUpdate,
            onClick = { viewModel.checkUpdate(context, manual = true) },
          )
          SettingsDivider()
          SettingsActionRow(
            icon = Icons.Default.Description,
            title = "功能说明",
            supporting = "查看现场取证、模板、协作导入和导出用法",
            onClick = onOpenFeatureGuide,
          )
          SettingsDivider()
          SettingsActionRow(
            icon = Icons.Default.Info,
            title = "项目地址",
            supporting = ASTER_PROJECT_ADDRESS,
            onClick = { openProjectLink() },
          )
          SettingsDivider()
          SettingsActionRow(
            icon = Icons.Default.FileDownload,
            title = "下载安装包",
            supporting = "打开 GitHub 发布页",
            onClick = { openProjectLink("/releases") },
          )
        }
      }
    }
  }

  if (showStorageInfo) {
    AlertDialog(
      onDismissRequest = { showStorageInfo = false },
      title = { Text("照片与存储说明") },
      text = {
        Column(
          modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(LocalSpacing.current.m),
        ) {
          Text("原始取证照片保存在本机 App 私有目录，可通过项目浏览包导出全部原图。")
          Text("默认导出位置只影响后续导出文件的保存位置，不会移动手机中的原图。")
          Text("导出时会自动创建子目录：Word关键截图、PC浏览包、设备类型模板、数据备份。")
          Text("App 原始图片数据目录", style = MaterialTheme.typography.labelMedium)
          SelectionContainer {
            Text(originalPhotoDirectory, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Text("普通文件管理器通常无法直接进入此目录。", style = MaterialTheme.typography.bodySmall)
        }
      },
      confirmButton = { TextButton(onClick = { showStorageInfo = false }) { Text("知道了") } },
    )
  }

  backupPreflight?.let { pending ->
    val space = pending.space
    AlertDialog(
      onDismissRequest = viewModel::cancelBackupPreparation,
      title = { Text(if (space == null) "正在检查备份空间" else "备份空间确认") },
      text = {
        Column(
          modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (space == null) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            Text("正在统计项目和照片，检查手机可用空间…")
          } else {
            Text("项目数量：${space.estimate.projectCount}")
            Text("预计备份文件：约 ${formatBytes(space.estimate.archiveBytes)}")
            Text("建议手机空闲空间：至少 ${formatBytes(space.requiredInternalBytes)}")
            Text("当前手机可用空间：${formatBytes(space.availableInternalBytes)}")
            val destinationAvailable = space.availableDestinationBytes
            if (destinationAvailable == null) {
              Text(
                "无法读取保存位置容量；手机空间按本机保存保守估算。请确认保存位置有足够空间。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else if (!space.copyUsesInternalStorage) {
              Text("保存位置可用空间：${formatBytes(destinationAvailable)}")
            }
            if (space.internalShortageBytes > 0) {
              Text("手机空间不足，请至少再释放 ${formatBytes(space.internalShortageBytes)}。", color = LocalEvidenceColors.current.danger)
            }
            if (!space.copyUsesInternalStorage && space.destinationShortageBytes > 0) {
              Text("保存位置空间不足，请至少再释放 ${formatBytes(space.destinationShortageBytes)}。", color = LocalEvidenceColors.current.danger)
            }
            Text(
              "预计文件按原图总量的 1.2 倍估算；HEIC 浏览副本和自定义 Word 模板可能使实际大小更大。建议手机空闲空间按预计文件的 2.1 倍预留，备份期间持续检查空间，请保持 App 运行。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      },
      confirmButton = {
        TextButton(enabled = space?.canStart == true, onClick = { viewModel.confirmBackup(context) }) { Text("开始备份") }
      },
      dismissButton = {
        Row {
          TextButton(onClick = viewModel::cancelBackupPreparation) { Text("取消") }
          if (space != null) {
            TextButton(onClick = { viewModel.prepareBackup(context, pending.directory, pending.useSubdirectory) }) { Text("重新检查") }
          }
        }
      },
    )
  }

  if (showRemoveWordTemplate) {
    AlertDialog(
      onDismissRequest = { showRemoveWordTemplate = false },
      title = { Text("移除 Word 模板？") },
      text = { Text("后续导出将恢复默认格式，已导出的文档不受影响。") },
      confirmButton = {
        TextButton(enabled = !exportBusy, onClick = {
          showRemoveWordTemplate = false
          viewModel.removeWordTemplate(context)
        }) { Text("移除") }
      },
      dismissButton = { TextButton(onClick = { showRemoveWordTemplate = false }) { Text("取消") } },
    )
  }

  pendingTemplateImport?.let { pending ->
    var confirmEmpty by remember(pending) { mutableStateOf(false) }
    fun submit() {
      pendingTemplateImport = null
      importingTemplates = true
      viewModel.importDeviceTypeTemplates(pending, conflictStrategy, confirmEmpty) { importingTemplates = false }
    }
    if (confirmEmpty) {
      AlertDialog(
        onDismissRequest = { confirmEmpty = false },
        title = { Text("确认清空模板取证项？") },
        text = { Text("下列模板覆盖后仅剩“其他”，原有普通取证项将全部删除，无法撤销。\n" +
          pending.preview.emptiedTemplates.joinToString("、"), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = ::submit, enabled = !exportBusy) {
          Text("确认清空并覆盖", color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("返回检查") } },
      )
    } else AlertDialog(
      onDismissRequest = { pendingTemplateImport = null },
      title = { Text("导入设备类型模板") },
      text = {
        Column(
          modifier = Modifier.heightIn(max = 520.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text("文件包含 ${pending.preview.templateCount} 个设备类型。导入只修改模板库，不影响项目中已经创建的设备。")
          if (pending.preview.duplicateNames.isNotEmpty()) {
            Column(
              modifier = Modifier.weight(1f, fill = false).heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              if (pending.preview.identicalNames.isNotEmpty()) {
                Text(
                  "内容完全一致，将自动跳过：${pending.preview.identicalNames.joinToString("、")}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              if (pending.preview.differenceDetails.isNotEmpty()) {
                Text("以下同名模板存在差异（默认跳过）：", fontWeight = FontWeight.SemiBold)
                pending.preview.differenceDetails.forEach { (name, details) ->
                  Text(
                    "$name：${details.take(3).joinToString("；")}${if (details.size > 3) "；…" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
            if (pending.preview.differentNames.isNotEmpty()) {
              Text("有差异的同名模板处理方式", fontWeight = FontWeight.SemiBold)
              listOf(
                TemplateConflictStrategy.SKIP to "跳过同名模板（推荐）",
                TemplateConflictStrategy.OVERWRITE to "覆盖同名模板",
                TemplateConflictStrategy.RENAME to "保留两份并自动改名",
              ).forEach { (strategy, label) ->
                Row(
                  modifier = Modifier.fillMaxWidth().clickable { conflictStrategy = strategy },
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  RadioButton(selected = conflictStrategy == strategy, onClick = { conflictStrategy = strategy })
                  Text(label)
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(enabled = !exportBusy, onClick = {
          if (conflictStrategy == TemplateConflictStrategy.OVERWRITE && pending.preview.emptiedTemplates.isNotEmpty()) {
            confirmEmpty = true
          } else submit()
        }) { Text("确认导入") }
      },
      dismissButton = { TextButton(onClick = { pendingTemplateImport = null }) { Text("取消") } },
    )
  }

  pendingExport?.let { target ->
    val label = if (target == SettingsExportTarget.TEMPLATES) "设备类型模板" else "当前数据备份"
    AlertDialog(
      onDismissRequest = { pendingExport = null },
      title = { Text("选择保存位置") },
      text = { Text(if (exportRootUri == null) "尚未设置默认导出位置，请先选择一个位置。" else "是否将${label}保存到默认导出位置？") },
      confirmButton = {
        TextButton(onClick = {
          pendingExport = null
          val root = exportRootUri
          if (root == null) {
            pickerExport = target
            pickerSetsDefault = true
            directoryPicker.launch(null)
          } else {
            startExport(target, root, true)
          }
        }) { Text("保存到默认位置") }
      },
      dismissButton = {
        Row {
          TextButton(onClick = { pendingExport = null }) { Text("取消") }
          TextButton(onClick = {
            pendingExport = null
            pickerExport = target
            pickerSetsDefault = false
            directoryPicker.launch(null)
          }) { Text("选择其他位置") }
        }
      },
    )
  }
}

@Composable
private fun SettingsGroupTitle(title: String) {
  Text(
    title,
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = LocalSpacing.current.xs, top = LocalSpacing.current.s),
  )
}

@Composable
private fun SettingsDivider() {
  HorizontalDivider(
    modifier = Modifier.padding(start = 72.dp, end = LocalSpacing.current.l),
    color = LocalEvidenceColors.current.divider,
  )
}

@Composable
private fun SettingsActionRow(
  icon: ImageVector,
  title: String,
  supporting: String,
  enabled: Boolean = true,
  busy: Boolean = false,
  onClick: () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val spacing = LocalSpacing.current
  Row(
    modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
      .padding(spacing.l).alpha(if (enabled || busy) 1f else 0.45f),
    horizontalArrangement = Arrangement.spacedBy(spacing.m),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Surface(
      modifier = Modifier.size(44.dp),
      shape = MaterialTheme.shapes.medium,
      color = colors.primaryContainer,
      contentColor = colors.onPrimaryContainer,
    ) {
      Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null) }
    }
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(supporting, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (busy) {
      CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
    } else {
      Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant)
    }
  }
}

@Composable
private fun AppearanceChoiceRow(
  appearance: AppAppearance,
  selected: Boolean,
  onClick: () -> Unit,
) {
  val spacing = LocalSpacing.current
  val swatch = if (appearance == AppAppearance.PAPER_BLUE) PaperBlueEvidenceColors.keyScreenshot else ClassicEvidenceColors.keyScreenshot
  Row(
    modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
      .padding(horizontal = spacing.l, vertical = spacing.s),
    horizontalArrangement = Arrangement.spacedBy(spacing.m),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
      Box(Modifier.size(20.dp).background(swatch, CircleShape))
    }
    Text(appearance.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
    RadioButton(selected = selected, onClick = null)
  }
}

private fun displayDirectory(uri: Uri): String =
  runCatching { DocumentsContract.getTreeDocumentId(uri).replace(':', '/') }.getOrNull()
    ?: uri.toString()

private enum class SettingsExportTarget { TEMPLATES, BACKUP }
