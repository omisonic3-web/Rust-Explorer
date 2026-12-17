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
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() })
                .padding(horizontal = 12.dp, vertical = if (compact) 7.dp else 11.dp)
                .animateContentSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) { Checkbox(selected, onCheckedChange = null); Spacer(Modifier.width(10.dp)) }
            FileThumb(item, if (compact) 38.dp else 46.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                val meta = if (item.isDirectory) item.childCount?.let { "${it} items" } ?: "Folder" else formatBytes(item.sizeBytes)
                Text("$meta  //  ${formatDate(item.modifiedMs)}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (starred) Icon(Icons.Default.Star, "Starred", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            else if (item.isDirectory) Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGridCell(item: FileItem, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() })
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                FileThumb(item, 88.dp, Modifier.fillMaxWidth().aspectRatio(1f))
                if (selected) Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(MaterialTheme.colorScheme.surface, CircleShape))
            }
            Spacer(Modifier.height(8.dp))
            Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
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
