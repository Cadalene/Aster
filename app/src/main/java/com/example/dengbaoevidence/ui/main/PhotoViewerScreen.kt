package com.example.dengbaoevidence.ui.main

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import com.example.dengbaoevidence.theme.LocalSpacing
import com.example.dengbaoevidence.theme.tabular
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PhotoViewerScreen(
  itemId: Long,
  initialIndex: Int,
  viewModel: EvidenceViewModel,
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val evidence by viewModel.observeEvidenceItem(itemId).collectAsStateWithLifecycle(initialValue = null)
  val photos = remember(evidence?.photos) { evidence?.orderedPhotos.orEmpty() }
  var selectedIndex by rememberSaveable(itemId) { mutableIntStateOf(initialIndex) }
  val safeIndex = selectedIndex.coerceIn(0, (photos.size - 1).coerceAtLeast(0))
  val photo = photos.getOrNull(safeIndex)
  var scale by remember { mutableFloatStateOf(1f) }
  var offsetX by remember { mutableFloatStateOf(0f) }
  var offsetY by remember { mutableFloatStateOf(0f) }
  var viewportWidth by remember { mutableIntStateOf(0) }
  var viewportHeight by remember { mutableIntStateOf(0) }
  var pendingDownloadPath by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
  var isDownloading by remember { mutableStateOf(false) }
  var isDeleting by remember { mutableStateOf(false) }
  var showDeleteConfirmation by rememberSaveable(itemId) { mutableStateOf(false) }
  val coroutineScope = rememberCoroutineScope()

  fun downloadPhoto(path: String) {
    if (isDownloading) return
    isDownloading = true
    coroutineScope.launch {
      val message = runCatching {
        savePhotoToGallery(context, File(path))
        "已保存到相册"
      }.getOrElse { "保存失败：${it.message ?: "请重试"}" }
      isDownloading = false
      Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
  }

  val storagePermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    val path = pendingDownloadPath
    pendingDownloadPath = null
    if (granted && path != null) {
      downloadPhoto(path)
    } else if (path != null) {
      Toast.makeText(context, "没有相册写入权限", Toast.LENGTH_SHORT).show()
    }
  }
  val transformState = rememberTransformableState { zoomChange, panChange, _ ->
    val updatedScale = (scale * zoomChange).coerceIn(1f, 5f)
    scale = updatedScale
    if (updatedScale > 1f) {
      val maxX = viewportWidth * (updatedScale - 1f) / 2f
      val maxY = viewportHeight * (updatedScale - 1f) / 2f
      offsetX = (offsetX + panChange.x).coerceIn(-maxX, maxX)
      offsetY = (offsetY + panChange.y).coerceIn(-maxY, maxY)
    } else {
      offsetX = 0f
      offsetY = 0f
    }
  }

  LaunchedEffect(photo?.id) {
    scale = 1f
    offsetX = 0f
    offsetY = 0f
  }
  BackHandler(onBack = onBack)

  fun deleteCurrentPhoto() {
    val photoToDelete = photo ?: return
    isDeleting = true
    showDeleteConfirmation = false
    viewModel.deletePhoto(photoToDelete.id) { deleted ->
      isDeleting = false
      if (deleted) {
        if (photos.size <= 1) {
          onBack()
        } else if (safeIndex == photos.lastIndex) {
          selectedIndex = safeIndex - 1
        }
      }
    }
  }

  val spacing = LocalSpacing.current
  val swipeThreshold = with(LocalDensity.current) { 56.dp.toPx() }
  val glassShape = RoundedCornerShape(22.dp)
  val glassColor = Color(0xFF1E202C).copy(alpha = 0.42f)
  val glassBorder = Color.White.copy(alpha = 0.14f)

  Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
    if (photo != null) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val background = remember(context, photo.path) {
          ImageRequest.Builder(context).data(File(photo.path)).size(256).build()
        }
        AsyncImage(
          model = background,
          contentDescription = null,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize().blur(40.dp),
          alpha = 0.55f,
        )
      }
      AsyncImage(
        model = ImageRequest.Builder(context)
          .data(File(photo.path))
          .size(Size.ORIGINAL)
          .build(),
        contentDescription = "第 ${safeIndex + 1} 张取证照片",
        contentScale = ContentScale.Fit,
        modifier = Modifier
          .fillMaxSize()
          .onSizeChanged {
            viewportWidth = it.width
            viewportHeight = it.height
          }
          .transformable(state = transformState, canPan = { scale > 1f })
          .then(if (scale == 1f && photos.size > 1 && !isDeleting) {
            Modifier.pointerInput(photo.id, photos.size, swipeThreshold) {
              var distance = 0f
              detectHorizontalDragGestures(
                onDragStart = { distance = 0f },
                onDragEnd = {
                  selectedIndex = when {
                    distance <= -swipeThreshold -> (safeIndex + 1).coerceAtMost(photos.lastIndex)
                    distance >= swipeThreshold -> (safeIndex - 1).coerceAtLeast(0)
                    else -> safeIndex
                  }
                },
                onHorizontalDrag = { _, delta -> distance += delta },
              )
            }
          } else Modifier)
          .pointerInput(photo.id) {
            detectTapGestures(
              onDoubleTap = {
                if (scale > 1f) {
                  scale = 1f
                  offsetX = 0f
                  offsetY = 0f
                } else {
                  scale = 2.5f
                }
              },
            )
          }
          .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offsetX
            translationY = offsetY
          }
      )
    }

    Row(
      modifier = Modifier
        .align(Alignment.TopCenter)
        .fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
        .padding(horizontal = spacing.m, vertical = spacing.xs)
        .clip(glassShape)
        .background(glassColor)
        .border(1.dp, glassBorder, glassShape)
        .padding(vertical = spacing.xs),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = evidence?.item?.name ?: "取证照片",
          color = Color.White,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (photos.isNotEmpty()) {
          Text(
            "第 ${safeIndex + 1} 张，共 ${photos.size} 张",
            color = Color.White.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodySmall.tabular(),
          )
        }
      }
      IconButton(
        onClick = {
          val path = photo?.path ?: return@IconButton
          if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
          ) {
            pendingDownloadPath = path
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
          } else {
            downloadPhoto(path)
          }
        },
        enabled = photo != null && !isDownloading,
      ) {
        if (isDownloading) {
          CircularProgressIndicator(
            color = Color.White,
            strokeWidth = 2.dp,
            modifier = Modifier.size(22.dp),
          )
        } else {
          Icon(Icons.Default.Download, contentDescription = "保存到相册", tint = Color.White)
        }
      }
      IconButton(
        onClick = { showDeleteConfirmation = true },
        enabled = photo != null && !isDownloading && !isDeleting,
      ) {
        Icon(Icons.Default.Delete, contentDescription = "删除照片", tint = Color.White)
      }
    }

    if (photos.size > 1) {
      val thumbnailState = rememberLazyListState(initialFirstVisibleItemIndex = safeIndex)
      LaunchedEffect(safeIndex) {
        if (thumbnailState.layoutInfo.visibleItemsInfo.none { it.index == safeIndex }) {
          thumbnailState.scrollToItem(safeIndex)
        }
      }
      LazyRow(
        state = thumbnailState,
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .fillMaxWidth()
          .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
          .padding(horizontal = spacing.m)
          .padding(bottom = spacing.m)
          .clip(glassShape)
          .background(glassColor)
          .border(1.dp, glassBorder, glassShape),
        contentPadding = PaddingValues(spacing.s),
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
      ) {
        itemsIndexed(photos, key = { _, image -> image.id }) { index, image ->
          val selected = index == safeIndex
          val shape = RoundedCornerShape(spacing.m)
          AsyncImage(
            model = File(image.path),
            contentDescription = "查看第 ${index + 1} 张照片",
            contentScale = ContentScale.Crop,
            alpha = if (selected) 1f else 0.6f,
            modifier = Modifier.size(52.dp).clip(shape)
              .then(if (selected) Modifier.border(2.dp, Color.White, shape) else Modifier)
              .selectable(selected = selected, role = Role.Button) { selectedIndex = index },
          )
        }
      }
    }
  }

  if (showDeleteConfirmation && photo != null) {
    AlertDialog(
      onDismissRequest = { if (!isDeleting) showDeleteConfirmation = false },
      title = { Text("删除这张取证照片？") },
      text = { Text("删除后将同时移除 App 中的原始文件，无法在 App 内恢复。") },
      confirmButton = {
        TextButton(onClick = ::deleteCurrentPhoto, enabled = !isDeleting) {
          Text("删除")
        }
      },
      dismissButton = {
        TextButton(onClick = { showDeleteConfirmation = false }, enabled = !isDeleting) {
          Text("取消")
        }
      },
    )
  }
}

