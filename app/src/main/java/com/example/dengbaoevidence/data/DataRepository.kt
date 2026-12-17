package com.example.dengbaoevidence.data

import androidx.room.withTransaction
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

data class PhotoRegistration(
  val file: File,
  val sha256: String,
)

data class PhotoCleanupResult(
  val photoCount: Int,
  val failedFileCount: Int,
)

data class ProjectSupplementPlan(
  val project: ProjectEntity,
  val devices: List<DeviceAdditions>,
) {
  val itemCount: Int get() = devices.sumOf { it.items.size }

  data class DeviceAdditions(val device: DeviceEntity, val items: List<TemplateItemEntity>)
}

class DataRepository(
  private val database: EvidenceDatabase,
  private val dao: EvidenceDao = database.evidenceDao(),
) {
  private val projectImportMutex = Mutex()

  fun observeProjects(): Flow<List<ProjectSummary>> = dao.observeProjects()

  suspend fun getProjectSummariesSnapshot(): List<ProjectSummary> = database.withTransaction { dao.getProjectSummaries() }

  fun observeProject(projectId: Long): Flow<ProjectEntity?> = dao.observeProject(projectId)

  fun observeDeviceTypes(): Flow<List<DeviceTypeWithItems>> = dao.observeDeviceTypes()

  suspend fun getDeviceTypesSnapshot(): List<DeviceTypeWithItems> = database.withTransaction { dao.getDeviceTypes() }

  fun observeDevices(projectId: Long): Flow<List<DeviceWithItems>> = dao.observeDevices(projectId)

  fun observeDevice(deviceId: Long): Flow<DeviceWithItems?> = dao.observeDevice(deviceId)

  fun observeEvidenceItem(itemId: Long): Flow<EvidenceItemWithPhotos?> = dao.observeEvidenceItem(itemId)

  suspend fun getProjectExportData(projectId: Long): ProjectExportData = database.withTransaction {
    ProjectExportData(
      project = requireNotNull(dao.getProject(projectId)) { "项目不存在" },
      devices = dao.getDevices(projectId),
    )
  }

  suspend fun createDeviceType(name: String, copyFromTemplateId: Long? = null): Long = database.withTransaction {
    val trimmedName = name.trim()
    require(trimmedName.isNotEmpty()) { "设备类型名称不能为空" }
    check(trimmedName !in SYSTEM_TEMPLATES) { "“$trimmedName”是系统保留模板" }
    check(dao.findDeviceType(trimmedName) == null) { "设备类型已存在" }
    val sourceItems = copyFromTemplateId?.let { sourceId ->
      requireNotNull(dao.getDeviceType(sourceId)) { "复制源模板不存在" }.also {
        check(!it.template.isSystemTemplate) { "不能复制固定模板" }
      }.items
    }
    val templateId = dao.insertDeviceType(
      DeviceTypeTemplateEntity(
        name = trimmedName,
        createdAt = System.currentTimeMillis(),
        sortOrder = dao.maxDeviceTypeOrder() + 1,
      ),
    )
    check(templateId > 0) { "设备类型创建失败" }
    dao.insertTemplateItems(
      sourceItems?.map { source ->
        TemplateItemEntity(
          templateId = templateId,
          name = source.name,
          displayOrder = source.displayOrder,
          isKeyScreenshot = source.isKeyScreenshot,
          wordOrder = source.wordOrder,
          excludedFromProgress = source.excludedFromProgress,
          verificationMethod = source.verificationMethod,
        )
      } ?: listOf(
        TemplateItemEntity(
          templateId = templateId,
          name = OTHER_ITEM_NAME,
          displayOrder = 0,
          isKeyScreenshot = false,
          wordOrder = null,
          excludedFromProgress = true,
        ),
      ),
    )
    templateId
  }

  suspend fun renameDeviceType(templateId: Long, name: String) = database.withTransaction {
    val trimmedName = name.trim()
    require(trimmedName.isNotEmpty()) { "设备类型名称不能为空" }
    check(trimmedName !in SYSTEM_TEMPLATES) { "“$trimmedName”是系统保留模板" }
    val current = requireNotNull(dao.getDeviceType(templateId)) { "设备类型不存在" }
    check(!current.template.isSystemTemplate) { "固定模板不能修改名称" }
    check(current.template.name == trimmedName || dao.findDeviceType(trimmedName) == null) { "设备类型已存在" }
    check(dao.updateDeviceTypeName(templateId, trimmedName) == 1) { "设备类型不存在" }
  }

  suspend fun reorderDeviceTypes(orderedTemplateIds: List<Long>) = database.withTransaction {
    val templates = dao.getDeviceTypes()
    val templateIds = templates.map { it.template.id }.toSet()
    require(orderedTemplateIds.size == templateIds.size && orderedTemplateIds.toSet() == templateIds) {
      "设备类型顺序数据不完整"
    }
    val systemTemplateIds = templates.filter { it.template.isSystemTemplate }.map { it.template.id }
    check(orderedTemplateIds.take(systemTemplateIds.size) == systemTemplateIds) { "固定模板必须保持在列表顶部" }
    orderedTemplateIds.forEachIndexed { index, templateId ->
      check(dao.updateDeviceTypeOrder(templateId, index) == 1) { "设备类型不存在" }
    }
  }

  suspend fun deleteDeviceType(templateId: Long) = database.withTransaction {
    val template = requireNotNull(dao.getDeviceType(templateId)) { "设备类型不存在" }
    check(!template.template.isSystemTemplate) { "固定模板不能删除" }
    check(dao.deviceTypeCount() > 1) { "至少需要保留一个设备类型" }
    check(dao.deleteDeviceType(templateId) == 1) { "设备类型删除失败" }
  }

  suspend fun addTemplateItem(templateId: Long, name: String): Long = database.withTransaction {
    val trimmedName = name.trim()
    require(trimmedName.isNotEmpty()) { "取证项名称不能为空" }
    check(trimmedName != OTHER_ITEM_NAME) { "“其他”是模板保留项" }
    val template = requireNotNull(dao.getDeviceType(templateId)) { "设备类型不存在" }
    check(template.items.none { sameEvidenceName(it.name, trimmedName) }) { "取证项名称已存在" }
    val otherItem = requireNotNull(template.items.firstOrNull { it.name == OTHER_ITEM_NAME }) { "模板缺少“其他”保留项" }
    val newOrder = otherItem.displayOrder
    dao.shiftTemplateItemOrders(templateId, newOrder)
    dao.insertTemplateItem(
      TemplateItemEntity(
        templateId = templateId,
        name = trimmedName,
        displayOrder = newOrder,
        isKeyScreenshot = false,
        wordOrder = null,
        excludedFromProgress = false,
      ),
    )
  }

  suspend fun updateTemplateItem(
    itemId: Long,
    name: String,
    displayOrder: Int,
    isKeyScreenshot: Boolean,
    wordOrder: Int?,
    verificationMethod: String = "",
  ) = database.withTransaction {
    val trimmedName = name.trim()
    require(trimmedName.isNotEmpty()) { "取证项名称不能为空" }
    require(displayOrder >= 0) { "App 显示顺序必须是非负整数" }
    require(wordOrder == null || wordOrder >= 0) { "Word 顺序必须是非负整数" }
    val current = requireNotNull(dao.getTemplateItem(itemId)) { "取证项不存在" }
    if (current.name == OTHER_ITEM_NAME) {
      check(trimmedName == current.name && displayOrder == current.displayOrder &&
        isKeyScreenshot == current.isKeyScreenshot && wordOrder == current.wordOrder) { "“其他”的名称、顺序和关键截图属性不可修改" }
    }
    val template = requireNotNull(dao.getDeviceType(current.templateId)) { "设备类型不存在" }
    check(template.items.none { it.id != itemId && sameEvidenceName(it.name, trimmedName) }) { "取证项名称已存在" }
    check(dao.updateTemplateItem(itemId, trimmedName, displayOrder, isKeyScreenshot, wordOrder, verificationMethod) == 1) { "取证项不存在" }
  }

  suspend fun reorderTemplateItems(templateId: Long, orderedItemIds: List<Long>) = database.withTransaction {
    val template = requireNotNull(dao.getDeviceType(templateId)) { "设备类型不存在" }
    val itemsById = template.items.associateBy { it.id }
    require(orderedItemIds.size == itemsById.size && orderedItemIds.toSet() == itemsById.keys) { "取证项顺序数据不完整" }
    check(itemsById.getValue(orderedItemIds.last()).name == OTHER_ITEM_NAME) { "“其他”必须保留在末尾" }
    orderedItemIds.forEachIndexed { index, itemId ->
      check(dao.updateTemplateItemDisplayOrder(itemId, index) == 1) { "取证项不存在" }
    }
  }

  suspend fun deleteTemplateItem(itemId: Long) = database.withTransaction {
    val item = requireNotNull(dao.getTemplateItem(itemId)) { "取证项不存在" }
    check(item.name != OTHER_ITEM_NAME) { "不能删除“其他”取证项" }
    check(dao.deleteTemplateItem(itemId) == 1) { "取证项删除失败" }
  }

  suspend fun previewTemplateImport(packageData: TemplateTransferPackage): TemplateImportPreview = database.withTransaction {
    val existingTemplates = dao.getDeviceTypes().associateBy { it.template.name }
    val duplicateNames = packageData.templates.map { it.name }.filter { it in existingTemplates }
    val identicalNames = duplicateNames.filter { name ->
      templateDifference(existingTemplates.getValue(name), packageData.templates.first { it.name == name }).isEmpty()
    }
    val differentNames = duplicateNames - identicalNames.toSet()
    TemplateImportPreview(
      templateCount = packageData.templates.size,
      emptiedTemplates = packageData.templates.filter { incoming ->
        incoming.items.none { it.name != OTHER_ITEM_NAME } &&
          existingTemplates[incoming.name]?.items?.any { it.name != OTHER_ITEM_NAME } == true
      }.map { it.name },
      duplicateNames = duplicateNames,
      identicalNames = identicalNames,
      differentNames = differentNames,
      differenceDetails = differentNames.associateWith { name ->
        templateDifference(existingTemplates.getValue(name), packageData.templates.first { it.name == name })
      },
    )
  }

  suspend fun getBackupSnapshot(): Pair<List<ProjectExportData>, List<DeviceTypeWithItems>> = database.withTransaction {
    val projects = dao.getProjectSummaries().map { summary ->
      ProjectExportData(summary.project, dao.getDevices(summary.project.id))
    }
    projects to dao.getDeviceTypes()
  }

  private fun templateDifference(existing: DeviceTypeWithItems, imported: TransferredTemplate): List<String> {
    val currentItems = existing.items.sortedBy { it.displayOrder }
    val importedItems = imported.items.sortedBy { it.displayOrder }
    return buildList {
      if (currentItems.size != importedItems.size) {
        add("取证项数量 ${currentItems.size} → ${importedItems.size}")
      }
      val count = minOf(currentItems.size, importedItems.size)
      repeat(count) { index ->
        val current = currentItems[index]
        val incoming = importedItems[index]
        if (current.name != incoming.name) add("第 ${index + 1} 项名称：${current.name} → ${incoming.name}")
        if (current.isKeyScreenshot != incoming.isKeyScreenshot) add("${incoming.name}：关键截图属性变化")
        if (current.wordOrder != incoming.wordOrder) add("${incoming.name}：Word 顺序变化")
        if (current.verificationMethod != incoming.verificationMethod) add("${incoming.name}：核查方式变化")
      }
    }
  }

  suspend fun importDeviceTypes(
    packageData: TemplateTransferPackage,
    conflictStrategy: TemplateConflictStrategy,
    confirmedEmpty: Set<String> = emptySet(),
  ): TemplateImportResult = database.withTransaction {
    ensureSystemTemplates()
    val existingTemplates = dao.getDeviceTypes().associateBy { it.template.name }.toMutableMap()
    val usedNames = existingTemplates.keys.toMutableSet()
    var nextSortOrder = dao.maxDeviceTypeOrder() + 1
    var importedCount = 0
    var overwrittenCount = 0
    var renamedCount = 0
    var skippedCount = 0

    packageData.templates.forEach { imported ->
      val existing = existingTemplates[imported.name]
      if (conflictStrategy == TemplateConflictStrategy.OVERWRITE &&
        existing?.items?.any { it.name != OTHER_ITEM_NAME } == true &&
        imported.items.none { it.name != OTHER_ITEM_NAME }) {
        check(imported.name in confirmedEmpty) { "覆盖将清空“${imported.name}”的普通取证项，请重新确认" }
      }
      when {
        existing != null && templateDifference(existing, imported).isEmpty() -> skippedCount++
        existing?.template?.isSystemTemplate == true && conflictStrategy == TemplateConflictStrategy.OVERWRITE -> {
          dao.deleteTemplateItems(existing.template.id)
          insertImportedItems(existing.template.id, imported.items)
          overwrittenCount++
        }
        existing?.template?.isSystemTemplate == true -> skippedCount++
        existing == null -> {
          val templateId = insertImportedTemplate(imported.name, nextSortOrder++, imported.items)
          existingTemplates[imported.name] = requireNotNull(dao.getDeviceType(templateId))
          usedNames += imported.name
          importedCount++
        }
        conflictStrategy == TemplateConflictStrategy.SKIP -> skippedCount++
        conflictStrategy == TemplateConflictStrategy.OVERWRITE -> {
          dao.deleteTemplateItems(existing.template.id)
          insertImportedItems(existing.template.id, imported.items)
          overwrittenCount++
        }
        else -> {
          val renamed = uniqueImportedTemplateName(imported.name, usedNames)
          val templateId = insertImportedTemplate(renamed, nextSortOrder++, imported.items)
          existingTemplates[renamed] = requireNotNull(dao.getDeviceType(templateId))
          usedNames += renamed
          importedCount++
          renamedCount++
        }
      }
    }
    TemplateImportResult(importedCount, overwrittenCount, renamedCount, skippedCount)
  }

  private suspend fun insertImportedTemplate(
    name: String,
    sortOrder: Int,
    items: List<TransferredTemplateItem>,
  ): Long {
    val templateId = dao.insertDeviceType(
      DeviceTypeTemplateEntity(name = name, createdAt = System.currentTimeMillis(), sortOrder = sortOrder),
    )
    check(templateId > 0) { "设备类型导入失败" }
    insertImportedItems(templateId, items)
    return templateId
  }

  private suspend fun insertImportedItems(templateId: Long, items: List<TransferredTemplateItem>) {
    dao.insertTemplateItems(
      items.mapIndexed { index, item ->
        TemplateItemEntity(
          templateId = templateId,
          name = item.name,
          displayOrder = index,
          isKeyScreenshot = item.isKeyScreenshot,
          wordOrder = item.wordOrder,
          excludedFromProgress = item.excludedFromProgress,
          verificationMethod = item.verificationMethod,
        )
      },
    )
  }

  private fun uniqueImportedTemplateName(baseName: String, usedNames: Set<String>): String {
    val first = "$baseName（导入）"
    if (first !in usedNames) return first
    var suffix = 2
    while ("$baseName（导入$suffix）" in usedNames) suffix++
    return "$baseName（导入$suffix）"
  }

  suspend fun ensureDefaultTemplates() {
    database.withTransaction { ensureSystemTemplates() }
  }

  suspend fun createProject(name: String, sLevel: Int = 2, aLevel: Int = 2): Long = database.withTransaction {
    val trimmedName = name.trim()
    require(trimmedName.isNotEmpty()) { "项目名称不能为空" }
    require(sLevel in 2..3 && aLevel in 2..3) { "S 和 A 等级只能选择 2 或 3" }
    check(!dao.projectNameExists(trimmedName)) { "项目名称已存在，请使用其他名称" }
    val overviewTemplate = ensureSystemTemplate(PROJECT_OVERVIEW_TYPE_NAME, PROJECT_OVERVIEW_SYSTEM_KEY)
    check(overviewTemplate.items.map { normalizedEvidenceName(it.name) }.distinct().size == overviewTemplate.items.size) {
      "项目整体情况模板中存在重复取证项名称，请先整理模板"
    }
    val now = System.currentTimeMillis()
    val projectId = dao.insertProject(ProjectEntity(name = trimmedName, createdAt = now, sLevel = sLevel, aLevel = aLevel))
    val deviceId = dao.insertDevice(
      DeviceEntity(
        projectId = projectId,
        name = PROJECT_OVERVIEW_DEVICE_NAME,
        typeName = overviewTemplate.template.name,
        createdAt = now,
      ),
    )
    dao.insertEvidenceItems(
      overviewTemplate.items.sortedBy { it.displayOrder }.map { source ->
        EvidenceItemEntity(
          deviceId = deviceId,
          name = source.name,
          displayOrder = source.displayOrder,
          isKeyScreenshot = source.isKeyScreenshot,
          wordOrder = source.wordOrder,
          excludedFromProgress = source.excludedFromProgress,
          isTemporary = false,
          verificationMethod = source.verificationMethod,
          updatedAt = now,
        )
      },
    )
    projectId
  }

  suspend fun renameProject(projectId: Long, name: String) = database.withTransaction {
    val trimmedName = name.trim()
    require(trimmedName.isNotEmpty()) { "项目名称不能为空" }
    requireNotNull(dao.getProject(projectId)) { "项目不存在" }
    check(!dao.projectNameExists(trimmedName, projectId)) { "项目名称已存在，请使用其他名称" }
    check(dao.updateProjectName(projectId, trimmedName) == 1) { "项目不存在" }
  }

  suspend fun updateProjectDetails(projectId: Long, name: String, sLevel: Int, aLevel: Int) = database.withTransaction {
    val trimmedName = name.trim()
    require(trimmedName.isNotEmpty()) { "项目名称不能为空" }
    require(sLevel in 2..3 && aLevel in 2..3) { "S 和 A 等级只能选择 2 或 3" }
    val current = requireNotNull(dao.getProject(projectId)) { "项目不存在" }
    check(current.name == trimmedName || !dao.projectNameExists(trimmedName, projectId)) { "项目名称已存在，请使用其他名称" }
    check(dao.updateProjectDetails(projectId, trimmedName, sLevel, aLevel) == 1) { "项目不存在" }
  }

  suspend fun previewProjectSupplements(projectId: Long): ProjectSupplementPlan =
    database.withTransaction { buildProjectSupplementPlan(projectId) }

  suspend fun applyProjectSupplements(preview: ProjectSupplementPlan): Int = database.withTransaction {
    val current = buildProjectSupplementPlan(preview.project.id)
    check(current == preview) { "项目、设备或模板已变化，请重新预览补齐取证项" }
    val now = System.currentTimeMillis()
    for ((device, items) in current.devices) {
      val startOrder = dao.maxEvidenceItemOrder(device.id) + 1
      dao.insertEvidenceItems(items.mapIndexed { index, item ->
        item.toEvidenceItem(device.id, now, displayOrder = startOrder + index)
      })
    }
    current.itemCount
  }

  private suspend fun buildProjectSupplementPlan(projectId: Long): ProjectSupplementPlan {
    val project = requireNotNull(dao.getProject(projectId)) { "项目不存在" }
    val supplements = projectSupplementItems(project)
    if (supplements.isEmpty()) return ProjectSupplementPlan(project, emptyList())
    val devices = dao.getDevices(projectId).sortedBy { it.device.id }.mapNotNull { current ->
      if (sameEvidenceName(current.device.typeName, PROJECT_OVERVIEW_TYPE_NAME)) return@mapNotNull null
      val additions = missingSupplementItems(supplements, current.items.map { it.item.name })
      additions.takeIf { it.isNotEmpty() }?.let { ProjectSupplementPlan.DeviceAdditions(current.device, it) }
    }
    return ProjectSupplementPlan(project, devices)
  }

  private suspend fun projectSupplementItems(project: ProjectEntity): List<TemplateItemEntity> = buildList {
    if (project.sLevel == 3) addAll(ensureSystemTemplate(S3_TEMPLATE_NAME, S3_SYSTEM_KEY).items.sortedBy { it.displayOrder })
    if (project.aLevel == 3) addAll(ensureSystemTemplate(A3_TEMPLATE_NAME, A3_SYSTEM_KEY).items.sortedBy { it.displayOrder })
  }

  private fun missingSupplementItems(supplements: List<TemplateItemEntity>, existingNames: List<String>): List<TemplateItemEntity> {
    val names = existingNames.mapTo(mutableSetOf(), ::normalizedEvidenceName)
    names += normalizedEvidenceName(OTHER_ITEM_NAME)
    return supplements.filter { names.add(normalizedEvidenceName(it.name)) }
  }

  private fun TemplateItemEntity.toEvidenceItem(deviceId: Long, now: Long, displayOrder: Int = this.displayOrder) =
    EvidenceItemEntity(
      deviceId = deviceId,
      name = name,
      displayOrder = displayOrder,
      isKeyScreenshot = isKeyScreenshot,
      wordOrder = wordOrder,
      excludedFromProgress = excludedFromProgress,
      isTemporary = false,
      verificationMethod = verificationMethod,
      updatedAt = now,
    )

  suspend fun deleteProject(projectId: Long): PhotoCleanupResult {
    val photoPaths = database.withTransaction {
      requireNotNull(dao.getProject(projectId)) { "项目不存在" }
      val paths = dao.getDevices(projectId)
        .flatMap { device -> device.items }
        .flatMap { item -> item.photos }
        .map { photo -> photo.path }
      check(dao.deleteProject(projectId) == 1) { "项目删除失败" }
      paths
    }
    return deletePhotoFiles(photoPaths)
  }

  suspend fun createDevice(projectId: Long, name: String, templateId: Long): Long =
    database.withTransaction {
      val trimmedName = name.trim()
      require(trimmedName.isNotEmpty()) { "设备名称不能为空" }
      val project = requireNotNull(dao.getProject(projectId)) { "项目不存在" }
      check(dao.getDevices(projectId).none { sameEvidenceName(it.device.name, trimmedName) }) { "此项目已有同名设备" }
      val template = requireNotNull(dao.getDeviceType(templateId)) { "设备类型不存在" }
      check(!template.template.isSystemTemplate) { "固定模板由系统自动应用" }
      check(template.items.map { normalizedEvidenceName(it.name) }.distinct().size == template.items.size) {
        "设备类型模板中存在重复取证项名称，请先整理模板"
      }
      val now = System.currentTimeMillis()
      val additions = missingSupplementItems(projectSupplementItems(project), template.items.map { it.name })
      val items = if (additions.isEmpty()) template.items else {
        val (other, base) = template.items.sortedBy { it.displayOrder }.partition { it.name == OTHER_ITEM_NAME }
        (base + additions + other).mapIndexed { index, item -> item.copy(displayOrder = index) }
      }
      val deviceId = dao.insertDevice(
        DeviceEntity(
          projectId = projectId,
          name = trimmedName,
          typeName = template.template.name,
          createdAt = now,
        ),
      )
      dao.insertEvidenceItems(items.map { it.toEvidenceItem(deviceId, now) })
      deviceId
    }

  suspend fun renameDevice(deviceId: Long, name: String) = database.withTransaction {
    val trimmedName = name.trim()
    require(trimmedName.isNotEmpty()) { "设备名称不能为空" }
    val current = requireNotNull(dao.getDevice(deviceId)) { "设备不存在" }
    check(!current.isProjectOverview) { "项目整体情况不能改名" }
    check(dao.getDevices(current.projectId).none { it.device.id != deviceId && sameEvidenceName(it.device.name, trimmedName) }) {
      "此项目已有同名设备"
    }
    check(dao.updateDeviceName(deviceId, trimmedName) == 1) { "设备不存在" }
  }

  suspend fun setDeviceRequiresEvidence(deviceId: Long, requiresEvidence: Boolean) = database.withTransaction {
    requireNotNull(dao.getDevice(deviceId)) { "设备不存在" }
    check(dao.updateDeviceRequiresEvidence(deviceId, requiresEvidence) == 1) { "设备设置保存失败" }
  }

  suspend fun deleteDevice(deviceId: Long): PhotoCleanupResult {
    val photoPaths = database.withTransaction {
      val device = requireNotNull(dao.getDeviceWithItems(deviceId)) { "设备不存在" }
      check(!device.device.isProjectOverview) { "项目整体情况不能单独删除" }
      val paths = device.items.flatMap { item -> item.photos }.map { photo -> photo.path }
      check(dao.deleteDevice(deviceId) == 1) { "设备删除失败" }
      paths
    }
    return deletePhotoFiles(photoPaths)
  }

  suspend fun addTemporaryEvidenceItem(deviceId: Long, name: String): Long = database.withTransaction {
    val trimmedName = name.trim()
    require(trimmedName.isNotEmpty()) { "取证项名称不能为空" }
    val current = requireNotNull(dao.getDeviceWithItems(deviceId)) { "设备不存在" }
    check(current.items.none { sameEvidenceName(it.item.name, trimmedName) }) { "此设备已有同名取证项" }
    val nextOrder = dao.maxEvidenceItemOrder(deviceId) + 1
    dao.insertEvidenceItem(
      EvidenceItemEntity(
        deviceId = deviceId,
        name = trimmedName,
        displayOrder = nextOrder,
        isKeyScreenshot = false,
        wordOrder = null,
        excludedFromProgress = false,
        isTemporary = true,
        updatedAt = System.currentTimeMillis(),
      ),
    )
  }

  // Fetch only the reviewed rows and their owners. Canonical order makes snapshots independent of Room relation order.
  private suspend fun snapshots(ids: Collection<Long>): List<EvidenceSnapshot> {
    val rows = ids.distinct().chunked(500).flatMap { dao.getItemsWithPhotos(it) }.associateBy { it.item.id }
    val devices = rows.values.map { it.item.deviceId }.distinct().chunked(500)
      .flatMap { dao.getDevicesById(it) }.associateBy { it.id }
    return ids.map { id ->
      val row = checkNotNull(rows[id]) { "取证项已变化，请重新操作" }
      EvidenceSnapshot(devices.getValue(row.item.deviceId), row.copy(photos = row.orderedPhotos))
    }
  }

  suspend fun previewBatchEvidenceUpdate(
    projectId: Long,
    group: BatchGroup,
    scopeIds: Set<Long>,
    selectedIds: Set<Long>,
    note: String,
    conclusion: EvidenceConclusion? = null,
    sourceItemId: Long? = null,
    busyIds: Set<Long> = emptySet(),
  ): BatchEvidencePlan = database.withTransaction {
    val rows = snapshots(scopeIds + listOfNotNull(sourceItemId)).associateBy { it.id }
    buildBatchPlan(projectId, group, scopeIds.map(rows::getValue), selectedIds, note, conclusion,
      sourceItemId?.let(rows::getValue), busyIds)
  }

  suspend fun applyBatchEvidenceUpdate(
    plan: BatchEvidencePlan,
    verified: Boolean,
    busyIds: Set<Long> = emptySet(),
  ): EvidenceEdit = database.withTransaction {
    require(verified) { "请确认已逐台核查所选设备配置" }
    val current = snapshots(plan.reviewedIds).associateBy { it.id }
    val targets = plan.targets.map { current.getValue(it.id) }
    val source = plan.source?.let { current.getValue(it.id) }
    check(targets == plan.targets && source == plan.source && plan.reviewedIds.none { it in busyIds }) {
      "记录或保存状态已变化，请重新预览"
    }
    val checked = buildBatchPlan(plan.projectId, plan.group, targets, plan.affectedIds, plan.note,
      plan.conclusion, source, busyIds)
    check(checked.targets == plan.targets) { "部分设备已不再符合条件，请重新预览" }
    val now = System.currentTimeMillis()
    targets.forEach { row ->
      val compliant = (plan.conclusion ?: row.record.item.conclusion) == EvidenceConclusion.COMPLIANT
      check(dao.writeBatchNote(row.id, plan.note, compliant, now) == 1)
    }
    EvidenceEdit(EditKind.BATCH, targets, snapshots(plan.affectedIds), plan.skipped)
  }

  fun observePhotoDevice(photoId: Long) = dao.observePhotoDevice(photoId)

  suspend fun movePhoto(photoId: Long, from: EvidenceItemWithPhotos, to: EvidenceItemWithPhotos): EvidenceEdit =
    database.withTransaction {
      val ids = listOf(from.item.id, to.item.id)
      require(ids.first() != ids.last()) { "请选择其他取证项" }
      val before = snapshots(ids)
      val (source, target) = before
      require(source.device.id == target.device.id) { "照片只能在同一设备内移动" }
      check(source.record == from.copy(photos = from.orderedPhotos) && target.record == to.copy(photos = to.orderedPhotos)) {
        "源项或目标项已变化，请重新选择"
      }
      check(source.record.photos.any { it.id == photoId }) { "照片已不在源项" }
      val position = Math.addExact(dao.maxPhotoOrder(target.id), 1)
      check(dao.movePhoto(photoId, source.id, target.id, position) == 1)
      // Progress and missing-shot status are derived from @Relation, never cached in v7.
      EvidenceEdit(EditKind.MOVE, before, snapshots(ids))
    }

  suspend fun reorderPhotos(expected: EvidenceItemWithPhotos, orderedIds: List<Long>): EvidenceEdit =
    database.withTransaction {
      val id = expected.item.id
      val before = snapshots(listOf(id))
      val current = before.single().record
      check(current == expected.copy(photos = expected.orderedPhotos)) { "取证项已变化，请重新排序" }
      validatePhotoOrder(current.photos, orderedIds)
      orderedIds.forEachIndexed { index, photoId -> check(dao.updatePhotoOrder(photoId, id, index) == 1) }
      EvidenceEdit(EditKind.REORDER, before, snapshots(listOf(id)))
    }

  suspend fun undoEvidenceEdit(edit: EvidenceEdit, busyIds: Set<Long> = emptySet()) = database.withTransaction {
    check(edit.itemIds.none { it in busyIds } && snapshots(edit.itemIds) == edit.after) {
      "记录或照片已有后续变更，无法安全撤销"
    }
    when (edit.kind) {
      EditKind.BATCH -> edit.before.forEach { row ->
        val item = row.record.item
        check(dao.writeBatchNote(item.id, item.note, item.isCompliant, System.currentTimeMillis()) == 1)
      }
      EditKind.MOVE -> {
        val source = edit.before.first()
        val target = edit.before.last()
        val movedIds = edit.after.last().record.photos.map { it.id }.toSet()
        val moved = source.record.photos.single { it.id in movedIds }
        check(dao.movePhoto(moved.id, target.id, source.id, moved.sortOrder) == 1)
      }
      EditKind.REORDER -> edit.before.single().record.photos.forEach { photo ->
        check(dao.updatePhotoOrder(photo.id, photo.evidenceItemId, photo.sortOrder) == 1)
      }
    }
    Unit
  }

  suspend fun updateNote(itemId: Long, note: String) {
    check(dao.updateNote(itemId, note, System.currentTimeMillis()) == 1) { "取证项不存在" }
  }

  suspend fun updateConclusion(itemId: Long, conclusion: EvidenceConclusion) {
    val isCompliant = conclusion != EvidenceConclusion.NON_COMPLIANT
    val isNotApplicable = conclusion == EvidenceConclusion.NOT_APPLICABLE
    check(dao.updateConclusion(itemId, isCompliant, isNotApplicable, System.currentTimeMillis()) == 1) {
      "取证项不存在"
    }
  }

  suspend fun registeredPhoto(path: String) = dao.getPhotoByPath(path)

  // Registration and discard serialize on Room's writer. A recreated UI may repeat either operation.
  suspend fun commitCapture(itemId: Long, file: File): Long = withContext(Dispatchers.IO) {
    val path = file.absolutePath
    val hash = ProjectPackageImporter.sha256(file)
    withContext(NonCancellable) {
      database.withTransaction {
        val existing = dao.getPhotoByPath(path)
        if (existing == null) registerPhoto(itemId, file, hash)
        else {
          check(existing.evidenceItemId == itemId && existing.sha256.equals(hash, true))
          existing.id
        }
      }
      val confirmed = requireNotNull(dao.getPhotoByPath(path))
      check(confirmed.evidenceItemId == itemId)
      confirmed.id
    }
  }

  suspend fun discardCapture(file: File): Boolean = database.withTransaction {
    if (dao.getPhotoByPath(file.absolutePath) != null) return@withTransaction false
    check(!file.exists() || file.delete()) { "未能清理拍照文件" }
    true
  }

  suspend fun registerPhoto(itemId: Long, file: File, sha256: String): Long =
    registerPhotos(itemId, listOf(PhotoRegistration(file, sha256))).single()

  suspend fun registerPhotos(itemId: Long, photos: List<PhotoRegistration>): List<Long> =
    database.withTransaction {
      requireNotNull(dao.getEvidenceItem(itemId)) { "取证项不存在" }
      var nextOrder = dao.maxPhotoOrder(itemId) + 1
      photos.map { registration ->
        check(registration.file.isFile && registration.file.length() > 0) { "照片文件未成功保存" }
        dao.insertPhoto(
          PhotoEntity(
            evidenceItemId = itemId,
            path = registration.file.absolutePath,
            createdAt = System.currentTimeMillis(),
            sortOrder = nextOrder++,
            sha256 = registration.sha256,
          ),
        )
      }
    }

  suspend fun deletePhoto(photoId: Long) {
    val path = database.withTransaction {
      val photo = dao.getPhoto(photoId) ?: return@withTransaction null
      check(dao.deletePhoto(photoId) == 1) { "照片不存在" }
      photo.path
    }
    path?.let { deletedPath -> deletePhotoFiles(listOf(deletedPath)) }
  }

  private suspend fun deletePhotoFiles(paths: List<String>): PhotoCleanupResult = withContext(Dispatchers.IO) {
    // Directory names describe the original capture, not the current owner after a move.
    val referenced = if (paths.size == 1) {
      setOfNotNull(dao.getPhotoByPath(paths.single())?.path)
    } else dao.getAllPhotoPaths().toSet()
    var failedFileCount = 0
    paths.distinct().filterNot { it in referenced }.forEach { path ->
      val file = File(path)
      if (file.exists() && !file.delete()) failedFileCount += 1
    }
    PhotoCleanupResult(photoCount = paths.size, failedFileCount = failedFileCount)
  }

  suspend fun previewProjectImport(projectId: Long, archive: ProjectImportArchive, selectedDeviceIds: Set<Long>): ProjectImportPlan =
    database.withTransaction {
      requireNotNull(dao.getProject(projectId)) { "项目不存在" }
      val selected = selectedImportArchive(archive, selectedDeviceIds)
      ProjectImportPlanner.build(projectId, selected, dao.getDevices(projectId))
    }

  suspend fun importProjectPackage(
    archive: ProjectImportArchive,
    reviewedPlan: ProjectImportPlan,
    mode: ProjectImportMode,
    useIncomingConclusions: Set<SourceItemKey>,
    originalsDirectory: File,
    beforeCommit: () -> Unit = {},
  ): ProjectImportResult = projectImportMutex.withLock {
    withContext(Dispatchers.IO) {
      // A private, validated package is re-read before any persistent data is written.
      check(ProjectPackageImporter.read(archive.file) == archive) { "导入文件已变化，请重新选择文件" }
      val selected = selectedImportArchive(archive, reviewedPlan.devices.map { it.sourceDevice.id }.toSet())
      val importDirectory = File(originalsDirectory, "import_${UUID.randomUUID()}")
      val stagedPhotos = mutableMapOf<SourcePhotoKey, List<File>>()
      val photoKeys = reviewedPlan.photosToImport.toSet()
      var committed = false
      try {
        if (reviewedPlan.photosToImport.isNotEmpty()) {
          check(importDirectory.mkdirs()) { "无法创建导入照片目录" }
          ZipFile(archive.file).use { zip ->
            selected.devices.forEach { device -> device.items.forEach { item -> item.photos.forEach { photo ->
              val key = SourcePhotoKey(device.id, item.id, photo.id)
              if (key in photoKeys) {
                // Restoring repeated local references needs one distinct, verified path per row.
                stagedPhotos[key] = List(reviewedPlan.repairs[key]?.size ?: 1) { copyIndex ->
                  val output = File(importDirectory, "${photo.id}_$copyIndex.${photo.extension}")
                  zip.getInputStream(requireNotNull(zip.getEntry(photo.entryName))).use { input ->
                    output.outputStream().use { fileOutput ->
                      val buffered = fileOutput.buffered()
                      input.copyTo(buffered)
                      buffered.flush()
                      fileOutput.fd.sync()
                    }
                  }
                  check(output.length() == photo.fileSize && ProjectPackageImporter.sha256(output) == photo.sha256) {
                    "导入照片校验失败，未修改原有数据"
                  }
                  output.setLastModified(photo.createdAt)
                  output
                }
              }
            } } }
          }
        }
        // Finish the transaction even if the UI is closed during commit. Cleanup must never delete committed photos.
        withContext(NonCancellable) {
          val result = database.withTransaction {
            requireNotNull(dao.getProject(reviewedPlan.projectId)) { "项目不存在" }
            val current = dao.getDevices(reviewedPlan.projectId)
            val plan = ProjectImportPlanner.build(reviewedPlan.projectId, selected, current)
            check(plan == reviewedPlan) { "本机数据已变化，请重新预览后导入" }
            val validConflictKeys = plan.conflicts.map { SourceItemKey(it.sourceDeviceId, it.sourceItemId) }.toSet()
            require(validConflictKeys.containsAll(useIncomingConclusions)) { "结论选择已失效，请重新预览" }
            val localItems = current.flatMap { it.items }.associateBy { it.item.id }
            val destinationDevices = plan.devices.associate { action ->
              action.sourceDevice.id to (action.targetDeviceId ?: dao.insertDevice(DeviceEntity(
                projectId = plan.projectId, name = action.targetName, typeName = action.sourceDevice.typeName,
                createdAt = action.sourceDevice.createdAt, requiresEvidence = action.sourceDevice.requiresEvidence,
              )))
            }
            var addedItems = 0
            var addedPhotos = 0
            var addedNotes = 0
            var updatedConclusions = 0
            val nextItemOrders = destinationDevices.values.associateWith { dao.maxEvidenceItemOrder(it) + 1 }.toMutableMap()
            plan.items.forEach { action ->
              val source = action.sourceItem
              val local = action.targetItemId?.let { localItems.getValue(it) }
              val deviceId = destinationDevices.getValue(action.sourceDeviceId)
              val isNewDevice = plan.devices.single { it.sourceDevice.id == action.sourceDeviceId }.targetDeviceId == null
              val note = appendImportedNote(local?.item?.note.orEmpty(), source.note)
              val useIncoming = mode == ProjectImportMode.COMPLETE && (local == null ||
                local.state.canAcceptIncomingConclusion(source.state,
                  SourceItemKey(action.sourceDeviceId, source.id) in useIncomingConclusions))
              val conclusion = if (useIncoming) source.conclusion else local?.item?.conclusion ?: EvidenceConclusion.COMPLIANT
              val now = System.currentTimeMillis()
              val itemId = action.targetItemId ?: dao.insertEvidenceItem(EvidenceItemEntity(
                deviceId = deviceId, name = action.targetName,
                displayOrder = if (isNewDevice) source.displayOrder else nextItemOrders.getValue(deviceId).also { nextItemOrders[deviceId] = it + 1 },
                isKeyScreenshot = source.isKeyScreenshot, wordOrder = source.wordOrder,
                excludedFromProgress = source.excludedFromProgress, isTemporary = if (isNewDevice) source.isTemporary else true,
                isCompliant = conclusion != EvidenceConclusion.NON_COMPLIANT,
                isNotApplicable = conclusion == EvidenceConclusion.NOT_APPLICABLE,
                note = note, verificationMethod = source.verificationMethod, updatedAt = now,
              )).also { addedItems++ }
              if (note != local?.item?.note.orEmpty()) {
                addedNotes++
                if (local != null) check(dao.updateNote(itemId, note, now) == 1)
              }
              if (local != null && conclusion != local.item.conclusion) {
                check(dao.updateConclusion(itemId, conclusion != EvidenceConclusion.NON_COMPLIANT,
                  conclusion == EvidenceConclusion.NOT_APPLICABLE, now) == 1)
                updatedConclusions++
              }
              var photoOrder = dao.maxPhotoOrder(itemId) + 1
              source.photos.sortedBy { it.sortOrder }.forEach { photo ->
                val key = SourcePhotoKey(action.sourceDeviceId, source.id, photo.id)
                stagedPhotos[key]?.forEachIndexed { index, file ->
                  val broken = plan.repairs[key]?.get(index)
                  if (broken != null) {
                    check(broken.evidenceItemId == itemId)
                    check(dao.restorePhotoPath(broken.id, broken.path, file.absolutePath) == 1)
                  } else {
                    dao.insertPhoto(PhotoEntity(evidenceItemId = itemId, path = file.absolutePath,
                      createdAt = photo.createdAt, sortOrder = photoOrder++, sha256 = photo.sha256))
                    addedPhotos++
                  }
                }
              }
            }
            beforeCommit()
            ProjectImportResult(plan.devices.count { it.targetDeviceId == null }, plan.devices.count { it.targetDeviceId != null },
              addedItems, addedPhotos, plan.duplicatePhotoCount, addedNotes, updatedConclusions, plan.restoredCount)
          }
          committed = true
          result
        }
      } finally {
        if (!committed) withContext(NonCancellable) { importDirectory.deleteRecursively() }
      }
    }
  }

  private fun selectedImportArchive(archive: ProjectImportArchive, ids: Set<Long>): ProjectImportArchive {
    require(ids.isNotEmpty() && archive.devices.map { it.id }.toSet().containsAll(ids)) { "请至少选择一台有效设备" }
    return archive.copy(devices = archive.devices.filter { it.id in ids })
  }

  suspend fun cleanupOrphanedProjectImports(originalsDirectory: File) = projectImportMutex.withLock {
    withContext(Dispatchers.IO) {
      val referenced = database.withTransaction { dao.getAllPhotoPaths().map { File(it).canonicalPath }.toSet() }
      originalsDirectory.listFiles().orEmpty()
        .filter { it.isDirectory && it.name.matches(Regex("import_[0-9a-fA-F-]{36}")) }
        .forEach { directory ->
          directory.walkTopDown().filter { it.isFile && it.canonicalPath !in referenced }.forEach { it.delete() }
          if (directory.walkTopDown().none { it.isFile }) directory.deleteRecursively()
        }
    }
  }

  private fun normalizedEvidenceName(value: String): String =
    Normalizer.normalize(value.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT)

  private fun sameEvidenceName(first: String, second: String): Boolean =
    normalizedEvidenceName(first) == normalizedEvidenceName(second)

  private suspend fun ensureSystemTemplates() {
    SYSTEM_TEMPLATES.forEach { (name, key) -> ensureSystemTemplate(name, key) }
  }

  private suspend fun ensureSystemTemplate(name: String, key: String): DeviceTypeWithItems {
    dao.findSystemDeviceType(key)?.let { return it }
    dao.findDeviceType(name)?.let { existing ->
      check(dao.markSystemTemplate(existing.id, key) == 1) { "初始化“$name”模板失败" }
      return requireNotNull(dao.getDeviceType(existing.id))
    }
    val templateId = dao.insertDeviceType(
      DeviceTypeTemplateEntity(
        name = name,
        createdAt = System.currentTimeMillis(),
        sortOrder = 0,
        isSystemTemplate = true,
        systemKey = key,
      ),
    )
    check(templateId > 0) { "初始化“$name”模板失败" }
    dao.insertTemplateItem(
      TemplateItemEntity(
        templateId = templateId,
        name = OTHER_ITEM_NAME,
        displayOrder = 0,
        isKeyScreenshot = false,
        wordOrder = null,
        excludedFromProgress = true,
      ),
    )
    return requireNotNull(dao.getDeviceType(templateId))
  }

  private data class DefaultItem(val name: String, val isKey: Boolean = false, val wordOrder: Int? = null)

  private data class DefaultTemplateSpec(val name: String, val items: List<DefaultItem>)

  private companion object {
    const val OTHER_ITEM_NAME = "其他"
    const val DEFAULT_TYPE_NAME = "防火墙"
    const val PROJECT_OVERVIEW_TYPE_NAME = "项目整体情况"
    const val PROJECT_OVERVIEW_DEVICE_NAME = "项目整体情况"
    const val PROJECT_OVERVIEW_SYSTEM_KEY = "project_overview"
    const val S3_TEMPLATE_NAME = "S3 附加取证项"
    const val A3_TEMPLATE_NAME = "A3 附加取证项"
    const val S3_SYSTEM_KEY = "supplement_s3"
    const val A3_SYSTEM_KEY = "supplement_a3"
    val SYSTEM_TEMPLATES = linkedMapOf(
      PROJECT_OVERVIEW_TYPE_NAME to PROJECT_OVERVIEW_SYSTEM_KEY,
      S3_TEMPLATE_NAME to S3_SYSTEM_KEY,
      A3_TEMPLATE_NAME to A3_SYSTEM_KEY,
    )

    val DEFAULT_TEMPLATE_SPECS: List<DefaultTemplateSpec> by lazy {
      listOf(DefaultTemplateSpec(DEFAULT_TYPE_NAME, FIREWALL_ITEMS)) + parseTemplateSpecs(DEFAULT_TEMPLATE_TEXT)
    }

    private fun parseTemplateSpecs(text: String): List<DefaultTemplateSpec> =
      text.trim().split(Regex("\\r?\\n\\s*\\r?\\n")).mapNotNull { block ->
        val lines = block.lines().map(String::trim).filter(String::isNotEmpty)
        val templateName = lines.firstOrNull() ?: return@mapNotNull null
        var nextWordOrder = 0
        val items = lines.drop(1).map { line ->
          val isKey = line.endsWith(KEY_MARKER)
          val itemName = if (isKey) line.removeSuffix(KEY_MARKER).trim() else line
          DefaultItem(
            name = itemName,
            isKey = isKey,
            wordOrder = if (isKey) nextWordOrder++ else null,
          )
        } + DefaultItem(OTHER_ITEM_NAME)
        DefaultTemplateSpec(templateName, items)
      }

    private const val KEY_MARKER = "（关键设备截图项）"

    private val DEFAULT_TEMPLATE_TEXT = """
隔离装置
正面照（关键设备截图项）
策略（关键设备截图项）
登录失败锁定
超时退出时间
密码复杂度
密码有效期
日志（关键设备截图项）
日志转发（关键设备截图项）
管理员
时间

纵向加密
正面照（关键设备截图项）
策略（关键设备截图项）
登录失败锁定
超时退出时间
密码复杂度
密码有效期
日志（关键设备截图项）
日志转发（关键设备截图项）
管理员
时间

堡垒机
版本
正面照（关键设备截图项）
接入设备清单（关键设备截图项）
日志（关键设备截图项）
日志转发（关键设备截图项）
密码复杂度
密码有效期
超时退出时间
登录失败锁定
时间
管理员

网络安全管理平台
版本
正面照（关键设备截图项）
接入设备清单（关键设备截图项）
日志（关键设备截图项）
密码复杂度
密码有效期
超时退出时间
登录失败锁定
时间
管理员

应用系统（B/S）
网址
版本及开发厂商全称
管理员账户
日志记录
密码复杂度
密码有效期
登录失败锁定
超时退出时间
剩余信息保护
https加密套件
是否有重要个人信息
存储保密性、完整性

应用系统（C/S）
版本及开发厂商全称
管理员账户
日志记录
密码复杂度
密码有效期
登录失败锁定
超时退出时间
剩余信息保护
是否有重要个人信息
存储保密性、完整性

入侵检测
正面照（关键设备截图项）
策略（关键设备截图项）
规则库版本及更新日期（关键设备截图项）
登录失败锁定
超时退出时间
密码复杂度
密码有效期
日志（关键设备截图项）
日志转发（关键设备截图项）
管理员
时间
snmp
https加密算法

恶意代码终端管理
正面照（关键设备截图项）
规则库版本及更新日期（关键设备截图项）
接入设备清单（关键设备截图项）
登录失败锁定
超时退出
密码复杂度
密码有效期
日志（关键设备截图项）
日志转发（关键设备截图项）
管理员
时间

恶意代码流量采集
正面照（关键设备截图项）
规则库版本及更新日期（关键设备截图项）
登录失败锁定
超时退出
密码复杂度
密码有效期
日志（关键设备截图项）
日志转发（关键设备截图项）
管理员
时间

物理机房
物理位置 共几层位于几层
有没有窗户
电子门禁
视频监控
灭火
温湿度
温湿度越限报警
漏水检测
是否有UPS 电池数量 容量
防静电地板
防静电手环
动环
网线电源线桥架

Linux
设备型号
操作系统版本
IP
密码复杂度
登录失败锁定
密码有效期
超时退出时间
端口
ssh登录地址限制
ssh加密算法
auditd rsyslog是否运行
日志转发 rsyslog.conf
日志流转时间 logrotate.conf
日志留存
用户
时间
防病毒软件

机房（密评）
机房门禁
机房门禁记录
机房监控摄像头
机房监控界面
机房监控记录存储位置（可选）

纵向加密（密评）
设备正面照
登录界面
登录智能密码钥匙
智能密码钥匙的数字证书
隧道配置
策略配置
证书列表
数字证书（RSA）
数字证书（SM2）

反向隔离（密评）
设备正面照
登录界面
登录智能密码钥匙
智能密码钥匙的数字证书
隧道配置
策略配置
证书列表
数字证书（RSA）
数字证书（SM2）
"""

    val FIREWALL_ITEMS = listOf(
      DefaultItem("正面照", isKey = true, wordOrder = 0),
      DefaultItem("版本"),
      DefaultItem("安全策略", isKey = true, wordOrder = 1),
      DefaultItem("地址/地址组", isKey = true, wordOrder = 3),
      DefaultItem("服务/服务组", isKey = true, wordOrder = 2),
      DefaultItem("时间"),
      DefaultItem("管理员"),
      DefaultItem("日志", isKey = true, wordOrder = 4),
      DefaultItem("日志转发", isKey = true, wordOrder = 5),
      DefaultItem("密码复杂度"),
      DefaultItem("密码有效期"),
      DefaultItem("超时时间"),
      DefaultItem("登录失败锁定"),
      DefaultItem("完整性算法"),
      DefaultItem("SNMP"),
      DefaultItem("其他"),
    )
  }
}
