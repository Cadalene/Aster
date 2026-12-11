package com.example.dengbaoevidence.ui.main

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.dengbaoevidence.theme.LocalEvidenceColors
import com.example.dengbaoevidence.theme.LocalSpacing
import com.example.dengbaoevidence.theme.tabular

/** Horizontal page margin shared by every list screen. */
internal val PageMargin: Dp = 16.dp

/**
 * Flat top bar that sits on the page background. When content scrolls under it the
 * bar fills with the surface colour so the edge stays readable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageTopBar(
  title: String,
  subtitle: String? = null,
  onBack: (() -> Unit)? = null,
  scrollBehavior: TopAppBarScrollBehavior? = null,
  actions: @Composable () -> Unit = {},
) {
  val typography = MaterialTheme.typography
  val titleHeight = with(LocalDensity.current) { typography.titleLarge.lineHeight.toDp() }
  val subtitleHeight = with(LocalDensity.current) {
    if (subtitle.isNullOrBlank()) 0.dp else typography.bodySmall.lineHeight.toDp()
  }
  val barHeight = maxOf(
    TopAppBarDefaults.TopAppBarExpandedHeight,
    titleHeight + subtitleHeight + LocalSpacing.current.s * 2,
  )
  TopAppBar(
    title = {
      Column {
        Text(
          title,
          style = MaterialTheme.typography.titleLarge,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
          Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    },
    navigationIcon = { if (onBack != null) BackButton(onBack) },
    actions = { actions() },
    expandedHeight = barHeight,
    scrollBehavior = scrollBehavior,
    colors = TopAppBarDefaults.topAppBarColors(
      containerColor = MaterialTheme.colorScheme.background,
      scrolledContainerColor = MaterialTheme.colorScheme.surface,
    ),
  )
}

@Composable
internal fun BackButton(onBack: () -> Unit) {
  IconButton(onClick = onBack) {
    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
  }
}

data class OverflowAction(
  val label: String,
  val icon: ImageVector,
  val destructive: Boolean = false,
  val enabled: Boolean = true,
  val onClick: () -> Unit,
)

/** "更多" menu for low-frequency or destructive actions such as rename and delete. */
@Composable
internal fun OverflowMenu(actions: List<OverflowAction>, enabled: Boolean = true) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { expanded = true }, enabled = enabled) {
      Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
    }
    DropdownMenu(
      expanded = expanded && enabled,
      onDismissRequest = { expanded = false },
      shape = MaterialTheme.shapes.medium,
      containerColor = MaterialTheme.colorScheme.surface,
    ) {
      actions.forEach { action ->
        val tint = if (action.destructive) LocalEvidenceColors.current.danger else MaterialTheme.colorScheme.onSurface
        DropdownMenuItem(
          text = { Text(action.label, color = tint) },
          leadingIcon = { Icon(action.icon, contentDescription = null, tint = tint) },
          enabled = enabled && action.enabled,
          onClick = {
            expanded = false
            action.onClick()
          },
        )
      }
    }
  }
}

/** Page-level card: surface colour, large radius, no shadow. */
@Composable
internal fun SectionCard(
  modifier: Modifier = Modifier,
  shape: Shape = MaterialTheme.shapes.large,
  contentPadding: Dp = LocalSpacing.current.l,
  content: @Composable ColumnScope.() -> Unit,
) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = shape,
    color = MaterialTheme.colorScheme.surface,
  ) {
    Column(modifier = Modifier.padding(contentPadding), content = content)
  }
}

/**
 * Shape for one row inside a visually continuous card made of several lazy items.
 */
internal fun groupedRowShape(index: Int, count: Int, radius: Dp = 20.dp): Shape = when {
  count <= 1 -> RoundedCornerShape(radius)
  index == 0 -> RoundedCornerShape(topStart = radius, topEnd = radius)
  index == count - 1 -> RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
  else -> RoundedCornerShape(0.dp)
}

