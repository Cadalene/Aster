package com.example.dengbaoevidence.data

import java.io.File
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipFile
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import org.json.JSONObject

data class ProjectImportPhoto(
  val id: Long,
  val entryName: String,
  val sha256: String,
  val fileSize: Long,
  val createdAt: Long,
  val sortOrder: Int,
  val extension: String,
)

data class ProjectImportItem(
  val id: Long,
  val name: String,
  val displayOrder: Int,
  val isKeyScreenshot: Boolean,
  val wordOrder: Int?,
  val excludedFromProgress: Boolean,
  val isTemporary: Boolean,
  val isCompliant: Boolean,
  val isNotApplicable: Boolean,
  val note: String,
  val verificationMethod: String,
  val updatedAt: Long,
  val photos: List<ProjectImportPhoto>,
) {
  val state get() = EvidenceState(conclusion, note, photos.size, isKeyScreenshot)
  val conclusion: EvidenceConclusion
    get() = when {
      isNotApplicable -> EvidenceConclusion.NOT_APPLICABLE
      isCompliant -> EvidenceConclusion.COMPLIANT
      else -> EvidenceConclusion.NON_COMPLIANT
    }
}

data class ProjectImportDevice(
  val id: Long,
  val name: String,
  val typeName: String,
  val createdAt: Long,
  val requiresEvidence: Boolean,
  val items: List<ProjectImportItem>,
)

data class ProjectImportArchive(
  val file: File,
  val projectId: Long,
  val projectName: String,
  val exportedAt: Long,
  val devices: List<ProjectImportDevice>,
)

data class ProjectImportDeviceAction(
  val sourceDevice: ProjectImportDevice,
  val targetDeviceId: Long?,
  val targetName: String,
  val renamedToAvoidDuplicate: Boolean,
)

data class ProjectImportItemAction(
  val sourceDeviceId: Long,
  val sourceItem: ProjectImportItem,
  val targetItemId: Long?,
  val targetName: String,
  val renamedToAvoidDuplicate: Boolean,
)

data class ProjectImportConclusionConflict(
  val sourceDeviceId: Long,
  val sourceItemId: Long,
  val deviceName: String,
  val itemName: String,
  val local: EvidenceConclusion,
  val incoming: EvidenceConclusion,
)

data class ProjectImportPlan(
  val projectId: Long,
  val devices: List<ProjectImportDeviceAction>,
  val items: List<ProjectImportItemAction>,
  val conflicts: List<ProjectImportConclusionConflict>,
  val photosToImport: List<SourcePhotoKey>,
  val duplicatePhotoCount: Int,
  val localSnapshot: List<DeviceWithItems>,
  val repairs: Map<SourcePhotoKey, List<PhotoEntity>> = emptyMap(),
) {
  val restoredCount get() = repairs.values.sumOf { it.size }
}

data class SourceItemKey(val deviceId: Long, val itemId: Long)

data class SourcePhotoKey(val deviceId: Long, val itemId: Long, val photoId: Long)

