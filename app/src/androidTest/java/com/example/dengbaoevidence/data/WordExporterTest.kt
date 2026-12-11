package com.example.dengbaoevidence.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordExporterTest {
  @Test
  fun usesBlackFangSongAndRequestedHeadingSizes() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val testDirectory = File(context.cacheDir, "word_style_test_${System.nanoTime()}").apply { mkdirs() }
    try {
      val source = File(testDirectory, "source.png")
      Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888).also { bitmap ->
        bitmap.eraseColor(Color.WHITE)
        source.outputStream().use { output -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) }
        bitmap.recycle()
      }
      val data = ProjectExportData(
        project = ProjectEntity(id = 1, name = "项目", createdAt = 1_700_000_000_000),
        devices = listOf(
          DeviceWithItems(
            device = DeviceEntity(id = 2, projectId = 1, name = "防火墙01", typeName = "防火墙", createdAt = 1_700_000_001_000),
            items = listOf(
              EvidenceItemWithPhotos(
                item = EvidenceItemEntity(
                  id = 3,
                  deviceId = 2,
                  name = "安全策略",
                  displayOrder = 0,
                  isKeyScreenshot = true,
                  wordOrder = 0,
                  excludedFromProgress = false,
                  isTemporary = false,
                  updatedAt = 1_700_000_002_000,
                ),
                photos = listOf(
                  PhotoEntity(
                    id = 4,
                    evidenceItemId = 3,
                    path = source.absolutePath,
                    createdAt = 1_700_000_003_000,
                    sortOrder = 0,
                    sha256 = "",
                  ),
                ),
              ),
            ),
          ),
        ),
      )
      val destination = File(testDirectory, "项目_关键设备截图.docx")

      val summary = WordExporter.export(context, data, destination)

      assertEquals(1, summary.photoCount)
      ZipFile(destination).use { zip ->
        val styles = zip.getInputStream(requireNotNull(zip.getEntry("word/styles.xml")))
          .bufferedReader(Charsets.UTF_8).use { it.readText() }
        assertHeadingStyle(styles, "Heading1", "44")
        assertHeadingStyle(styles, "Heading2", "36")
        assertHeadingStyle(styles, "Heading3", "32")
      }
    } finally {
      testDirectory.deleteRecursively()
    }
  }

  @Test
  fun compressesOnlyLargeImagesAndKeepsOriginalFiles() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val directory = File(context.cacheDir, "word_compression_${System.nanoTime()}").apply { mkdirs() }
    try {
      val small = File(directory, "small.png")
      val large = File(directory, "large.png")
      for ((file, width) in listOf(small to 200, large to 3200)) {
        val bitmap = Bitmap.createBitmap(width, 1200, Bitmap.Config.ARGB_8888)
        try {
          bitmap.eraseColor(Color.WHITE)
          file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
          bitmap.recycle()
        }
      }
      val photos = listOf(small, large).mapIndexed { index, file ->
        PhotoEntity(id = index + 1L, evidenceItemId = 1L, path = file.absolutePath, createdAt = 1, sortOrder = index, sha256 = "")
      }
      val evidence = EvidenceItemEntity(
        id = 1, deviceId = 1, name = "关键截图", displayOrder = 0,
        isKeyScreenshot = true, wordOrder = 0, excludedFromProgress = false, isTemporary = false, updatedAt = 1,
      )
      val device = DeviceEntity(id = 1, projectId = 1, name = "设备", typeName = "交换机", createdAt = 1)
      val data = ProjectExportData(ProjectEntity(1, "测试项目", 1), listOf(DeviceWithItems(device, listOf(EvidenceItemWithPhotos(evidence, photos)))))
      val normal = File(directory, "normal.docx")
      val compressed = File(directory, "compressed.docx")
      val smallBytes = small.readBytes()
      val largeBytes = large.readBytes()
      assertEquals(2, WordExporter.export(context, data, normal).photoCount)
      assertEquals(2, WordExporter.export(context, data, compressed, compressImages = true).photoCount)
      ZipFile(normal).use { original ->
        assertArrayEquals(largeBytes, original.getInputStream(original.getEntry("word/media/image2.png")).use { it.readBytes() })
      }
      ZipFile(compressed).use { result ->
        assertArrayEquals(smallBytes, result.getInputStream(result.getEntry("word/media/image1.png")).use { it.readBytes() })
        val entry = result.getEntry("word/media/image2.png")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        result.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }
        assertTrue(maxOf(bounds.outWidth, bounds.outHeight) in 1..2400)
        assertTrue(entry.size < largeBytes.size)
      }
      assertArrayEquals(smallBytes, small.readBytes())
      assertArrayEquals(largeBytes, large.readBytes())
    } finally {
      directory.deleteRecursively()
    }
  }

  private fun assertHeadingStyle(styles: String, styleId: String, size: String) {
    val block = styles.substringAfter("styleId=\"$styleId\"").substringBefore("</w:style>")
    assertTrue(block.contains("仿宋"))
    assertTrue(block.contains("w:color w:val=\"000000\""))
    assertTrue(block.contains("w:sz w:val=\"$size\""))
    assertTrue(block.contains("w:szCs w:val=\"$size\""))
  }
}
