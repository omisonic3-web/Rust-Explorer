package com.example.filexplorer.ui.viewer

import android.app.Activity
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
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
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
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

private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav")

@OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun MediaPlayerScreen(path: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val isVideo = remember(path) { File(path).extension.lowercase() in VIDEO_EXTS }
    val playlist = remember(path, isVideo) {
        val exts = if (isVideo) VIDEO_EXTS else AUDIO_EXTS
        File(path).parentFile?.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in exts }
            ?.sortedBy { it.name.lowercase() }?.map { it.absolutePath } ?: listOf(path)
    }
    var activePath by remember(path) { mutableStateOf(path) }
    val activeIndex = playlist.indexOf(activePath).coerceAtLeast(0)
    var player by remember { mutableStateOf<MediaController?>(null) }
    var connectionError by remember { mutableStateOf<String?>(null) }
    var artworkBytes by remember(activePath) { mutableStateOf<ByteArray?>(null) }
    val scope = rememberCoroutineScope()
    val controllerFuture = remember(path) {
        val token = SessionToken(context, ComponentName(context, MediaPlaybackService::class.java))
        MediaController.Builder(context, token).buildAsync()
    }

    fun playFile(targetPath: String, controller: MediaController) {
        activePath = targetPath
        scope.launch {
            val artwork = if (isVideo) null else withContext(Dispatchers.IO) { readEmbeddedArtwork(targetPath) }
            artworkBytes = artwork
            val metadata = MediaMetadata.Builder()
                .setTitle(File(targetPath).nameWithoutExtension)
                .setArtworkData(artwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
            val media = MediaItem.Builder()
                .setUri(Uri.fromFile(File(targetPath)))
                .setMediaMetadata(metadata)
                .build()
            controller.setMediaItem(media)
            controller.prepare()
            controller.play()
        }
    }

    DisposableEffect(controllerFuture) {
        controllerFuture.addListener({
            runCatching {
                val connected = controllerFuture.get()
                player = connected
                playFile(path, connected)
            }.onFailure { connectionError = it.message ?: "Cannot start media player" }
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
                (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        Surface(Modifier.fillMaxSize(), color = if (isVideo) Color.Black else MaterialTheme.colorScheme.background) {
            when {
                connectionError != null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Playback failed", style = MaterialTheme.typography.titleLarge)
                    Text(connectionError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onDismiss) { Text("Close") }
                }
                player == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                isVideo -> VideoPlayerContent(
                    path = activePath,
                    player = player!!,
                    canPrevious = activeIndex > 0,
                    canNext = activeIndex < playlist.lastIndex,
                    onPrevious = { playlist.getOrNull(activeIndex - 1)?.let { playFile(it, player!!) } },
                    onNext = { playlist.getOrNull(activeIndex + 1)?.let { playFile(it, player!!) } },
                    onShare = { share(context, listOf(activePath)) },
                    onDismiss = { player?.pause(); onDismiss() },
                )
                else -> AudioPlayerContent(
                    path = activePath,
                    player = player!!,
                    artworkBytes = artworkBytes,
                    canPrevious = activeIndex > 0,
                    canNext = activeIndex < playlist.lastIndex,
                    onPrevious = { playlist.getOrNull(activeIndex - 1)?.let { playFile(it, player!!) } },
                    onNext = { playlist.getOrNull(activeIndex + 1)?.let { playFile(it, player!!) } },
                    onShare = { share(context, listOf(activePath)) },
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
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
    val context = LocalContext.current
    var position by remember(player) { mutableLongStateOf(0L) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(0f) }
    var speed by remember(player) { mutableFloatStateOf(player.playbackParameters.speed) }
    var speedMenu by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(player.volume == 0f) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var landscape by remember { mutableStateOf(false) }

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
            delay(300)
        }
    }
    LaunchedEffect(controlsVisible, playing, dragging, locked) {
        if (controlsVisible && playing && !dragging && !locked) {
            delay(3500)
            controlsVisible = false
        }
    }

    val tapInteraction = remember { MutableInteractionSource() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(interactionSource = tapInteraction, indication = null) {
                controlsVisible = !controlsVisible
            },
    ) {
        val compactLandscape = maxWidth > maxHeight
        val topControlSize = if (compactLandscape) 40.dp else 48.dp
        val skipControlSize = if (compactLandscape) 38.dp else 46.dp
        val seekControlSize = if (compactLandscape) 42.dp else 54.dp
        val playControlSize = if (compactLandscape) 50.dp else 68.dp
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    this.resizeMode = resizeMode
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = {
                it.player = player
                it.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (locked && controlsVisible) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clickable { locked = false; controlsVisible = true },
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
            ) {
                Row(
                    Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.LockOpen, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("Tap to unlock controls", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !locked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top gradient bar
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)))
                        .statusBarsPadding()
                        .padding(horizontal = if (compactLandscape) 6.dp else 8.dp, vertical = if (compactLandscape) 2.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(topControlSize)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                    }
                    Text(
                        File(path).name,
                        Modifier.weight(1f).padding(horizontal = 4.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = {
                        resizeMode = when (resizeMode) {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    }, modifier = Modifier.size(topControlSize)) {
                        Icon(Icons.Default.AspectRatio, "Aspect ratio", tint = Color.White, modifier = Modifier.size(if (compactLandscape) 20.dp else 24.dp))
                    }
                    IconButton(onClick = {
                        landscape = !landscape
                        (context as? Activity)?.requestedOrientation = if (landscape) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }
                    }, modifier = Modifier.size(topControlSize)) {
                        Icon(Icons.Default.ScreenRotation, "Rotate", tint = Color.White, modifier = Modifier.size(if (compactLandscape) 20.dp else 24.dp))
                    }
                    IconButton(onClick = { locked = true }, modifier = Modifier.size(topControlSize)) {
                        Icon(Icons.Default.Lock, "Lock controls", tint = Color.White, modifier = Modifier.size(if (compactLandscape) 20.dp else 24.dp))
                    }
                    IconButton(onClick = onShare, modifier = Modifier.size(topControlSize)) {
                        Icon(Icons.Default.Share, "Share", tint = Color.White, modifier = Modifier.size(if (compactLandscape) 20.dp else 24.dp))
                    }
                }

                // Center transport controls
                Surface(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.Black.copy(alpha = 0.56f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = if (compactLandscape) 4.dp else 10.dp, vertical = if (compactLandscape) 2.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onPrevious, enabled = canPrevious, modifier = Modifier.size(skipControlSize)) {
                            Icon(Icons.Default.SkipPrevious, "Previous", tint = if (canPrevious) Color.White else Color.Gray)
                        }
                        IconButton(onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) }, modifier = Modifier.size(seekControlSize)) {
                            Icon(Icons.Default.Replay10, "-10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                        FilledIconButton(
                            onClick = { if (player.isPlaying) player.pause() else player.play() },
                            modifier = Modifier.size(playControlSize),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
                        ) {
                            Icon(
                                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                if (playing) "Pause" else "Play",
                                modifier = Modifier.size(if (compactLandscape) 28.dp else 38.dp),
                                tint = Color.White,
                            )
                        }
                        IconButton(onClick = { player.seekTo((player.currentPosition + 10_000L).coerceAtMost(duration)) }, modifier = Modifier.size(seekControlSize)) {
                            Icon(Icons.Default.Forward10, "+10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                        IconButton(onClick = onNext, enabled = canNext, modifier = Modifier.size(skipControlSize)) {
                            Icon(Icons.Default.SkipNext, "Next", tint = if (canNext) Color.White else Color.Gray)
                        }
                    }
                }

                // Bottom seekbar + speed + mute
                Column(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))))
                        .navigationBarsPadding()
                        .padding(horizontal = if (compactLandscape) 10.dp else 16.dp, vertical = if (compactLandscape) 2.dp else 10.dp),
                ) {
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
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${formatTime(position)} / ${formatTime(duration)}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                muted = !muted
                                player.volume = if (muted) 0f else 1f
                            }, modifier = Modifier.size(if (compactLandscape) 40.dp else 48.dp)) {
                                Icon(
                                    if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    "Mute",
                                    tint = Color.White,
                                )
                            }
                            Box {
                                TextButton(onClick = { speedMenu = true }) {
                                    Text("${"%.2f".format(speed).trimEnd('0').trimEnd('.')}×", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                                DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { rate ->
                                        DropdownMenuItem(
                                            text = { Text("${rate}×") },
                                            onClick = {
                                                speed = rate
                                                player.playbackParameters = PlaybackParameters(rate)
                                                speedMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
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
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    ImmersiveViewerMode()

    var position by remember(player) { mutableLongStateOf(0L) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(0f) }
    var repeatOne by remember(player) { mutableStateOf(player.repeatMode == Player.REPEAT_MODE_ONE) }
    var shuffle by remember(player) { mutableStateOf(player.shuffleModeEnabled) }
    var speed by remember(player) { mutableFloatStateOf(player.playbackParameters.speed) }
    var speedMenu by remember { mutableStateOf(false) }
    val artwork = remember(artworkBytes) {
        artworkBytes?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
    }
    val cs = MaterialTheme.colorScheme
    val trackTitle = File(path).nameWithoutExtension
    val trackFormat = File(path).extension.uppercase().ifBlank { "AUDIO" }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) { duration = player.duration.coerceAtLeast(0L) }
            override fun onRepeatModeChanged(repeatMode: Int) { repeatOne = repeatMode == Player.REPEAT_MODE_ONE }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { shuffle = shuffleModeEnabled }
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) { speed = playbackParameters.speed }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            if (!dragging) position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            playing = player.isPlaying
            delay(300)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF171719))) {
        val compactLandscape = maxWidth > maxHeight && maxHeight < 500.dp
        if (artwork != null) {
            Image(
                bitmap = artwork,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(34.dp),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF55545A), Color(0xFF171719)))))
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.48f),
                    0.48f to Color.Black.copy(alpha = 0.78f),
                    1f to Color.Black.copy(alpha = 0.92f),
                ),
            ),
        )

        if (compactLandscape) {
            val landscapeArtworkSize = minOf(maxHeight * 0.48f, maxWidth * 0.19f).coerceIn(72.dp, 176.dp)
            Row(
                Modifier.fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    Modifier.weight(0.42f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                        }
                        Text(
                            File(path).parentFile?.name ?: "Albums",
                            Modifier.weight(1f),
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(onClick = onShare) {
                            Icon(Icons.Default.Share, "Share", tint = Color.White)
                        }
                    }
                    Surface(
                        modifier = Modifier.size(landscapeArtworkSize),
                        shape = RoundedCornerShape(22.dp),
                        color = Color.White.copy(alpha = 0.12f),
                        shadowElevation = 12.dp,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (artwork != null) {
                                Image(bitmap = artwork, contentDescription = "Album artwork", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            } else {
                                Icon(Icons.Default.MusicNote, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(56.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(trackTitle, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    Text(trackFormat, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelMedium)
                }
                Surface(
                    modifier = Modifier.weight(0.58f).fillMaxHeight(),
                    shape = RoundedCornerShape(22.dp),
                    color = cs.surface.copy(alpha = 0.96f),
                    shadowElevation = 16.dp,
                ) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(trackTitle, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Now playing · $trackFormat", style = MaterialTheme.typography.labelMedium, color = cs.primary, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(4.dp))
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
                            colors = SliderDefaults.colors(thumbColor = Color(0xFFE95D87), activeTrackColor = Color(0xFFE95D87)),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatTime(position), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                            Text("-${formatTime((duration - position).coerceAtLeast(0L))}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                repeatOne = !repeatOne
                                player.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                            }) {
                                Icon(if (repeatOne) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat", tint = if (repeatOne) Color(0xFFE95D87) else cs.onSurfaceVariant)
                            }
                            IconButton(onClick = onPrevious, enabled = canPrevious) {
                                Icon(Icons.Default.SkipPrevious, "Previous", modifier = Modifier.size(26.dp))
                            }
                            FilledIconButton(
                                onClick = { if (player.isPlaying) player.pause() else player.play() },
                                modifier = Modifier.size(52.dp),
                                shape = CircleShape,
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFE95D87)),
                            ) {
                                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", modifier = Modifier.size(28.dp), tint = Color.White)
                            }
                            IconButton(onClick = onNext, enabled = canNext) {
                                Icon(Icons.Default.SkipNext, "Next", modifier = Modifier.size(26.dp))
                            }
                            Box {
                                IconButton(onClick = { speedMenu = true }) {
                                    Text("${"%.2f".format(speed).trimEnd('0').trimEnd('.')}×", color = cs.onSurfaceVariant, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                }
                                DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                                    listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { rate ->
                                        DropdownMenuItem(text = { Text("${rate}×") }, onClick = {
                                            speed = rate
                                            player.playbackParameters = PlaybackParameters(rate)
                                            speedMenu = false
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
        val artworkSize = if (compactLandscape) minOf(maxWidth * 0.22f, maxHeight * 0.19f).coerceIn(64.dp, 140.dp) else minOf(maxWidth * 0.58f, maxHeight * 0.25f).coerceIn(76.dp, 250.dp)
        Column(
            Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = if (compactLandscape) 12.dp else 24.dp).statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Text(
                    File(path).parentFile?.name ?: "Albums",
                    Modifier.weight(1f),
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onShare) { Icon(Icons.Default.Share, "Share", tint = Color.White) }
            }
            Spacer(Modifier.height(if (compactLandscape) 3.dp else 12.dp))
            Surface(
                modifier = Modifier.size(artworkSize),
                shape = RoundedCornerShape(28.dp),
                color = Color.White.copy(alpha = 0.12f),
                shadowElevation = 18.dp,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (artwork != null) {
                        Image(bitmap = artwork, contentDescription = "Album artwork", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        Icon(Icons.Default.MusicNote, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(76.dp))
                    }
                }
            }
            Spacer(Modifier.height(if (compactLandscape) 4.dp else 16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(trackTitle, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(trackFormat, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelMedium)
                }
                IconButton(onClick = {
                    shuffle = !shuffle
                    player.shuffleModeEnabled = shuffle
                }) {
                    Icon(Icons.Default.Shuffle, "Shuffle", tint = if (shuffle) Color(0xFFFF6B91) else Color.White.copy(alpha = 0.78f))
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).heightIn(max = maxHeight * if (compactLandscape) 0.53f else 0.48f),
            shape = RoundedCornerShape(topStart = if (compactLandscape) 20.dp else 30.dp, topEnd = if (compactLandscape) 20.dp else 30.dp),
            color = cs.surface,
            shadowElevation = 20.dp,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = if (compactLandscape) 12.dp else 20.dp, end = if (compactLandscape) 12.dp else 20.dp, top = if (compactLandscape) 5.dp else 10.dp, bottom = if (compactLandscape) 6.dp else 54.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.width(38.dp).height(4.dp).clip(CircleShape).background(cs.onSurface.copy(alpha = 0.35f)))
                Spacer(Modifier.height(if (compactLandscape) 4.dp else 12.dp))
                Text(trackTitle, style = MaterialTheme.typography.titleLarge, color = cs.onSurface, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Now playing · $trackFormat", style = MaterialTheme.typography.bodyMedium, color = cs.primary, textAlign = TextAlign.Center, maxLines = 1)
                Spacer(Modifier.height(if (compactLandscape) 2.dp else 10.dp))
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
                    colors = SliderDefaults.colors(thumbColor = Color(0xFFE95D87), activeTrackColor = Color(0xFFE95D87)),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(position), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    Text("-${formatTime((duration - position).coerceAtLeast(0L))}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
                Spacer(Modifier.height(if (compactLandscape) 2.dp else 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        repeatOne = !repeatOne
                        player.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    }) {
                        Icon(if (repeatOne) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat", tint = if (repeatOne) Color(0xFFE95D87) else cs.onSurfaceVariant)
                    }
                    IconButton(onClick = onPrevious, enabled = canPrevious, modifier = Modifier.size(if (compactLandscape) 42.dp else 48.dp)) {
                        Icon(Icons.Default.SkipPrevious, "Previous", modifier = Modifier.size(30.dp))
                    }
                    FilledIconButton(
                        onClick = { if (player.isPlaying) player.pause() else player.play() },
                        modifier = Modifier.size(if (compactLandscape) 50.dp else 60.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFE95D87)),
                    ) {
                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", modifier = Modifier.size(if (compactLandscape) 26.dp else 32.dp), tint = Color.White)
                    }
                    IconButton(onClick = onNext, enabled = canNext, modifier = Modifier.size(if (compactLandscape) 42.dp else 48.dp)) {
                        Icon(Icons.Default.SkipNext, "Next", modifier = Modifier.size(30.dp))
                    }
                    Box {
                        IconButton(onClick = { speedMenu = true }) {
                            Text("${"%.2f".format(speed).trimEnd('0').trimEnd('.')}×", color = cs.onSurfaceVariant, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        }
                        DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                            listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { rate ->
                                DropdownMenuItem(text = { Text("${rate}×") }, onClick = {
                                    speed = rate
                                    player.playbackParameters = PlaybackParameters(rate)
                                    speedMenu = false
                                })
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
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