object ProjectImportPlanner {
  fun build(projectId: Long, archive: ProjectImportArchive, localDevices: List<DeviceWithItems>): ProjectImportPlan {
    val usedDeviceNames = localDevices.mapTo(mutableSetOf()) { normalizedProjectImportName(it.device.name) }
    val incomingDeviceCounts = archive.devices.groupingBy { normalizedProjectImportName(it.name) }.eachCount()
    val seenIncomingDeviceNames = mutableSetOf<String>()
    val deviceActions = mutableListOf<ProjectImportDeviceAction>()
    val itemActions = mutableListOf<ProjectImportItemAction>()
    val conflicts = mutableListOf<ProjectImportConclusionConflict>()
    val photoKeys = mutableListOf<SourcePhotoKey>()
    val repairs = mutableMapOf<SourcePhotoKey, List<PhotoEntity>>()
    var duplicatePhotos = 0

    archive.devices.forEach { incomingDevice ->
      val normalizedName = normalizedProjectImportName(incomingDevice.name)
      val normalizedType = normalizedProjectImportName(incomingDevice.typeName)
      val firstIncomingWithName = seenIncomingDeviceNames.add(normalizedName)
      val matchingDevices = localDevices.filter {
        normalizedProjectImportName(it.device.name) == normalizedName &&
          normalizedProjectImportName(it.device.typeName) == normalizedType
      }
      val canMerge = firstIncomingWithName && incomingDeviceCounts.getValue(normalizedName) == 1 && matchingDevices.size == 1
      val targetDeviceId = if (canMerge) matchingDevices.single().device.id else null
      val targetName = if (targetDeviceId != null) matchingDevices.single().device.name else uniqueImportName(incomingDevice.name, usedDeviceNames)
      val renamedDevice = targetDeviceId == null && normalizedProjectImportName(targetName) != normalizedName
      if (targetDeviceId == null) usedDeviceNames += normalizedProjectImportName(targetName)
      deviceActions += ProjectImportDeviceAction(incomingDevice, targetDeviceId, targetName, renamedDevice)

      val target = matchingDevices.singleOrNull()?.takeIf { it.device.id == targetDeviceId }
      val usedItemNames = target?.items?.mapTo(mutableSetOf()) { normalizedProjectImportName(it.item.name) } ?: mutableSetOf()
      val sourceItemNameCounts = incomingDevice.items.groupingBy { normalizedProjectImportName(it.name) }.eachCount()
      val seenSourceItemNames = mutableSetOf<String>()
      val usedLocalItemIds = mutableSetOf<Long>()

      incomingDevice.items.sortedBy { it.displayOrder }.forEach { incomingItem ->
        val itemName = normalizedProjectImportName(incomingItem.name)
        val firstSourceItemWithName = seenSourceItemNames.add(itemName)
        val localMatches = target?.items.orEmpty().filter { normalizedProjectImportName(it.item.name) == itemName }
        val localMatch = localMatches.singleOrNull()?.takeIf {
          firstSourceItemWithName && sourceItemNameCounts.getValue(itemName) == 1 && usedLocalItemIds.add(it.item.id)
        }
        val targetItemId = localMatch?.item?.id
        val destinationItemName = localMatch?.item?.name ?: uniqueImportName(incomingItem.name, usedItemNames)
        val renamedItem = targetItemId == null && normalizedProjectImportName(destinationItemName) != itemName
        if (targetItemId == null) usedItemNames += normalizedProjectImportName(destinationItemName)
        itemActions += ProjectImportItemAction(incomingDevice.id, incomingItem, targetItemId, destinationItemName, renamedItem)

        if (localMatch != null && localMatch.state.conflictsWith(incomingItem.state)) {
          conflicts += ProjectImportConclusionConflict(
            incomingDevice.id, incomingItem.id, target!!.device.name, localMatch.item.name,
            localMatch.item.conclusion, incomingItem.conclusion,
          )
        }
        // Recheck only matching originals. A stale database hash must not hide a recoverable file.
        val localByHash = localMatch?.photos.orEmpty().groupBy { photo ->
          photo.sha256.trim().lowercase(Locale.ROOT).ifBlank {
            val file = File(photo.path)
            if (file.isFile && file.length() > 0) ProjectPackageImporter.sha256(file) else ""
          }
        }
        val seenHashes = mutableSetOf<String>()
        incomingItem.photos.sortedBy { it.sortOrder }.forEach photoLoop@ { photo ->
          if (!seenHashes.add(photo.sha256)) {
            duplicatePhotos++
            return@photoLoop
          }
          val key = SourcePhotoKey(incomingDevice.id, incomingItem.id, photo.id)
          val matches = localByHash[photo.sha256].orEmpty()
          val broken = matches.filter {
            val file = File(it.path)
            !file.isFile || file.length() != photo.fileSize ||
              ProjectPackageImporter.sha256(file) != photo.sha256
          }
          when {
            broken.isNotEmpty() -> { repairs[key] = broken; photoKeys += key }
            matches.isNotEmpty() -> duplicatePhotos++
            else -> photoKeys += key
          }
        }
      }
    }
    return ProjectImportPlan(projectId, deviceActions, itemActions, conflicts, photoKeys, duplicatePhotos, localDevices, repairs)
  }

