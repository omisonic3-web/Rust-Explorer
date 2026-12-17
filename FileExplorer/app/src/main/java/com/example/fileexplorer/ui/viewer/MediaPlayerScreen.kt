package com.example.filexplorer.ui.viewer

import android.content.ComponentName
import android.net.Uri
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.filexplorer.data.media.MediaPlaybackService
import com.example.filexplorer.util.share
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaPlayerScreen(path: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val isVideo = remember(path) {
        File(path).extension.lowercase() in setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
    }
    val videoPaths = remember(path) {
        File(path).parentFile?.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v") }
            ?.sortedBy { it.name.lowercase() }?.map { it.absolutePath } ?: listOf(path)
    }
    var activePath by remember(path) { mutableStateOf(path) }
    val activeVideoIndex = videoPaths.indexOf(activePath).coerceAtLeast(0)
    var player by remember { mutableStateOf<MediaController?>(null) }
    var connectionError by remember { mutableStateOf<String?>(null) }
    var artworkBytes by remember(path) { mutableStateOf<ByteArray?>(null) }
    val scope = rememberCoroutineScope()
    val controllerFuture = remember(path) {
        val token = SessionToken(context, ComponentName(context, MediaPlaybackService::class.java))
        MediaController.Builder(context, token).buildAsync()
    }

    DisposableEffect(controllerFuture) {
        controllerFuture.addListener({
            runCatching {
                val connected = controllerFuture.get()
                player = connected
                scope.launch {
                    val artwork = if (isVideo) null else withContext(Dispatchers.IO) { readEmbeddedArtwork(path) }
                    artworkBytes = artwork
                    val metadata = MediaMetadata.Builder()
                        .setTitle(File(path).nameWithoutExtension)
                        .setArtworkData(artwork, 3)
                        .build()
                    val media = MediaItem.Builder()
                        .setUri(Uri.fromFile(File(path)))
                        .setMediaMetadata(metadata)
                        .build()
                    connected.setMediaItem(media)
                    connected.prepare()
                    connected.play()
                }
            }.onFailure { connectionError = it.message ?: "Nu pot porni playerul media" }
        }, ContextCompat.getMainExecutor(context))
        onDispose { MediaController.releaseFuture(controllerFuture) }
    }

    Dialog(
        onDismissRequest = { if (isVideo) player?.pause(); onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            val controller = dialogWindow?.let { window ->
                WindowCompat.setDecorFitsSystemWindows(window, false)
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose {
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when {
                connectionError != null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Redarea nu a putut porni", style = MaterialTheme.typography.titleLarge)
                    Text(connectionError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onDismiss) { Text("Închide") }
                }
                player == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                isVideo -> VideoPlayerContent(
                    activePath, player!!,
                    canPrevious = activeVideoIndex > 0,
                    canNext = activeVideoIndex < videoPaths.lastIndex,
                    onPrevious = { videoPaths.getOrNull(activeVideoIndex - 1)?.let { target ->
                        activePath = target
                        player?.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(target))))
                        player?.prepare()
                        player?.play()
                    } },
                    onNext = { videoPaths.getOrNull(activeVideoIndex + 1)?.let { target ->
                        activePath = target
                        player?.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(target))))
                        player?.prepare()
                        player?.play()
                    } },
                    onShare = { share(context, listOf(activePath)) },
                ) { player?.pause(); onDismiss() }
                else -> AudioPlayerContent(path, player!!, artworkBytes, onDismiss, onShare = { share(context, listOf(path)) })
            }
        }
    }
}


