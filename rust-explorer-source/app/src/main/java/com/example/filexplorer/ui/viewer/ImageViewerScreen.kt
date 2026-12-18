package com.example.filexplorer.ui.viewer

import android.app.Activity
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import com.example.filexplorer.domain.model.FileCategory
import com.example.filexplorer.util.formatBytes
import com.example.filexplorer.util.formatDate
import com.example.filexplorer.util.share
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.sqrt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageViewerScreen(path: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val images = remember(path) {
        File(path).parentFile?.listFiles()?.filter { it.isFile && FileCategory.fromExtension(it.extension) == FileCategory.IMAGES }
            ?.sortedBy { it.name.lowercase() }?.map { it.absolutePath } ?: listOf(path)
    }
    val pager = rememberPagerState(initialPage = images.indexOf(path).coerceAtLeast(0)) { images.size }
    val stripState = rememberLazyListState()
    var showChrome by remember { mutableStateOf(true) }
    var showInfo by remember { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    var rotationDeg by remember(pager.currentPage) { mutableFloatStateOf(0f) }
    var zoomRequest by remember(pager.currentPage) { mutableFloatStateOf(1f) }
    val current = images[pager.currentPage]

    // Sync thumbnail strip with active page
    LaunchedEffect(pager.currentPage) {
        stripState.animateScrollToItem((pager.currentPage - 2).coerceAtLeast(0))
    }

    // Immersive full-screen system bars toggle
    DisposableEffect(showChrome) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (showChrome) controller.show(WindowInsetsCompat.Type.systemBars())
            else controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, userScrollEnabled = !zoomed, key = { images[it] }) { page ->
            ZoomableImage(
                path = images[page],
                rotationDeg = if (page == pager.currentPage) rotationDeg else 0f,
                externalZoom = if (page == pager.currentPage) zoomRequest else 1f,
                onZoomChanged = { z, currentScale ->
                    if (page == pager.currentPage) {
                        zoomed = z
                        zoomRequest = currentScale
                    }
                },
                onTap = { showChrome = !showChrome },
            )
        }

        // Top translucent gradient bar
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            File(current).name,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${pager.currentPage + 1} of ${images.size}",
                            color = Color.White.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    IconButton(onClick = { zoomRequest = if (zoomed) 1f else 2.5f }) {
                        Icon(if (zoomed) Icons.Default.ZoomOut else Icons.Default.ZoomIn, "Toggle zoom", tint = Color.White)
                    }
                    IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, "Rotate 90°", tint = Color.White)
                    }
                    IconButton(onClick = { share(context, listOf(current)) }) {
                        Icon(Icons.Default.Share, "Share image", tint = Color.White)
                    }
                    IconButton(onClick = { showInfo = !showInfo }) {
                        Icon(
                            Icons.Default.Info,
                            "Details",
                            tint = if (showInfo) MaterialTheme.colorScheme.primary else Color.White,
                        )
                    }
                }
            }
        }

        // Bottom metadata + thumbnail filmstrip
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp, top = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showInfo) {
                    val f = File(current)
                    val dims = remember(current) {
                        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(current, o)
                        if (o.outWidth > 0) "${o.outWidth} × ${o.outHeight} px" else "—"
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xCC181B20),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("$dims  ·  ${formatBytes(f.length())}  ·  ${f.extension.uppercase()}", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            Text("Modified: ${formatDate(f.lastModified())}", color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.bodySmall)
                            Text(f.parent ?: "", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (images.size > 1) {
                    LazyRow(
                        state = stripState,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(images, key = { _, p -> p }) { index, imgPath ->
                            val isSelected = index == pager.currentPage
                            Surface(
                                modifier = Modifier
                                    .size(if (isSelected) 56.dp else 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { scope.launch { pager.animateScrollToPage(index) } },
                                shape = RoundedCornerShape(10.dp),
                                border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                                color = Color.Black,
                            ) {
                                AsyncImage(
                                    model = File(imgPath),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    path: String,
    rotationDeg: Float,
    externalZoom: Float,
    onZoomChanged: (Boolean, Float) -> Unit,
    onTap: () -> Unit,
) {
    var scale by remember(path) { mutableFloatStateOf(1f) }
    var offset by remember(path) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(externalZoom) {
        if (kotlin.math.abs(externalZoom - scale) > 0.05f) {
            scale = externalZoom.coerceIn(1f, 6f)
            if (scale <= 1.01f) offset = Offset.Zero
        }
    }
    LaunchedEffect(scale) { onZoomChanged(scale > 1.01f, scale) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    var prevSinglePos = first.position
                    var previousDistance = 0f
                    var previousCentroid = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            val a = pressed[0].position
                            val b = pressed[1].position
                            val dx = a.x - b.x
                            val dy = a.y - b.y
                            val distance = sqrt(dx * dx + dy * dy)
                            val centroid = (a + b) / 2f
                            if (previousDistance > 0f && distance > 0f) {
                                scale = (scale * (distance / previousDistance)).coerceIn(1f, 6f)
                                offset = if (scale <= 1.01f) Offset.Zero else offset + (centroid - previousCentroid)
                            }
                            previousDistance = distance
                            previousCentroid = centroid
                            event.changes.forEach { it.consume() }
                        } else if (scale > 1.01f) {
                            val cur = pressed[0].position
                            offset += (cur - prevSinglePos)
                            prevSinglePos = cur
                            previousDistance = 0f
                            event.changes.forEach { it.consume() }
                        } else {
                            prevSinglePos = pressed[0].position
                            previousDistance = 0f
                        }
                    }
                }
            },
    ) {
        val maxX = constraints.maxWidth * (scale - 1f) / 2f
        val maxY = constraints.maxHeight * (scale - 1f) / 2f
        AsyncImage(
            model = File(path),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    rotationZ = rotationDeg
                    translationX = offset.x.coerceIn(-maxX, maxX)
                    translationY = offset.y.coerceIn(-maxY, maxY)
                },
        )
    }
}