  private fun uniqueImportName(base: String, used: Set<String>): String {
    if (normalizedProjectImportName(base) !in used) return base
    var index = 1
    while (true) {
      val suffix = if (index == 1) "（导入）" else "（导入$index）"
      val candidate = "$base$suffix"
      if (normalizedProjectImportName(candidate) !in used) return candidate
      index++
    }
  }
}

enum class ProjectImportMode { COMPLETE, PHOTOS_AND_NOTES }

data class ProjectImportResult(
  val devicesAdded: Int,
  val devicesMerged: Int,
  val itemsAdded: Int,
  val photosAdded: Int,
  val duplicatePhotosSkipped: Int,
  val notesAdded: Int,
  val conclusionsUpdated: Int,
  val photosRestored: Int = 0,
)

object ProjectPackageImporter {
  private const val MAX_ENTRIES = 100_000
  private const val MAX_TOTAL_SIZE = 8L * 1024 * 1024 * 1024
  private const val MAX_JSON_SIZE = 64L * 1024 * 1024
  private const val DATA_PREFIX = "window.EVIDENCE_EXPORT = "

  fun read(file: File): ProjectImportArchive {
    require(file.isFile && file.length() > 0L) { "项目浏览包为空" }
    ZipFile(file).use { zip ->
      require(zip.size() <= MAX_ENTRIES) { "项目浏览包中的文件数量过多" }
      val entries = zip.entries().asSequence().toList()
      require(entries.map { it.name }.distinct().size == entries.size) { "项目浏览包含有重名文件" }
      var totalSize = 0L
      entries.forEach { entry ->
        require(isSafeEntryName(entry.name.removeSuffix("/"))) { "项目浏览包包含无效路径" }
        require(entry.size >= 0L && entry.size <= MAX_TOTAL_SIZE) { "项目浏览包中的文件大小无效" }
        totalSize = Math.addExact(totalSize, entry.size)
        require(totalSize <= MAX_TOTAL_SIZE) { "项目浏览包解压后过大" }
      }
      // Validate actual decompressed bytes and CRCs, including preview files, before accepting the package.
      val originalHashes = mutableMapOf<String, String>()
      entries.filterNot { it.isDirectory }.forEach { entry ->
        val digest = if (entry.name.startsWith("originals/")) MessageDigest.getInstance("SHA-256") else null
        verifyEntry(zip, entry) { bytes, count -> digest?.update(bytes, 0, count) }
        if (digest != null) originalHashes[entry.name] = digest.digest().joinToString("") { "%02x".format(it) }
      }
      val dataEntry = requireNotNull(zip.getEntry("data.js")) { "项目浏览包缺少数据文件" }
      val manifestEntry = requireNotNull(zip.getEntry("manifest.json")) { "项目浏览包缺少完整性清单" }
      require(dataEntry.size <= MAX_JSON_SIZE && manifestEntry.size <= MAX_JSON_SIZE) { "项目浏览包清单过大" }
      requireNotNull(zip.getEntry("index.html")) { "项目浏览包缺少索引页面" }

      val manifest = JSONObject(zip.getInputStream(manifestEntry).bufferedReader(Charsets.UTF_8).use { it.readText() })
      require(manifest.getString("format") == "dengbao-evidence-project") { "文件不是 Aster 项目浏览包" }
      require(manifest.getString("formatVersion") == "1.2") { "不支持此项目浏览包版本" }
      val dataText = zip.getInputStream(dataEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
      require(dataText.startsWith(DATA_PREFIX)) { "项目浏览包数据格式无效" }
      val data = JSONObject(dataText.removePrefix(DATA_PREFIX).trim().removeSuffix(";"))
      require(data.getString("schemaVersion") == manifest.getString("formatVersion")) { "项目浏览包版本信息不一致" }
      val project = data.getJSONObject("project")
      val deviceArray = data.getJSONArray("devices")
      val deviceIds = mutableSetOf<Long>()
      val itemIds = mutableSetOf<Long>()
      val photoIds = mutableSetOf<Long>()
      val referencedEntries = mutableSetOf<String>()
      val devices = (0 until deviceArray.length()).map { deviceIndex ->
        val sourceDevice = deviceArray.getJSONObject(deviceIndex)
        val id = sourceDevice.getLong("id")
        require(id > 0 && deviceIds.add(id)) { "项目浏览包含有重复设备记录" }
        val itemArray = sourceDevice.getJSONArray("items")
        val items = (0 until itemArray.length()).map { itemIndex ->
          val sourceItem = itemArray.getJSONObject(itemIndex)
          val itemId = sourceItem.getLong("id")
          require(itemId > 0 && itemIds.add(itemId)) { "项目浏览包含有重复取证项记录" }
          val photoArray = sourceItem.getJSONArray("photos")
          val photos = (0 until photoArray.length()).map { photoIndex ->
            val sourcePhoto = photoArray.getJSONObject(photoIndex)
            val photoId = sourcePhoto.getLong("id")
            require(photoId > 0 && photoIds.add(photoId)) { "项目浏览包含有重复照片记录" }
            val path = sourcePhoto.getString("originalPath")
            require(path.startsWith("originals/") && isSafeEntryName(path)) { "项目浏览包照片路径无效" }
            require(referencedEntries.add(path)) { "项目浏览包重复引用了照片文件" }
            val entry = requireNotNull(zip.getEntry(path)) { "项目浏览包缺少原始照片" }
            val expectedSize = sourcePhoto.getLong("fileSize")
            require(entry.size == expectedSize && expectedSize > 0) { "项目浏览包照片大小与清单不符" }
            val expectedHash = sourcePhoto.getString("sha256").lowercase(Locale.ROOT)
            require(expectedHash.matches(Regex("[0-9a-f]{64}"))) { "项目浏览包照片校验值无效" }
            val actualHash = originalHashes.getValue(entry.name)
            require(actualHash == expectedHash) { "项目浏览包照片校验失败" }
            ProjectImportPhoto(
              id = photoId,
              entryName = path,
              sha256 = expectedHash,
              fileSize = expectedSize,
              createdAt = sourcePhoto.getLong("createdAt"),
              sortOrder = sourcePhoto.getInt("sortOrder"),
              extension = path.substringAfterLast('.', "bin").lowercase(Locale.ROOT)
                .filter(Char::isLetterOrDigit).take(10).ifBlank { "bin" },
            )
          }
          ProjectImportItem(
            id = itemId,
            name = normalizedLabel(sourceItem.getString("name"), "取证项"),
            displayOrder = sourceItem.getInt("displayOrder").coerceAtLeast(0),
            isKeyScreenshot = sourceItem.getBoolean("isKeyScreenshot"),
            wordOrder = sourceItem.opt("wordOrder")?.takeUnless { it == JSONObject.NULL }?.let { (it as Number).toInt() },
            excludedFromProgress = sourceItem.getBoolean("excludedFromProgress"),
            isTemporary = sourceItem.getBoolean("isTemporary"),
            isCompliant = sourceItem.getBoolean("isCompliant"),
            isNotApplicable = sourceItem.getBoolean("isNotApplicable"),
            note = sourceItem.optString("note", ""),
            verificationMethod = sourceItem.optString("verificationMethod", ""),
            updatedAt = sourceItem.getLong("updatedAt"),
            photos = photos,
          )
        }
        ProjectImportDevice(
          id = id,
          name = normalizedLabel(sourceDevice.getString("name"), "设备"),
          typeName = normalizedLabel(sourceDevice.getString("typeName"), "未分类设备"),
          createdAt = sourceDevice.getLong("createdAt"),
          requiresEvidence = sourceDevice.optBoolean("requiresEvidence", true),
          items = items.sortedBy { it.displayOrder },
        )
      }
      val manifestProject = manifest.getJSONObject("project")
      require(manifestProject.getLong("id") == project.getLong("id") && manifestProject.getString("name") == project.getString("name")) {
        "项目浏览包项目信息与清单不符"
      }
      val manifestPhotos = manifest.getJSONArray("photos")
      val dataPhotos = devices.flatMap { it.items }.flatMap { it.photos }.associateBy { it.id }
      require(manifestPhotos.length() == dataPhotos.size) { "项目浏览包照片清单不完整" }
      val manifestIds = mutableSetOf<Long>()
      repeat(manifestPhotos.length()) { index ->
        val record = manifestPhotos.getJSONObject(index)
        val id = record.getLong("id")
        val photo = requireNotNull(dataPhotos[id]) { "项目浏览包照片清单不一致" }
        require(manifestIds.add(id) && record.getString("originalPath") == photo.entryName &&
          record.getLong("fileSize") == photo.fileSize && record.getString("sha256").equals(photo.sha256, true)) {
          "项目浏览包照片信息与清单不符"
        }
      }
      val allOriginals = entries.asSequence().filter { !it.isDirectory && it.name.startsWith("originals/") }.map { it.name }.toSet()
      require(allOriginals == referencedEntries) { "项目浏览包原始照片清单不完整" }
      val summary = manifest.getJSONObject("summary")
      require(summary.getInt("deviceCount") == devices.size) { "项目浏览包设备数量与清单不符" }
      require(summary.getInt("itemCount") == devices.sumOf { it.items.size }) { "项目浏览包取证项数量与清单不符" }
      require(summary.getInt("photoCount") == photoIds.size) { "项目浏览包照片数量与清单不符" }
      return ProjectImportArchive(
        file = file,
        projectId = project.getLong("id"),
        projectName = normalizedLabel(project.getString("name"), "未命名项目"),
        exportedAt = data.getLong("exportedAt"),
        devices = devices.sortedWith(compareBy<ProjectImportDevice> { it.typeName }.thenBy { it.name }.thenBy { it.id }),
      )
    }
  }

  private fun verifyEntry(zip: ZipFile, entry: ZipEntry, consume: (ByteArray, Int) -> Unit) {
    var count = 0L
    val crc = CRC32()
    zip.getInputStream(entry).buffered().use { input ->
      val buffer = ByteArray(64 * 1024)
      while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        count += read
        require(count <= entry.size) { "项目浏览包文件大小异常" }
        crc.update(buffer, 0, read)
        consume(buffer, read)
      }
    }
    require(count == entry.size && crc.value == entry.crc) { "项目浏览包文件损坏或校验失败" }
  }

