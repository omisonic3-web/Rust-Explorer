package com.example.filexplorer.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.example.filexplorer.domain.model.FileCategory
import com.example.filexplorer.domain.model.FileItem
import com.example.filexplorer.ui.theme.DensityMode
import com.example.filexplorer.ui.theme.LocalDensityMode
import com.example.filexplorer.util.formatBytes
import com.example.filexplorer.util.formatDate
import java.io.File

fun iconFor(item: FileItem): ImageVector = when {
    item.isDirectory -> Icons.Default.Folder
    else -> iconFor(item.category)
}

fun iconFor(c: FileCategory): ImageVector = when (c) {
    FileCategory.IMAGES -> Icons.Default.Image
    FileCategory.VIDEOS -> Icons.Default.Movie
    FileCategory.AUDIO -> Icons.Default.MusicNote
    FileCategory.DOCUMENTS -> Icons.Default.Description
    FileCategory.APKS -> Icons.Default.Android
    FileCategory.ARCHIVES -> Icons.Default.FolderZip
    FileCategory.OTHER -> Icons.Default.InsertDriveFile
}

@Composable
fun FileThumb(item: FileItem, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Box(modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        if (!item.isDirectory && !com.example.filexplorer.data.remote.RemotePaths.isRemote(item.path) && (item.category == FileCategory.IMAGES || item.category == FileCategory.VIDEOS)) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(File(item.path)).size(256)
                    .memoryCacheKey(item.path + item.modifiedMs).diskCacheKey(item.path + item.modifiedMs)
                    .apply { if (item.category == FileCategory.VIDEOS) videoFrameMillis(1000) }.build(),
                contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(iconFor(item), null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(size * 0.5f))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(item: FileItem, selected: Boolean, selecting: Boolean, starred: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val compact = LocalDensityMode.current == DensityMode.COMPACT
    val haptic = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) cs.primaryContainer.copy(alpha = 0.72f) else cs.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) cs.primary.copy(alpha = 0.5f) else cs.outlineVariant.copy(alpha = 0.48f),
        ),
        shadowElevation = if (selected) 2.dp else 0.5.dp,
    ) {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
                )
                .padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 12.dp)
                .animateContentSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) {
                Checkbox(checked = selected, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
            }
            FileThumb(item, if (compact) 42.dp else 50.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
                val meta = if (item.isDirectory) item.childCount?.let { "${it} items" } ?: "Folder" else formatBytes(item.sizeBytes)
                Text(meta + "  ·  " + formatDate(item.modifiedMs), style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (starred) {
                Icon(Icons.Default.Star, contentDescription = "Starred", tint = cs.primary, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(4.dp))
            }
            if (item.isDirectory) Icon(Icons.Default.ChevronRight, contentDescription = "Open folder",
                tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGridCell(item: FileItem, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) cs.primaryContainer.copy(alpha = 0.72f) else cs.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) cs.primary.copy(alpha = 0.52f) else cs.outlineVariant.copy(alpha = 0.5f),
        ),
        shadowElevation = if (selected) 2.dp else 0.5.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
                )
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth()) {
                FileThumb(item, 88.dp, Modifier.fillMaxWidth().aspectRatio(1f))
                if (selected) {
                    Surface(
                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                        shape = CircleShape, color = cs.primary,
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Selected", tint = cs.onPrimary,
                            modifier = Modifier.padding(4.dp).size(16.dp))
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            Text(item.name, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, color = cs.onSurface)
            Spacer(Modifier.height(3.dp))
            Text(
                if (item.isDirectory) item.childCount?.let { "${it} items" } ?: "Folder" else formatBytes(item.sizeBytes),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun StorageBar(segments: List<Pair<Float, androidx.compose.ui.graphics.Color>>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        segments.filter { it.first > 0f }.forEach { (w, c) -> Box(Modifier.weight(w.coerceAtLeast(0.002f)).fillMaxHeight().background(c)) }
        val rest = 1f - segments.sumOf { it.first.toDouble() }.toFloat()
        if (rest > 0.001f) Spacer(Modifier.weight(rest))
    }
}

@Composable
fun EmptyState(
    icon: ImageVector, title: String, hint: String? = null,
    actionLabel: String? = null, onAction: (() -> Unit)? = null, isError: Boolean = false, modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(56.dp), tint = if (isError) cs.error else cs.onSurfaceVariant.copy(alpha = 0.6f))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, color = if (isError) cs.error else cs.onSurface)
        if (hint != null) { Spacer(Modifier.height(4.dp)); Text(hint, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center) }
        if (actionLabel != null && onAction != null) { Spacer(Modifier.height(16.dp)); FilledTonalButton(onAction) { Text(actionLabel) } }
    }
}