@Composable
private fun VideoPlayerContent(
    path: String,
    player: MediaController,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    var position by remember(player) { mutableLongStateOf(0L) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(0f) }
    var speed by remember(player) { mutableFloatStateOf(player.playbackParameters.speed) }
    var speedMenu by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) { duration = player.duration.coerceAtLeast(0L) }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            if (!dragging) position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            playing = player.isPlaying
            delay(350)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            Modifier.fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(color = Color.Black.copy(alpha = 0.66f), shape = MaterialTheme.shapes.large) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Default.ArrowBack, "Înapoi", tint = Color.White)
                    }
                    Text(File(path).name, Modifier.weight(1f).padding(end = 4.dp),
                        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = onShare, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Share, "Partajează fișierul", tint = Color.White) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Color.Black.copy(alpha = 0.66f), shape = CircleShape) {
                    Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onPrevious, enabled = canPrevious, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.SkipPrevious, "Videoclipul anterior", tint = if (canPrevious) Color.White else Color.Gray)
                        }
                        IconButton(onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) },
                            modifier = Modifier.size(60.dp)) {
                            Icon(Icons.Default.FastRewind, "Înapoi 10 secunde", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        FilledIconButton(onClick = { if (player.isPlaying) player.pause() else player.play() },
                            modifier = Modifier.size(72.dp)) {
                            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                if (playing) "Pauză" else "Redare", modifier = Modifier.size(40.dp))
                        }
                        IconButton(onClick = { player.seekTo((player.currentPosition + 10_000L).coerceAtMost(duration)) },
                            modifier = Modifier.size(60.dp)) {
                            Icon(Icons.Default.FastForward, "Înainte 10 secunde", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        IconButton(onClick = onNext, enabled = canNext, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.SkipNext, "Videoclipul următor", tint = if (canNext) Color.White else Color.Gray)
                        }
                    }
                }
            }
            Surface(color = Color.Black.copy(alpha = 0.72f), shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Slider(
                        value = if (dragging) dragPosition else position.toFloat(),
                        onValueChange = { dragging = true; dragPosition = it },
                        onValueChangeFinished = { player.seekTo(dragPosition.toLong()); position = dragPosition.toLong(); dragging = false },
                        valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                        enabled = duration > 0L,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(position), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        Box {
                            TextButton(onClick = { speedMenu = true }) {
                                Text("${"%.2f".format(speed).trimEnd('0').trimEnd('.')}×", color = Color.White)
                            }
                            DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { rate ->
                                    DropdownMenuItem(
                                        text = { Text("${rate}×") },
                                        leadingIcon = { if (speed == rate) Icon(Icons.Default.PlayArrow, contentDescription = "Selectat") },
                                        onClick = {
                                            speed = rate
                                            player.playbackParameters = PlaybackParameters(rate)
                                            speedMenu = false
                                        },
                                    )
                                }
                            }
                        }
                        Text("-${formatTime((duration - position).coerceAtLeast(0L))}", color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioPlayerContent(
    path: String,
    player: MediaController,
    artworkBytes: ByteArray?,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
) {
    var position by remember(player) { mutableLongStateOf(0L) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(0f) }
    val artwork = remember(artworkBytes) {
        artworkBytes?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) {
                duration = player.duration.coerceAtLeast(0L)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            if (!dragging) position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            playing = player.isPlaying
            delay(400)
        }
    }

    BoxWithConstraints(
        // The player dialog owns immersive system-bar visibility. Do not re-apply
        // status/navigation insets here: doing so pushes controls under the bars.
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        val compact = maxHeight < 620.dp
        val artworkSize = if (compact) (maxHeight * 0.22f).coerceIn(76.dp, 124.dp)
            else (maxHeight * 0.28f).coerceIn(112.dp, 176.dp)

        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Înapoi")
                }
                Text("RUST EXPLORER / AUDIO", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                IconButton(onClick = onShare, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Share, contentDescription = "Partajează fișierul")
                }
            }

            Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
            Box(
                Modifier.size(artworkSize)
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (artwork != null) {
                    Image(
                        bitmap = artwork,
                        contentDescription = "Coperta albumului",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Fișier audio",
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
            Text(
                File(path).nameWithoutExtension,
                style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                File(path).extension.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))

            Row(
                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) },
                    modifier = Modifier.size(if (compact) 48.dp else 56.dp),
                ) { Icon(Icons.Default.FastRewind, contentDescription = "Înapoi 10 secunde") }
                Spacer(Modifier.width(if (compact) 12.dp else 20.dp))
                FilledIconButton(
                    onClick = { if (player.isPlaying) player.pause() else player.play() },
                    modifier = Modifier.size(if (compact) 60.dp else 72.dp),
                ) {
                    Icon(
                        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playing) "Pauză" else "Redare",
                        modifier = Modifier.size(38.dp),
                    )
                }
                Spacer(Modifier.width(24.dp))
                IconButton(
                    onClick = { player.seekTo((player.currentPosition + 10_000L).coerceAtMost(duration)) },
                    modifier = Modifier.size(if (compact) 48.dp else 56.dp),
                ) { Icon(Icons.Default.FastForward, contentDescription = "Înainte 10 secunde") }
            }

            Slider(
                value = if (dragging) dragPosition else position.toFloat(),
                onValueChange = { dragging = true; dragPosition = it },
                onValueChangeFinished = {
                    player.seekTo(dragPosition.toLong())
                    position = dragPosition.toLong()
                    dragging = false
                },
                valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                enabled = duration > 0L,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(position), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("-${formatTime((duration - position).coerceAtLeast(0L))}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private suspend fun readEmbeddedArtwork(path: String): ByteArray? = runCatching {
    withContext(Dispatchers.IO) {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(path)
            retriever.embeddedPicture
        }
    }
}.getOrNull()


private fun formatTime(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(total / 60L, total % 60L)
}