/** Pill-shaped status chip. One colour carries one meaning across the app. */
@Composable
internal fun StatusChip(text: String, foreground: Color, background: Color, modifier: Modifier = Modifier) {
  Surface(color = background, shape = CircleShape, modifier = modifier) {
    Text(
      text = text,
      color = foreground,
      style = MaterialTheme.typography.labelMedium,
      maxLines = 1,
      modifier = Modifier.padding(horizontal = LocalSpacing.current.s, vertical = LocalSpacing.current.xs),
    )
  }
}

/** Small outlined tag used for "关键" and similar item attributes. */
@Composable
internal fun OutlinedTag(text: String, color: Color, modifier: Modifier = Modifier) {
  Text(
    text = text,
    color = color,
    style = MaterialTheme.typography.labelSmall,
    maxLines = 1,
    modifier = modifier
      .border(1.dp, color.copy(alpha = 0.5f), MaterialTheme.shapes.extraSmall)
      .padding(horizontal = 5.dp, vertical = 1.dp),
  )
}

@Composable
internal fun FilledTag(text: String, foreground: Color, background: Color, modifier: Modifier = Modifier) {
  Text(
    text = text,
    color = foreground,
    style = MaterialTheme.typography.labelSmall,
    maxLines = 1,
    modifier = modifier
      .clip(MaterialTheme.shapes.extraSmall)
      .background(background)
      .padding(horizontal = 5.dp, vertical = 2.dp),
  )
}

/** Filled dot for a recorded state, hollow ring for "not recorded yet". */
@Composable
internal fun StatusDot(color: Color, hollow: Boolean, modifier: Modifier = Modifier) {
  Box(
    modifier = modifier
      .size(10.dp)
      .clip(CircleShape)
      .then(
        if (hollow) Modifier.border(2.dp, color, CircleShape) else Modifier.background(color),
      ),
  )
}

/** Thin rounded progress bar whose fill animates between values. */
@Composable
internal fun SlimProgress(
  progress: Float,
  color: Color,
  modifier: Modifier = Modifier,
  height: Dp = 4.dp,
) {
  val animated by animateFloatAsState(targetValue = progress.coerceIn(0f, 1f), label = "progress")
  LinearProgressIndicator(
    progress = { animated },
    modifier = modifier.fillMaxWidth().height(height).clip(CircleShape),
    color = color,
    trackColor = LocalEvidenceColors.current.progressTrack,
    gapSize = 0.dp,
    drawStopIndicator = {},
  )
}

@Composable
internal fun CountText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
  Text(text, style = MaterialTheme.typography.labelLarge.tabular(), color = color, modifier = modifier)
}

@Composable
internal fun EmptyState(
  icon: @Composable () -> Unit,
  title: String,
  supporting: String,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.padding(horizontal = 32.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Surface(
      color = MaterialTheme.colorScheme.primaryContainer,
      contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
      shape = MaterialTheme.shapes.large,
      modifier = Modifier.size(72.dp),
    ) {
      Box(contentAlignment = Alignment.Center) { icon() }
    }
    Spacer(Modifier.height(LocalSpacing.current.l))
    Text(title, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(LocalSpacing.current.xs))
    Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

/** Row used inside the export bottom sheet and settings lists. */
@Composable
internal fun ActionRow(
  icon: ImageVector,
  title: String,
  supporting: String?,
  modifier: Modifier = Modifier,
  trailing: @Composable (() -> Unit)? = null,
) {
  Row(
    modifier = modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Surface(
      color = MaterialTheme.colorScheme.primaryContainer,
      contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
      shape = MaterialTheme.shapes.medium,
      modifier = Modifier.size(44.dp),
    ) {
      Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null) }
    }
    Spacer(Modifier.size(LocalSpacing.current.m))
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      if (!supporting.isNullOrBlank()) {
        Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    trailing?.invoke()
  }
}
