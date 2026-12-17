package com.example.dengbaoevidence.ui.main

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dengbaoevidence.BuildConfig
import com.example.dengbaoevidence.data.BatchEvidencePlan
import com.example.dengbaoevidence.data.BatchGroup
import com.example.dengbaoevidence.data.EvidenceEdit
import com.example.dengbaoevidence.data.EditKind
import com.example.dengbaoevidence.data.AppSettings
import com.example.dengbaoevidence.data.AvailableUpdate
import com.example.dengbaoevidence.data.UpdateCheck
import com.example.dengbaoevidence.data.DataRepository
import com.example.dengbaoevidence.data.DeviceTypeWithItems
import com.example.dengbaoevidence.data.DeviceWithItems
import com.example.dengbaoevidence.data.EvidenceConclusion
import com.example.dengbaoevidence.data.EvidenceItemWithPhotos
import com.example.dengbaoevidence.data.PhotoRegistration
import com.example.dengbaoevidence.data.ProjectPackageImporter
import com.example.dengbaoevidence.data.ProjectImportArchive
import com.example.dengbaoevidence.data.ProjectImportPlan
import com.example.dengbaoevidence.data.ProjectImportMode
import com.example.dengbaoevidence.data.SourceItemKey
import com.example.dengbaoevidence.data.ProjectPackageExporter
import com.example.dengbaoevidence.data.ProjectEntity
import com.example.dengbaoevidence.data.ProjectSummary
import com.example.dengbaoevidence.data.ProjectSupplementPlan
import com.example.dengbaoevidence.data.TemplateItemEntity
import com.example.dengbaoevidence.data.TemplateConflictStrategy
import com.example.dengbaoevidence.data.TemplateImportPreview
import com.example.dengbaoevidence.data.TemplateTransferPackage
import com.example.dengbaoevidence.data.PhotoEntity
import kotlinx.coroutines.flow.onEach
import com.example.dengbaoevidence.data.TemplateTransfer
import com.example.dengbaoevidence.data.WordExporter
import com.example.dengbaoevidence.data.WordTemplateStore
import com.example.dengbaoevidence.data.BackupArchiveWriter
import com.example.dengbaoevidence.data.BackupSpaceEstimator
import com.example.dengbaoevidence.data.BackupSpacePreview
import com.example.dengbaoevidence.data.BackupStorage
import com.example.dengbaoevidence.data.BackupStorageGuard
import com.example.dengbaoevidence.data.ExportFileIo
import com.example.dengbaoevidence.data.createChildTree
import com.example.dengbaoevidence.data.createFileTree
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class SaveStatus {
  IDLE,
  SAVING,
  SAVED,
  FAILED,
}

data class ItemSaves(
  val note: SaveStatus = SaveStatus.IDLE,
  val conclusion: SaveStatus = SaveStatus.IDLE,
  val photo: SaveStatus = SaveStatus.IDLE,
) {
  val blocksBatch get() = note == SaveStatus.SAVING || note == SaveStatus.FAILED ||
    conclusion == SaveStatus.SAVING || conclusion == SaveStatus.FAILED ||
    photo == SaveStatus.SAVING || photo == SaveStatus.FAILED
}

data class PendingTemplateImport(val data: TemplateTransferPackage, val preview: TemplateImportPreview)
data class GallerySave(val itemId: Long, val count: Int)
data class VerifiedExport(val uri: Uri, val directory: Uri, val name: String, val bytes: Long, val mimeType: String, val message: String)

enum class ExportKind { TEMPLATES, BACKUP, WORD, PROJECT_PACKAGE }

data class ExportProgress(val kind: ExportKind, val projectId: Long?, val percent: Int, val message: String)

data class PendingProjectImport(val projectId: Long, val archive: ProjectImportArchive, val plan: ProjectImportPlan? = null, val mode: ProjectImportMode = ProjectImportMode.COMPLETE)

data class BackupPreflight(val directory: Uri, val useSubdirectory: Boolean, val space: BackupSpacePreview? = null)

class EvidenceViewModel(private val repository: DataRepository) : ViewModel() {
  val projects: StateFlow<List<ProjectSummary>> =
    repository.observeProjects().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  private val _templatesLoaded = MutableStateFlow(false)
  val templatesLoaded = _templatesLoaded.asStateFlow()
  val deviceTypes: StateFlow<List<DeviceTypeWithItems>> =
    repository.observeDeviceTypes().onEach { _templatesLoaded.value = true }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  private val _saveStatuses = MutableStateFlow<Map<Long, ItemSaves>>(emptyMap())
  val saveStatuses: StateFlow<Map<Long, ItemSaves>> = _saveStatuses.asStateFlow()

  private val _errorMessage = MutableStateFlow<String?>(null)
  val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

  private val _exportProgress = MutableStateFlow<ExportProgress?>(null)
  val exportProgress: StateFlow<ExportProgress?> = _exportProgress.asStateFlow()

  private val _backupPreflight = MutableStateFlow<BackupPreflight?>(null)
  val backupPreflight: StateFlow<BackupPreflight?> = _backupPreflight.asStateFlow()
  private val _verifiedExport = MutableStateFlow<VerifiedExport?>(null)
  val verifiedExport = _verifiedExport.asStateFlow()
  fun dismissExport() { _verifiedExport.value = null }

