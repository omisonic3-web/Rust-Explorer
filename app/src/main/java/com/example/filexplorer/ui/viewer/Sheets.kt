package com.example.filexplorer.ui.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.filexplorer.domain.model.ArchiveEntry
import com.example.filexplorer.domain.repository.ArchiveRepository
import com.example.filexplorer.util.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ArchiveViewModel @Inject constructor(private val archive: ArchiveRepository) : ViewModel() {
    var entries by mutableStateOf<List<ArchiveEntry>?>(null)
    var error by mutableStateOf<String?>(null)
    private var path: String? = null
    fun load(p: String) {
        if (path == p) return
        path = p
        viewModelScope.launch { archive.listEntries(p).fold({ entries = it.sortedBy { e -> e.name.lowercase() } }, { error = it.message ?: "Cannot read archive" }) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveSheet(path: String, onExtract: (Set<String>?) -> Unit, onDismiss: () -> Unit, vm: ArchiveViewModel = hiltViewModel()) {
    LaunchedEffect(path) { vm.load(path) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding()) {
            Text(File(path).name, style = MaterialTheme.typography.titleLarge)
            val entries = vm.entries
            when {
                vm.error != null -> Text(vm.error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
                entries == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp))
                else -> {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(entries, key = { it.name }) { e ->
                            Row(Modifier.fillMaxWidth().clickable(enabled = !e.isDirectory) { selected = if (e.name in selected) selected - e.name else selected + e.name }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(e.name in selected, null, enabled = !e.isDirectory)
                                Icon(if (e.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile, null, Modifier.padding(horizontal = 8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(e.name, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                                    if (!e.isDirectory && e.sizeBytes >= 0) Text(formatBytes(e.sizeBytes), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        OutlinedButton(enabled = selected.isNotEmpty(), onClick = { onExtract(selected) }) { Text("Extract ${selected.size} selected") }
                        Button(onClick = { onExtract(null) }) { Text("Extract all") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaPreviewSheet(path: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val player = remember(path) { ExoPlayer.Builder(ctx).build().apply { setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(File(path)))); prepare(); playWhenReady = true } }
    DisposableEffect(player) { onDispose { player.release() } }   // always release the decoder when the sheet goes away
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(16.dp).navigationBarsPadding()) {
            Text(File(path).name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            AndroidView(factory = { c -> PlayerView(c).apply { this.player = player; useController = true; controllerShowTimeoutMs = 0 } },
                modifier = Modifier.fillMaxWidth().height(260.dp).padding(top = 12.dp))
        }
    }
}
