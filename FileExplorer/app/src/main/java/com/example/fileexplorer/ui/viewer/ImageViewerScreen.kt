package com.example.filexplorer.ui.viewer

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.awaitPointerEvent
import androidx.compose.ui.input.pointer.consume
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import com.example.filexplorer.domain.model.FileCategory
import com.example.filexplorer.util.formatBytes
import com.example.filexplorer.util.formatDate
import com.example.filexplorer.util.share
import java.io.File

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ImageViewerScreen(path: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val images = remember(path) {
        File(path).parentFile?.listFiles()?.filter { it.isFile && FileCategory.fromExtension(it.extension) == FileCategory.IMAGES }
            ?.sortedBy { it.name.lowercase() }?.map { it.absolutePath } ?: listOf(path)
    }
    val pager = rememberPagerState(initialPage = images.indexOf(path).coerceAtLeast(0)) { images.size }
    var showInfo by remember { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    val current = images[pager.currentPage]

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, userScrollEnabled = !zoomed, key = { images[it] }) { page ->
            ZoomableImage(images[page], onZoomChanged = { zoomed = it })
        }
        TopAppBar(
            title = { Text(File(current).name, maxLines = 1) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.Default.ArrowBack, "Back") } },
            actions = {
                IconButton({ share(context, listOf(current)) }) { Icon(Icons.Default.Share, "Partajează imaginea") }
                IconButton({ showInfo = !showInfo }) { Icon(Icons.Default.Info, "Info") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.5f), titleContentColor = Color.White,
                navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
        )
        if (showInfo) {
            val f = File(current)
            val dims = remember(current) {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(current, o); if (o.outWidth > 0) "${o.outWidth} × ${o.outHeight}" else "—"
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).navigationBarsPadding().padding(16.dp)) {
                Text("$dims · ${formatBytes(f.length())}", color = Color.White)
                Text(formatDate(f.lastModified()), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
                Text("${pager.currentPage + 1} / ${images.size}", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ZoomableImage(path: String, onZoomChanged: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    LaunchedEffect(scale) { onZoomChanged(scale > 1.01f) }
    BoxWithConstraints(Modifier.fillMaxSize()
        .pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { if (scale > 1.01f) { scale = 1f; offset = androidx.compose.ui.geometry.Offset.Zero } else scale = 2.5f })
        }
        .pointerInput(Unit) {
            // Reserve one-finger horizontal drags for HorizontalPager.
            // Only take over the gesture stream after a second pointer is down.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var event = awaitPointerEvent()
                while (event.changes.count { it.pressed } < 2) {
                    if (event.changes.none { it.pressed }) return@awaitEachGesture
                    event = awaitPointerEvent()
                }
                var previousDistance = 0f
                var previousCentroid = androidx.compose.ui.geometry.Offset.Zero
                while (event.changes.count { it.pressed } >= 2) {
                    val points = event.changes.filter { it.pressed }.take(2)
                    val a = points[0].position
                    val b = points[1].position
                    val dx = a.x - b.x
                    val dy = a.y - b.y
                    val distance = kotlin.math.sqrt(dx * dx + dy * dy)
                    val centroid = (a + b) / 2f
                    if (previousDistance > 0f && distance > 0f) {
                        scale = (scale * (distance / previousDistance)).coerceIn(1f, 6f)
                        offset = if (scale <= 1.01f) androidx.compose.ui.geometry.Offset.Zero
                            else offset + (centroid - previousCentroid)
                    }
                    previousDistance = distance
                    previousCentroid = centroid
                    event.changes.forEach { it.consume() }
                    event = awaitPointerEvent()
                }
            }
        }) {
        val maxX = constraints.maxWidth * (scale - 1) / 2f
        val maxY = constraints.maxHeight * (scale - 1) / 2f
        AsyncImage(File(path), null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale
                translationX = offset.x.coerceIn(-maxX, maxX); translationY = offset.y.coerceIn(-maxY, maxY)
            })
    }
}