  private val _gallerySave = MutableStateFlow<GallerySave?>(null)
  val gallerySave = _gallerySave.asStateFlow()
  private val failedConclusions = mutableMapOf<Long, EvidenceConclusion>()
  private val conclusionJobs = mutableMapOf<Long, Job>()

  private var deletionInProgress = false

  private fun launchDeletion(onFinished: (Boolean) -> Unit, action: suspend () -> Unit) {
    if (rejectDeletionDuringExport(onFinished)) return
    deletionInProgress = true
    viewModelScope.launch {
      try { action() } finally { deletionInProgress = false }
    }
  }

  private fun pendingFileChanges(): Boolean {
    if (_editing.value) {
      _errorMessage.value = "正在更新取证记录，请稍后再试"
      return true
    }
    if (deletionInProgress) {
      _errorMessage.value = "正在删除资料，请等待完成后再操作"
      return true
    }
    val task = _gallerySave.value ?: return false
    _errorMessage.value = "相册照片正在保存（${task.count} 张），请完成后再操作"
    return true
  }
  private var backupPreflightJob: Job? = null
  private val _wordTemplateBusy = MutableStateFlow(false)
  val wordTemplateBusy = _wordTemplateBusy.asStateFlow()
  private val _wordTemplateRevision = MutableStateFlow(0)
  val wordTemplateRevision = _wordTemplateRevision.asStateFlow()

  private val _projectImport = MutableStateFlow<PendingProjectImport?>(null)
  val projectImport = _projectImport.asStateFlow()
  private val _projectImportBusy = MutableStateFlow(false)
  val projectImportBusy = _projectImportBusy.asStateFlow()

  private val _availableUpdate = MutableStateFlow<AvailableUpdate?>(null)
  val availableUpdate = _availableUpdate.asStateFlow()
  private val _checkingUpdate = MutableStateFlow(false)
  val checkingUpdate = _checkingUpdate.asStateFlow()
  fun dismissUpdate() { _availableUpdate.value = null }

  fun checkUpdate(context: Context, manual: Boolean) {
    if (_checkingUpdate.value) return
    _checkingUpdate.value = true
    val app = context.applicationContext
    viewModelScope.launch {
      try {
        val release = withContext(Dispatchers.IO) {
          val now = System.currentTimeMillis()
          if (!manual && (!AppSettings.autoCheck(app) || !UpdateCheck.due(now, AppSettings.lastUpdateCheck(app)))) {
            return@withContext null
          }
          // Throttle failed startup attempts as well. Manual checks always bypass the cooldown.
          AppSettings.markUpdateCheck(app, now)
          UpdateCheck.latest(BuildConfig.VERSION_NAME)?.takeIf {
            manual || (AppSettings.autoCheck(app) && AppSettings.ignoredVersion(app) != it.version)
          }
        }
        if (release != null) _availableUpdate.value = release
        else if (manual) _errorMessage.value = "已是最新版本"
      } catch (error: CancellationException) {
        throw error
      } catch (_: Exception) {
        if (manual) _errorMessage.value = "网络不可用，请稍后再试"
      } finally {
        _checkingUpdate.value = false
      }
    }
  }

