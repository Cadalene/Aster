package com.example.dengbaoevidence.data

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectPackageReaderTest {
  @get:Rule val files = TemporaryFolder()
  private val photoBytes = byteArrayOf(10, 20, 30, 40)
  private val hash get() = ProjectPackageImporter.sha256(files.newFile().apply { writeBytes(photoBytes) })
  private val path = "originals/防火墙/FW/photo.png"
  private fun packageFile(change: (JSONObject, JSONObject, MutableMap<String, ByteArray>) -> Unit = { _, _, _ -> }): File {
    val digest = hash
    val photo = JSONObject().put("id", 3).put("originalPath", path).put("sha256", digest).put("fileSize", photoBytes.size)
      .put("createdAt", 100).put("sortOrder", 0)
    val item = JSONObject().put("id", 2).put("name", "核查项").put("displayOrder", 0).put("isKeyScreenshot", true)
      .put("wordOrder", JSONObject.NULL).put("excludedFromProgress", false).put("isTemporary", false)
      .put("isCompliant", true).put("isNotApplicable", false).put("note", "原备注").put("updatedAt", 100)
      .put("photos", JSONArray().put(photo))
    val device = JSONObject().put("id", 1).put("name", "FW").put("typeName", "防火墙").put("createdAt", 100)
      .put("items", JSONArray().put(item))
    val project = JSONObject().put("id", 8).put("name", "测试项目")
    val data = JSONObject().put("schemaVersion", "1.2").put("project", project).put("exportedAt", 200)
      .put("devices", JSONArray().put(device))
    val manifest = JSONObject().put("format", "dengbao-evidence-project").put("formatVersion", "1.2")
      .put("project", JSONObject(project.toString())).put("summary", JSONObject().put("deviceCount", 1).put("itemCount", 1).put("photoCount", 1))
      .put("photos", JSONArray().put(JSONObject(photo.toString())))
    val entries = mutableMapOf("index.html" to "<html></html>".toByteArray(), path to photoBytes.copyOf())
    change(data, manifest, entries)
    entries["data.js"] = "window.EVIDENCE_EXPORT = $data;".toByteArray()
    entries["manifest.json"] = manifest.toString().toByteArray()
    return files.newFile().also { file -> ZipOutputStream(file.outputStream()).use { zip -> entries.forEach { (name, bytes) ->
      zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
    } } }
  }
  private fun photo(data: JSONObject) = data.getJSONArray("devices").getJSONObject(0).getJSONArray("items").getJSONObject(0).getJSONArray("photos").getJSONObject(0)

  @Test fun readsValidCurrentPackageWithoutChangingItsBytesAndSupportsOptionalLegacyFields() {
    val file = packageFile()
    val original = file.readBytes()
    val archive = ProjectPackageImporter.read(file)
    assertEquals("测试项目", archive.projectName)
    assertEquals(1, archive.devices.size)
    assertTrue(archive.devices.single().requiresEvidence)
    assertEquals("", archive.devices.single().items.single().verificationMethod)
    assertEquals("原备注", archive.devices.single().items.single().note)
    assertEquals(hash, archive.devices.single().items.single().photos.single().sha256)
    assertArrayEquals(original, file.readBytes())
  }

  @Test fun rejectsMissingCorruptAndUnlistedOriginals() {
    val missing = packageFile { _, _, entries -> entries.remove(path) }
    val corrupt = packageFile { _, _, entries -> entries[path] = byteArrayOf(1, 2, 3, 4) }
    val unlisted = packageFile { _, _, entries -> entries["originals/extra.png"] = photoBytes }
    listOf(missing, corrupt, unlisted).forEach { assertTrue(runCatching { ProjectPackageImporter.read(it) }.isFailure) }
  }

  @Test fun rejectsDataManifestMismatchAndInvalidCountsAndUnsupportedVersion() {
    val hashMismatch = packageFile { data, _, _ -> photo(data).put("sha256", "0".repeat(64)) }
    val manifestMismatch = packageFile { _, manifest, _ -> manifest.getJSONArray("photos").getJSONObject(0).put("fileSize", 9) }
    val countMismatch = packageFile { _, manifest, _ -> manifest.getJSONObject("summary").put("itemCount", 20) }
    val projectMismatch = packageFile { _, manifest, _ -> manifest.getJSONObject("project").put("name", "另一个项目") }
    val version = packageFile { _, manifest, _ -> manifest.put("formatVersion", "999") }
    listOf(hashMismatch, manifestMismatch, countMismatch, projectMismatch, version).forEach {
      assertTrue(runCatching { ProjectPackageImporter.read(it) }.isFailure)
    }
  }

  @Test fun rejectsTraversalDuplicateRecordIdsAndBackupInsteadOfProjectPackage() {
    val traversal = packageFile { _, _, entries -> entries["../overwrite"] = photoBytes }
    val backslash = packageFile { _, _, entries -> entries["originals\\bad.png"] = photoBytes }
    val duplicate = packageFile { data, _, _ -> val devices = data.getJSONArray("devices"); devices.put(JSONObject(devices.getJSONObject(0).toString())) }
    val backup = files.newFile().also { file -> ZipOutputStream(file.outputStream()).use { zip ->
      zip.putNextEntry(ZipEntry("项目/浏览包.zip")); zip.write(byteArrayOf(1)); zip.closeEntry()
    } }
    listOf(traversal, backslash, duplicate, backup).forEach { assertTrue(runCatching { ProjectPackageImporter.read(it) }.isFailure) }
  }

  @Test fun validatesCrcEvenForUnusedPreviewFiles() {
    val file = packageFile { _, _, entries -> entries["preview.txt"] = "UNIQUE_PREVIEW_PAYLOAD".toByteArray() }
    // Rewrite as STORED entries, then corrupt the unused preview without updating its CRC.
    val stored = files.newFile()
    java.util.zip.ZipFile(file).use { input -> ZipOutputStream(stored.outputStream()).use { output ->
      input.entries().asSequence().forEach { entry ->
        val bytes = input.getInputStream(entry).use { it.readBytes() }
        output.putNextEntry(ZipEntry(entry.name).apply { method = ZipEntry.STORED; size = bytes.size.toLong(); compressedSize = size
          crc = java.util.zip.CRC32().apply { update(bytes) }.value })
        output.write(bytes); output.closeEntry()
      }
    } }
    val bytes = stored.readBytes()
    val needle = "UNIQUE_PREVIEW_PAYLOAD".toByteArray()
    val offset = bytes.indices.first { index -> index + needle.size <= bytes.size && bytes.copyOfRange(index, index + needle.size).contentEquals(needle) }
    bytes[offset] = 0
    stored.writeBytes(bytes)
    assertTrue(runCatching { ProjectPackageImporter.read(stored) }.isFailure)
  }
}