internal suspend fun savePhotoToGallery(context: Context, source: File): Uri = withContext(Dispatchers.IO) {
  require(source.isFile && source.length() > 0L) { "原始照片不存在" }

  val savedAt = System.currentTimeMillis()
  val extension = source.extension.ifBlank { "jpg" }.lowercase(Locale.ROOT)
  val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "image/jpeg"
  val values = ContentValues().apply {
    put(MediaStore.Images.Media.DISPLAY_NAME, "等保取证_${savedAt}.$extension")
    put(MediaStore.Images.Media.MIME_TYPE, mimeType)
    put(MediaStore.Images.Media.DATE_TAKEN, savedAt)
    put(MediaStore.Images.Media.DATE_ADDED, savedAt / 1000)
    put(MediaStore.Images.Media.DATE_MODIFIED, savedAt / 1000)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/等保现场取证")
      put(MediaStore.Images.Media.IS_PENDING, 1)
    }
  }
  val resolver = context.contentResolver
  val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
  } else {
    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
  }
  val destination = requireNotNull(resolver.insert(collection, values)) { "无法创建相册文件" }

  try {
    requireNotNull(resolver.openOutputStream(destination)) { "无法打开相册文件" }.use { output ->
      source.inputStream().use { input -> input.copyTo(output) }
    }
    // Only the new gallery copy is edited. Keep all pixels, orientation and other EXIF tags.
    // AndroidX supports writing EXIF to JPEG, PNG and WebP, but not HEIC/HEIF.
    if (mimeType in setOf("image/jpeg", "image/png", "image/webp")) {
      requireNotNull(resolver.openFileDescriptor(destination, "rw")) { "无法更新相册图片日期" }.use { descriptor ->
        val date = Instant.ofEpochMilli(savedAt).atZone(ZoneId.systemDefault())
        val dateText = date.format(DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US))
        val offset = date.format(DateTimeFormatter.ofPattern("xxx", Locale.US))
        val subseconds = (savedAt % 1000).toString().padStart(3, '0')
        ExifInterface(descriptor.fileDescriptor).apply {
          listOf(ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED)
            .forEach { setAttribute(it, dateText) }
          listOf(ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED)
            .forEach { setAttribute(it, offset) }
          listOf(ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED)
            .forEach { setAttribute(it, subseconds) }
          saveAttributes()
        }
      }
    }
    val published = resolver.update(
      destination,
      ContentValues().apply {
        put(MediaStore.Images.Media.DATE_TAKEN, savedAt)
        put(MediaStore.Images.Media.DATE_MODIFIED, savedAt / 1000)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Images.Media.IS_PENDING, 0)
      },
      null,
      null,
    )
    check(published == 1) { "相册图片日期保存失败" }
    destination
  } catch (throwable: Throwable) {
    // Cleanup must never replace the actual failure or touch an existing gallery image.
    runCatching { resolver.delete(destination, null, null) }.exceptionOrNull()?.let(throwable::addSuppressed)
    throw throwable
  }
}