  fun prepareProjectImport(projectId: Long, context: Context, uri: Uri) {
    if (pendingFileChanges()) return
    if (_projectImportBusy.value || _projectImport.value != null || _exportProgress.value != null || _backupPreflight.value != null || _wordTemplateBusy.value) return
    _projectImportBusy.value = true
    viewModelScope.launch {
      val file = File(context.cacheDir, "project_import_${UUID.randomUUID()}.zip")
      try {
        savePendingNotes()
        val archive = withContext(Dispatchers.IO) {
          repository.cleanupOrphanedProjectImports(File(context.filesDir, "originals"))
          requireNotNull(context.contentResolver.openInputStream(uri)) { "无法读取所选文件" }.use { input ->
            file.outputStream().buffered().use { output ->
              val buffer = ByteArray(64 * 1024)
              var total = 0L
              while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= 8L * 1024 * 1024 * 1024) { "项目浏览包过大" }
                output.write(buffer, 0, count)
              }
            }
          }
          ProjectPackageImporter.read(file)
        }
        _projectImport.value = PendingProjectImport(projectId, archive)
      } catch (error: Exception) {
        withContext(NonCancellable + Dispatchers.IO) { file.delete() }
        if (error is CancellationException) throw error
        showError("项目浏览包读取失败", error)
      } finally { _projectImportBusy.value = false }
    }
  }

  fun previewProjectImport(selectedDeviceIds: Set<Long>, mode: ProjectImportMode) {
    val pending = _projectImport.value ?: return
    if (_projectImportBusy.value) return
    _projectImportBusy.value = true
    viewModelScope.launch {
      try {
        savePendingNotes()
        val plan = withContext(Dispatchers.IO) { repository.previewProjectImport(pending.projectId, pending.archive, selectedDeviceIds) }
        _projectImport.value = pending.copy(plan = plan, mode = mode)
      } catch (error: Exception) {
        if (error is CancellationException) throw error
        showError("导入预览失败", error)
      } finally { _projectImportBusy.value = false }
    }
  }

  fun editProjectImportSelection() {
    if (!_projectImportBusy.value) _projectImport.value = _projectImport.value?.copy(plan = null)
  }

  fun cancelProjectImport() {
    if (_projectImportBusy.value) return
    val file = _projectImport.value?.archive?.file
    _projectImport.value = null
    viewModelScope.launch(Dispatchers.IO) { file?.delete() }
  }

  fun confirmProjectImport(context: Context, incomingConclusions: Set<SourceItemKey>) {
    val pending = _projectImport.value ?: return
    val plan = pending.plan ?: return
    val mode = pending.mode
    if (_projectImportBusy.value) return
    _projectImportBusy.value = true
    viewModelScope.launch {
      try {
        savePendingNotes()
        val result = repository.importProjectPackage(pending.archive, plan, mode,
          if (mode == ProjectImportMode.COMPLETE) incomingConclusions else emptySet(), File(context.filesDir, "originals"))
        _projectImport.value = null
        withContext(Dispatchers.IO) { pending.archive.file.delete() }
        _errorMessage.value = "导入完成：新增 ${result.devicesAdded} 台设备，合并 ${result.devicesMerged} 台设备，新增 ${result.itemsAdded} 个取证项、${result.photosAdded} 张照片，恢复 ${result.photosRestored} 张原图，跳过 ${result.duplicatePhotosSkipped} 张重复照片"
      } catch (error: Exception) {
        if (error is CancellationException) throw error
        _projectImport.value = pending.copy(plan = null)
        showError("导入失败，原有数据未修改", error)
      } finally { _projectImportBusy.value = false }
    }
  }

  private suspend fun savePendingNotes(ids: Set<Long>? = null) {
    pendingNotes.filterKeys { ids == null || it in ids }.forEach { (itemId, note) ->
      noteJobs.remove(itemId)?.cancelAndJoin()
      try {
        repository.updateNote(itemId, note)
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        setNoteStatus(itemId, SaveStatus.FAILED)
        throw error
      }
      if (pendingNotes[itemId] == note) {
        pendingNotes.remove(itemId)
        setNoteStatus(itemId, SaveStatus.SAVED)
      }
    }
  }

  fun importWordTemplate(context: Context, uri: Uri) {
    changeWordTemplate { WordTemplateStore.import(context, uri) }
  }

  fun removeWordTemplate(context: Context) {
    changeWordTemplate { WordTemplateStore.remove(context) }
  }

  private fun changeWordTemplate(action: () -> Unit) {
    if (_wordTemplateBusy.value || _exportProgress.value != null || _backupPreflight.value != null || _projectImportBusy.value || _projectImport.value != null) {
      _errorMessage.value = "请等待当前导出或模板操作完成"
      return
    }
    _wordTemplateBusy.value = true
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) { action() }
        _wordTemplateRevision.value += 1
      } catch (error: Exception) {
        if (error is CancellationException) throw error
        showError("Word 模板设置失败", error)
      }
      finally { _wordTemplateBusy.value = false }
    }
  }

  private val pendingNotes = mutableMapOf<Long, String>()
  private val noteJobs = mutableMapOf<Long, Job>()

  init {
    viewModelScope.launch {
      runCatching { repository.ensureDefaultTemplates() }
        .onFailure { showError("初始化设备模板失败", it) }
    }
  }

  fun observeProject(projectId: Long): Flow<ProjectEntity?> = repository.observeProject(projectId)

  fun observeDevices(projectId: Long): Flow<List<DeviceWithItems>> = repository.observeDevices(projectId)

  fun observeDevice(deviceId: Long): Flow<DeviceWithItems?> = repository.observeDevice(deviceId)

  fun observePhotoDevice(photoId: Long) = repository.observePhotoDevice(photoId)

  fun observeEvidenceItem(itemId: Long): Flow<EvidenceItemWithPhotos?> = repository.observeEvidenceItem(itemId)

  fun createProject(name: String, sLevel: Int, aLevel: Int, onCreated: (Long) -> Unit) {
    if (name.isBlank()) return
    viewModelScope.launch {
      runCatching { repository.createProject(name, sLevel, aLevel) }
        .onSuccess(onCreated)
        .onFailure { showError("创建项目失败", it) }
    }
  }

  fun updateProjectDetails(projectId: Long, name: String, sLevel: Int, aLevel: Int) {
    if (name.isBlank()) return
    viewModelScope.launch {
      runCatching { repository.updateProjectDetails(projectId, name, sLevel, aLevel) }
        .onFailure { showError("保存项目信息失败", it) }
    }
  }

  fun previewProjectSupplements(projectId: Long, onPreview: (ProjectSupplementPlan?) -> Unit) {
    viewModelScope.launch {
      runCatching { repository.previewProjectSupplements(projectId) }
        .onSuccess(onPreview)
        .onFailure { showError("预览补齐失败", it); onPreview(null) }
    }
  }

  fun applyProjectSupplements(preview: ProjectSupplementPlan, onFinished: () -> Unit) {
    viewModelScope.launch {
      runCatching { repository.applyProjectSupplements(preview) }
        .onSuccess { _errorMessage.value = "已新增 ${it} 个取证项" }
        .onFailure { showError("补齐取证项失败", it) }
      onFinished()
    }
  }

  fun deleteProject(projectId: Long, onFinished: (Boolean) -> Unit) {
    launchDeletion(onFinished) {
      runCatching { repository.deleteProject(projectId) }
        .onSuccess { result ->
          _errorMessage.value = deletionMessage("项目", result.photoCount, result.failedFileCount)
          onFinished(true)
        }
        .onFailure {
          showError("删除项目失败", it)
          onFinished(false)
        }
    }
  }

  fun createDeviceType(name: String, copyFromTemplateId: Long? = null, onCreated: (Long) -> Unit) {
    if (name.isBlank()) return
    viewModelScope.launch {
      runCatching { repository.createDeviceType(name, copyFromTemplateId) }
        .onSuccess(onCreated)
        .onFailure { showError("新增设备类型失败", it) }
    }
  }

  fun renameDeviceType(templateId: Long, name: String) {
    if (name.isBlank()) return
    viewModelScope.launch {
      runCatching { repository.renameDeviceType(templateId, name) }
        .onFailure { showError("修改设备类型失败", it) }
    }
  }

  fun reorderDeviceTypes(orderedTemplateIds: List<Long>) {
    viewModelScope.launch {
      runCatching { repository.reorderDeviceTypes(orderedTemplateIds) }
        .onFailure { showError("调整设备类型顺序失败", it) }
    }
  }

  fun deleteDeviceType(templateId: Long, onDeleted: () -> Unit) {
    viewModelScope.launch {
      runCatching { repository.deleteDeviceType(templateId) }
        .onSuccess { onDeleted() }
        .onFailure { showError("删除设备类型失败", it) }
    }
  }

  fun addTemplateItem(templateId: Long, name: String, onCreated: () -> Unit) {
    if (name.isBlank()) return
    viewModelScope.launch {
      runCatching { repository.addTemplateItem(templateId, name) }
        .onSuccess { onCreated() }
        .onFailure { showError("新增取证项失败", it) }
    }
  }

  fun updateTemplateItem(item: TemplateItemEntity) {
    viewModelScope.launch {
      runCatching {
        repository.updateTemplateItem(
          itemId = item.id,
          name = item.name,
          displayOrder = item.displayOrder,
          isKeyScreenshot = item.isKeyScreenshot,
          wordOrder = item.wordOrder,
          verificationMethod = item.verificationMethod,
        )
      }.onFailure { showError("修改取证项失败", it) }
    }
  }

  fun reorderTemplateItems(templateId: Long, orderedItemIds: List<Long>) {
    viewModelScope.launch {
      runCatching { repository.reorderTemplateItems(templateId, orderedItemIds) }
        .onFailure { showError("调整取证项顺序失败", it) }
    }
  }

  fun deleteTemplateItem(itemId: Long, onDeleted: () -> Unit) {
    viewModelScope.launch {
      runCatching { repository.deleteTemplateItem(itemId) }
        .onSuccess { onDeleted() }
        .onFailure { showError("删除取证项失败", it) }
    }
  }

  fun exportDeviceTypeTemplates(context: Context, directory: Uri, useSubdirectory: Boolean = true) {
    val date = ExportFileIo.dateSuffix()
    exportToDirectory(
      context, directory, if (useSubdirectory) "设备类型模板" else null,
      { "等保取证_设备类型模板_$date.json" }, "application/json", ExportKind.TEMPLATES,
      produce = { file, progress ->
        val json = TemplateTransfer.encode(repository.getDeviceTypesSnapshot())
        file.writeText(json, Charsets.UTF_8)
        TemplateTransfer.decode(file.readText(Charsets.UTF_8))
        progress(100, "模板已生成")
      },
      successMessage = { "设备类型模板已导出" },
    )
  }

  fun prepareBackup(context: Context, directory: Uri, useSubdirectory: Boolean = true) {
    if (pendingFileChanges()) return
    if (_exportProgress.value != null || _wordTemplateBusy.value || _projectImportBusy.value || _projectImport.value != null) {
      _errorMessage.value = "已有导出任务，请等待完成"
      return
    }
    backupPreflightJob?.cancel()
    val pending = BackupPreflight(directory, useSubdirectory)
    _backupPreflight.value = pending
    backupPreflightJob = viewModelScope.launch {
      try {
        val space = withContext(Dispatchers.IO) {
          val job = currentCoroutineContext()
          val (projects, deviceTypes) = repository.getBackupSnapshot()
          val templates = TemplateTransfer.encode(deviceTypes)
          val estimate = BackupSpaceEstimator.estimate(projects, templates.toByteArray(Charsets.UTF_8).size.toLong()) {
            job.ensureActive()
          }
          BackupStorage.inspect(context, directory).preview(estimate)
        }
        if (_backupPreflight.value === pending) _backupPreflight.value = pending.copy(space = space)
      } catch (throwable: Throwable) {
        if (throwable is CancellationException) throw throwable
        if (_backupPreflight.value === pending) {
          _backupPreflight.value = null
          showError("备份空间检查失败", throwable)
        }
      }
    }
  }

  fun cancelBackupPreparation() {
    backupPreflightJob?.cancel()
    _backupPreflight.value = null
  }

  fun confirmBackup(context: Context) {
    val pending = _backupPreflight.value ?: return
    if (pending.space?.canStart != true) return
    _backupPreflight.value = null
    backupAllData(context, pending.directory, pending.useSubdirectory)
  }

  private fun backupAllData(context: Context, directory: Uri, useSubdirectory: Boolean) {
    val date = ExportFileIo.dateSuffix()
    var storageGuard: BackupStorageGuard? = null
    exportToDirectory(
      context, directory, if (useSubdirectory) "数据备份" else null,
      { "Aster-数据备份-$date.zip" }, "application/zip", ExportKind.BACKUP,
      beforeSave = { file -> requireNotNull(storageGuard).beforeSave(file) },
      beforeWrite = { bytes -> requireNotNull(storageGuard).beforeDestinationWrite(bytes) },
      produce = { file, progress ->
        progress(0, "正在重新检查备份空间")
        val job = currentCoroutineContext()
        val (projects, deviceTypes) = repository.getBackupSnapshot()
        val templates = TemplateTransfer.encode(deviceTypes)
        val estimate = BackupSpaceEstimator.estimate(projects, templates.toByteArray(Charsets.UTF_8).size.toLong()) {
          job.ensureActive()
        }
        val guard = BackupStorage.inspect(context, directory).guard(estimate)
        storageGuard = guard
        val checkWrite: (Int) -> Unit = { bytes -> job.ensureActive(); guard.beforeInternalWrite(bytes) }
        BackupArchiveWriter.export(
          projects, templates, date, file, File(context.cacheDir, "backup_${UUID.randomUUID()}"),
          exportPackage = { data, target, callback -> ProjectPackageExporter.export(context, data, target, callback, checkWrite) },
          exportWord = { data, target, callback -> WordExporter.export(context, data, target, callback, checkWrite) },
          beforeProject = { job.ensureActive(); guard.beforeProject() },
          beforeWrite = checkWrite,
          onProgress = progress,
        )
      },
      successMessage = { "数据备份已完成" },
    )
  }

  fun previewTemplateImport(context: Context, source: Uri, onFinished: (PendingTemplateImport?) -> Unit) {
    viewModelScope.launch {
      runCatching {
        val packageData = withContext(Dispatchers.IO) { readTemplatePackage(context, source) }
        PendingTemplateImport(packageData, repository.previewTemplateImport(packageData))
      }.onSuccess(onFinished)
        .onFailure {
          showError("设备类型模板文件读取失败", it)
          onFinished(null)
        }
    }
  }

  fun importDeviceTypeTemplates(
    pending: PendingTemplateImport,
    conflictStrategy: TemplateConflictStrategy,
    confirmedEmpty: Boolean,
    onFinished: (Boolean) -> Unit,
  ) {
    viewModelScope.launch {
      runCatching {
        repository.importDeviceTypes(pending.data, conflictStrategy,
          if (confirmedEmpty) pending.preview.emptiedTemplates.toSet() else emptySet())
      }.onSuccess { result ->
        _errorMessage.value = buildString {
          append("设备类型模板导入完成")
          if (result.importedCount > 0) append("：新增 ${result.importedCount} 个")
          if (result.overwrittenCount > 0) append("，覆盖 ${result.overwrittenCount} 个")
          if (result.renamedCount > 0) append("（其中 ${result.renamedCount} 个自动改名）")
          if (result.skippedCount > 0) append("，跳过 ${result.skippedCount} 个")
        }
        onFinished(true)
      }.onFailure {
        showError("设备类型模板导入失败", it)
        onFinished(false)
      }
    }
  }

  fun createDevice(projectId: Long, name: String, templateId: Long, onCreated: (Long) -> Unit) {
    if (name.isBlank()) return
    viewModelScope.launch {
      runCatching { repository.createDevice(projectId, name, templateId) }
        .onSuccess(onCreated)
        .onFailure { showError("创建设备失败", it) }
    }
  }

  fun addTemporaryItem(deviceId: Long, name: String, onCreated: (Long) -> Unit) {
    if (name.isBlank()) return
    viewModelScope.launch {
      runCatching { repository.addTemporaryEvidenceItem(deviceId, name) }
        .onSuccess(onCreated)
        .onFailure { showError("新增取证项失败", it) }
    }
  }

  private val _editing = MutableStateFlow(false)
  val editing = _editing.asStateFlow()
  private val _batchUndo = MutableStateFlow<EvidenceEdit?>(null)
  val batchUndo = _batchUndo.asStateFlow()
  private val _photoUndo = MutableStateFlow<EvidenceEdit?>(null)
  val photoUndo = _photoUndo.asStateFlow()
  private val _editNotice = MutableStateFlow<EvidenceEdit?>(null)
  val editNotice = _editNotice.asStateFlow()

  fun clearEditNotice(edit: EvidenceEdit) {
    _editNotice.compareAndSet(edit, null)
  }

  private fun busyItems(): Set<Long> = buildSet {
    addAll(pendingNotes.keys)
    addAll(_saveStatuses.value.filterValues { it.blocksBatch }.keys)
    _gallerySave.value?.let { add(it.itemId) }
  }

  suspend fun previewBatchEvidenceUpdate(
    projectId: Long, group: BatchGroup, scopeIds: Set<Long>, selectedIds: Set<Long>,
    note: String, conclusion: EvidenceConclusion?, sourceItemId: Long?,
  ) = repository.previewBatchEvidenceUpdate(projectId, group, scopeIds, selectedIds,
    note, conclusion, sourceItemId, busyItems())

  fun applyBatchEvidenceUpdate(plan: BatchEvidencePlan, verified: Boolean, onApplied: () -> Unit) {
    runEdit(plan.reviewedIds, onApplied = onApplied) {
      repository.applyBatchEvidenceUpdate(plan, verified, busyItems())
    }
  }

  fun movePhoto(photoId: Long, from: EvidenceItemWithPhotos, to: EvidenceItemWithPhotos) {
    runEdit(setOf(from.item.id, to.item.id)) { repository.movePhoto(photoId, from, to) }
  }

  fun reorderPhotos(row: EvidenceItemWithPhotos, ids: List<Long>) {
    runEdit(setOf(row.item.id)) { repository.reorderPhotos(row, ids) }
  }

  fun undoEdit(edit: EvidenceEdit) {
    val slot = if (edit.kind == EditKind.BATCH) _batchUndo else _photoUndo
    if (slot.value !== edit) return
    clearEditNotice(edit)
    runEdit(edit.itemIds) {
      repository.undoEvidenceEdit(edit, busyItems())
      slot.value = null
      _errorMessage.value = "已撤销本次操作"
      null
    }
  }

  private fun runEdit(
    ids: Set<Long>,
    onApplied: () -> Unit = {},
    action: suspend () -> EvidenceEdit?,
  ) {
    if (pendingFileChanges()) return
    if (_exportProgress.value != null || _backupPreflight.value != null ||
      _projectImportBusy.value || _projectImport.value != null) {
      _errorMessage.value = "请先完成导入、导出或备份"
      return
    }
    _editing.value = true
    viewModelScope.launch {
      try {
        // A draft that finishes during the flush still invalidates the user's preview.
        val alreadyBusy = busyItems().intersect(ids)
        savePendingNotes(ids)
        check(alreadyBusy.isEmpty() && busyItems().none { it in ids }) { "存在待保存的记录，请确认保存后重试" }
        val edit = action()
        if (edit != null) {
          if (edit.kind == EditKind.BATCH) _batchUndo.value = edit else _photoUndo.value = edit
          _editNotice.value = edit
          onApplied()
        }
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        showError("未修改记录", error)
      } finally {
        _editing.value = false
      }
    }
  }

  fun updateConclusion(itemId: Long, conclusion: EvidenceConclusion) {
    conclusionJobs.remove(itemId)?.cancel()
    failedConclusions.remove(itemId)
    changeSave(itemId) { copy(conclusion = SaveStatus.SAVING) }
    conclusionJobs[itemId] = viewModelScope.launch {
      try {
        repository.updateConclusion(itemId, conclusion)
        changeSave(itemId) { copy(conclusion = SaveStatus.SAVED) }
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        failedConclusions[itemId] = conclusion
        changeSave(itemId) { copy(conclusion = SaveStatus.FAILED) }
        showError("核查结论保存失败", error)
      } finally {
        if (conclusionJobs[itemId] == currentCoroutineContext()[Job]) conclusionJobs.remove(itemId)
      }
    }
  }

  fun retryConclusion(itemId: Long) {
    failedConclusions[itemId]?.let { updateConclusion(itemId, it) }
  }

  fun pendingNote(itemId: Long) = pendingNotes[itemId]

  fun updateNote(itemId: Long, note: String) {
    pendingNotes[itemId] = note
    noteJobs.remove(itemId)?.cancel()
    setNoteStatus(itemId, SaveStatus.SAVING)
    noteJobs[itemId] = viewModelScope.launch {
      delay(NOTE_SAVE_DELAY_MS)
      persistNote(itemId, note)
    }
  }

  fun flushNote(itemId: Long) {
    val note = pendingNotes[itemId] ?: return
    noteJobs.remove(itemId)?.cancel()
    noteJobs[itemId] = viewModelScope.launch { persistNote(itemId, note) }
  }

  fun flushAllNotes() {
    pendingNotes.keys.toList().forEach(::flushNote)
  }

  suspend fun registeredPhoto(file: File): PhotoEntity? = repository.registeredPhoto(file.absolutePath)
  suspend fun discardCapture(file: File) = repository.discardCapture(file)

  suspend fun registerCapturedPhoto(itemId: Long, file: File) {
    changeSave(itemId) { copy(photo = SaveStatus.SAVING) }
    try {
      repository.commitCapture(itemId, file)
      changeSave(itemId) { copy(photo = SaveStatus.SAVED) }
    } catch (error: CancellationException) {
      changeSave(itemId) { copy(photo = SaveStatus.IDLE) }
      throw error
    } catch (error: Exception) {
      changeSave(itemId) { copy(photo = SaveStatus.FAILED) }
      throw error // Keep the file available for retry in CameraScreen.
    }
  }

  fun clearPhotoStatus(itemId: Long) = changeSave(itemId) { copy(photo = SaveStatus.IDLE) }

  fun importPhotos(itemId: Long, context: Context, uris: List<Uri>) {
    if (uris.isEmpty() || pendingFileChanges()) return
    if (_exportProgress.value != null || _backupPreflight.value != null ||
      _projectImportBusy.value || _projectImport.value != null) {
      _errorMessage.value = "请等待导出或项目导入完成后再选择相册照片"
      return
    }
    _gallerySave.value = GallerySave(itemId, uris.size)
    changeSave(itemId) { copy(photo = SaveStatus.SAVING) }
    viewModelScope.launch {
      val copiedFiles = mutableListOf<File>()
      var committed = false
      try {
        val registrations = withContext(Dispatchers.IO) {
          uris.map { uri ->
            currentCoroutineContext().ensureActive()
            val file = copyImportedPhoto(context, itemId, uri).also(copiedFiles::add)
            PhotoRegistration(file, ProjectPackageImporter.sha256(file))
          }
        }
        withContext(NonCancellable) {
          repository.registerPhotos(itemId, registrations)
          committed = true
        }
        changeSave(itemId) { copy(photo = SaveStatus.SAVED) }
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        changeSave(itemId) { copy(photo = SaveStatus.FAILED) }
        showError("照片导入失败，请重新选择", error)
      } finally {
        if (!committed) withContext(NonCancellable + Dispatchers.IO) { copiedFiles.forEach(File::delete) }
        _gallerySave.value = null
      }
    }
  }

  fun deletePhoto(photoId: Long, onFinished: (Boolean) -> Unit) {
    launchDeletion(onFinished) {
      val deleted = runCatching { repository.deletePhoto(photoId) }
        .onFailure { showError("照片删除失败，请重试", it) }
        .isSuccess
      onFinished(deleted)
    }
  }

  fun renameDevice(deviceId: Long, name: String) {
    if (name.isBlank()) return
    viewModelScope.launch {
      runCatching { repository.renameDevice(deviceId, name) }
        .onFailure { showError("修改设备名称失败", it) }
    }
  }

  fun setDeviceRequiresEvidence(deviceId: Long, requiresEvidence: Boolean) {
    viewModelScope.launch {
      runCatching { repository.setDeviceRequiresEvidence(deviceId, requiresEvidence) }
        .onFailure { showError("设备取证设置保存失败", it) }
    }
  }

  fun deleteDevice(deviceId: Long, onFinished: (Boolean) -> Unit) {
    launchDeletion(onFinished) {
      runCatching { repository.deleteDevice(deviceId) }
        .onSuccess { result ->
          _errorMessage.value = deletionMessage("设备", result.photoCount, result.failedFileCount)
          onFinished(true)
        }
        .onFailure {
          showError("删除设备失败", it)
          onFinished(false)
        }
    }
  }

  fun exportKeyScreenshotsWord(
    projectId: Long,
    context: Context,
    directory: Uri,
    useSubdirectory: Boolean = true,
    compressImages: Boolean = false,
  ) {
    var name = "项目"
    val date = ExportFileIo.dateSuffix()
    exportToDirectory(
      context, directory, if (useSubdirectory) "Word关键截图" else null,
      { "${ExportFileIo.safeName(name)}_关键设备截图_$date.docx" },
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document", ExportKind.WORD, projectId,
      produce = { file, progress ->
        val data = repository.getProjectExportData(projectId)
        name = data.project.name
        WordExporter.export(context, data, file, progress, compressImages = compressImages)
      },
      successMessage = { summary ->
        if (summary.photoCount == 0) {
          "Word 已导出，当前项目没有可插入的关键截图"
        } else {
          "Word 已导出：${summary.deviceCount} 台设备，${summary.photoCount} 张图片"
        }
      },
    )
  }

  fun exportProjectPackage(
    projectId: Long,
    context: Context,
    directory: Uri,
    useSubdirectory: Boolean = true,
  ) {
    var name = "项目"
    val date = ExportFileIo.dateSuffix()
    exportToDirectory(
      context, directory, if (useSubdirectory) "PC浏览包" else null,
      { "${ExportFileIo.safeName(name)}_浏览包_$date.zip" }, "application/zip", ExportKind.PROJECT_PACKAGE, projectId,
      produce = { file, progress ->
        val data = repository.getProjectExportData(projectId)
        name = data.project.name
        ProjectPackageExporter.export(context, data, file, progress)
      },
      successMessage = { summary -> "项目浏览包已导出：${summary.deviceCount} 台设备，${summary.photoCount} 张照片" },
    )
  }

  fun reportExportLocationError() {
    _errorMessage.value = "无法取得该目录的读写权限，请重新选择保存位置"
  }

  private fun rejectDeletionDuringExport(onFinished: (Boolean) -> Unit): Boolean {
    if (pendingFileChanges()) { onFinished(false); return true }
    if (_exportProgress.value == null && _backupPreflight.value == null && !_projectImportBusy.value && _projectImport.value == null) return false
    _errorMessage.value = "正在检查备份或导出，为保护照片完整性，请完成或取消后再删除"
    onFinished(false)
    return true
  }

  private fun <T> exportToDirectory(
    context: Context,
    directory: Uri,
    childDirectory: String?,
    fileName: () -> String,
    mimeType: String,
    kind: ExportKind,
    projectId: Long? = null,
    beforeSave: (File) -> Unit = {},
    beforeWrite: (Int) -> Unit = {},
    produce: suspend (File, (Int, String) -> Unit) -> T,
    successMessage: (T) -> String,
  ) {
    if (pendingFileChanges()) return
    if (_exportProgress.value != null || _backupPreflight.value != null || _wordTemplateBusy.value || _projectImportBusy.value || _projectImport.value != null) {
      _errorMessage.value = "已有导出或备份确认任务，请完成或取消后重试"
      return
    }
    _exportProgress.value = ExportProgress(kind, projectId, 0, "正在准备导出")
    viewModelScope.launch {
      var destination: Uri? = null
      val temporaryFile = File(context.cacheDir, "export_${UUID.randomUUID()}.tmp")
      try {
        // Save pending edits before taking the export snapshot; never silently omit unsaved notes.
        savePendingNotes()
        conclusionJobs.values.toList().forEach { it.join() }
        val result = withContext(Dispatchers.IO) {
          val job = currentCoroutineContext()
          fun progress(percent: Int, message: String) {
            job.ensureActive()
            val previous = _exportProgress.value?.percent ?: 0
            _exportProgress.value = ExportProgress(kind, projectId, maxOf(previous, percent.coerceIn(0, 100)), message)
          }
          val summary = produce(temporaryFile) { value, message -> progress(value.coerceIn(0, 100) * 75 / 100, message) }
          beforeSave(temporaryFile)
          val targetDirectory = if (childDirectory == null) directory else {
            requireNotNull(createChildTree(context, directory, childDirectory)) { "无法创建导出子目录，请检查权限" }
          }
          destination = requireNotNull(createFileTree(context, targetDirectory, fileName(), mimeType)) { "无法创建新导出文件，请检查权限" }
          val target = requireNotNull(destination)
          ExportFileIo.copyAndVerify(
            temporaryFile,
            openOutput = { requireNotNull(context.contentResolver.openOutputStream(target, "wt")) { "无法写入保存位置" } },
            openInput = { requireNotNull(context.contentResolver.openInputStream(target)) { "无法回读保存文件" } },
            beforeWrite = beforeWrite,
            onProgress = { value, message -> progress(75 + value * 25 / 100, message) },
          )
          val actualName = runCatching { DocumentFile.fromSingleUri(context, target)?.name }.getOrNull() ?: fileName()
          VerifiedExport(target, targetDirectory, actualName, temporaryFile.length(), mimeType, successMessage(summary))
        }
        _verifiedExport.value = result
      } catch (throwable: Throwable) {
        val cleaned = withContext(NonCancellable + Dispatchers.IO) {
          destination?.let { uri ->
            runCatching { DocumentFile.fromSingleUri(context, uri)?.delete() == true }.getOrDefault(false)
          } ?: true
        }
        val suffix = if (cleaned) "" else "；未能清理本次不完整文件，请手动删除，不要作为有效备份使用"
        showError("导出失败", IllegalStateException("${throwable.message ?: "未知错误"}$suffix", throwable))
        if (throwable is CancellationException) throw throwable
      } finally {
        withContext(NonCancellable + Dispatchers.IO) { temporaryFile.delete() }
        _exportProgress.value = null
      }
    }
  }

  fun clearError() {
    _errorMessage.value = null
  }

  private suspend fun persistNote(itemId: Long, note: String) {
    try {
      repository.updateNote(itemId, note)
      currentCoroutineContext().ensureActive()
      if (pendingNotes[itemId] == note) {
        pendingNotes.remove(itemId)
        noteJobs.remove(itemId)
        setNoteStatus(itemId, SaveStatus.SAVED)
      }
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      currentCoroutineContext().ensureActive()
      setNoteStatus(itemId, SaveStatus.FAILED)
      showError("备注保存失败，请重试", error)
    }
  }

  private fun setNoteStatus(itemId: Long, status: SaveStatus) =
    changeSave(itemId) { copy(note = status) }

  private fun changeSave(itemId: Long, update: ItemSaves.() -> ItemSaves) {
    val current = _saveStatuses.value
    _saveStatuses.value = current + (itemId to (current[itemId] ?: ItemSaves()).update())
  }

  private fun showError(prefix: String, throwable: Throwable) {
    _errorMessage.value = "$prefix：${throwable.message ?: "未知错误"}"
  }

  private fun readTemplatePackage(context: Context, source: Uri) =
    requireNotNull(context.contentResolver.openInputStream(source)) { "无法读取所选文件" }
      .bufferedReader(Charsets.UTF_8)
      .use { reader ->
        val text = StringBuilder()
        val chunk = CharArray(8192)
        while (true) {
          val count = reader.read(chunk)
          if (count < 0) break
          require(text.length + count <= MAX_TEMPLATE_FILE_CHARS) { "模板文件过大" }
          text.append(chunk, 0, count)
        }
        TemplateTransfer.decode(text.toString())
      }

  private fun deletionMessage(target: String, photoCount: Int, failedFileCount: Int): String =
    if (failedFileCount == 0) {
      "${target}已删除，同时清理 $photoCount 张照片"
    } else {
      "${target}已删除，但有 $failedFileCount 个照片文件未能清理"
    }

  private companion object {
    const val MAX_TEMPLATE_FILE_CHARS = 5_000_000
    const val NOTE_SAVE_DELAY_MS = 350L
  }

  private fun copyImportedPhoto(context: Context, itemId: Long, uri: Uri): File {
    val resolver = context.contentResolver
    val extension = resolver.getType(uri)
      ?.let(MimeTypeMap.getSingleton()::getExtensionFromMimeType)
      ?.takeIf(String::isNotBlank)
      ?: "jpg"
    val directory = File(context.filesDir, "originals/item_$itemId").apply { mkdirs() }
    val destination = File(directory, "IMG_${System.currentTimeMillis()}_${UUID.randomUUID()}.$extension")
    try {
      requireNotNull(resolver.openInputStream(uri)) { "无法读取相册照片" }.use { input ->
        destination.outputStream().use { output -> input.copyTo(output) }
      }
      require(destination.isFile && destination.length() > 0L) { "相册照片为空" }
      return destination
    } catch (throwable: Throwable) {
      destination.delete()
      throw throwable
    }
  }
}
