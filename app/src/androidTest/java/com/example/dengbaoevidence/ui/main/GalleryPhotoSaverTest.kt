package com.example.dengbaoevidence.ui.main

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class GalleryPhotoSaverTest {
  @Test
  fun galleryCopyUsesSaveTimeWhileOriginalBytesDatesAndImagePixelsStayIntact() = runBlocking {
    // Android 10+ lets the app inspect its own gallery entries without storage permission.
    assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
    val context = ApplicationProvider.getApplicationContext<Context>()
    val source = File(context.cacheDir, "gallery_date_${System.nanoTime()}.jpg")
    var destination: Uri? = null
    try {
      val bitmap = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
      bitmap.eraseColor(Color.BLUE)
      source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
      bitmap.recycle()
      ExifInterface(source).apply {
        setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2020:01:02 03:04:05")
        setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
        saveAttributes()
      }
      assertTrue(source.setLastModified(1_577_934_245_000L))
      val originalBytes = source.readBytes()
      val originalModified = source.lastModified()
      val before = System.currentTimeMillis()
      val saved = savePhotoToGallery(context, source)
      destination = saved
      val after = System.currentTimeMillis()
      context.contentResolver.query(saved, arrayOf(
        MediaStore.Images.Media.DATE_TAKEN,
        MediaStore.Images.Media.DATE_MODIFIED,
        MediaStore.Images.Media.IS_PENDING,
      ), null, null, null)!!.use { cursor ->
        assertTrue(cursor.moveToFirst())
        assertTrue(cursor.getLong(0) in before..after)
        assertTrue(cursor.getLong(1) in (before / 1000)..(after / 1000))
        assertEquals(0, cursor.getInt(2))
      }
      context.contentResolver.openInputStream(saved)!!.use { input ->
        val exif = ExifInterface(input)
        assertTrue(requireNotNull(exif.dateTimeOriginal) in before..after)
        assertEquals(ExifInterface.ORIENTATION_ROTATE_90, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
      }
      val originalBitmap = requireNotNull(BitmapFactory.decodeFile(source.path))
      val savedBitmap = context.contentResolver.openInputStream(saved)!!.use { requireNotNull(BitmapFactory.decodeStream(it)) }
      try { assertTrue(originalBitmap.sameAs(savedBitmap)) }
      finally { originalBitmap.recycle(); savedBitmap.recycle() }
      assertArrayEquals(originalBytes, source.readBytes())
      assertEquals(originalModified, source.lastModified())
      assertEquals("2020:01:02 03:04:05", ExifInterface(source).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))

      val missing = File(context.cacheDir, "missing_${System.nanoTime()}.jpg")
      assertTrue(runCatching { savePhotoToGallery(context, missing) }.isFailure)
      context.contentResolver.openInputStream(saved)!!.use { assertTrue(it.read() >= 0) }
      assertArrayEquals(originalBytes, source.readBytes())
    } finally {
      destination?.let { context.contentResolver.delete(it, null, null) }
      source.delete()
    }
  }
}