  internal fun sha256(file: File): String = file.inputStream().buffered().use(::sha256)

  private fun sha256(input: java.io.InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
      val count = input.read(buffer)
      if (count < 0) break
      digest.update(buffer, 0, count)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }

  private fun normalizedLabel(value: String, fallback: String): String = value.trim().ifBlank { fallback }

  private fun isSafeEntryName(name: String): Boolean = name.isNotBlank() &&
    !name.startsWith('/') && !name.contains('\\') && !name.contains('\u0000') &&
    name.split('/').none { it == ".." || it == "." || it.isBlank() }
}

internal fun normalizedProjectImportName(value: String): String =
  Normalizer.normalize(value.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT)

internal fun appendImportedNote(existing: String, incoming: String): String {
  if (incoming.isBlank()) return existing
  if (existing.isBlank()) return incoming
  val normalizedExisting = existing.replace("\r\n", "\n").trim()
  val normalizedIncoming = incoming.replace("\r\n", "\n").trim()
  if (normalizedExisting == normalizedIncoming || normalizedExisting.contains("\n\n$normalizedIncoming\n\n") ||
    normalizedExisting.startsWith("$normalizedIncoming\n\n") || normalizedExisting.endsWith("\n\n$normalizedIncoming")) return existing
  return "${existing.trimEnd()}\n\n${incoming.trimStart()}"
}
