package com.example.filexplorer.ui.viewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    var filter by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val file = remember(path) { File(path) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val entries = vm.entries
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.FolderZip, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(file.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = if (entries != null) {
                        val fileCount = entries.count { !it.isDirectory }
                        val totalSize = entries.filter { !it.isDirectory && it.sizeBytes > 0 }.sumOf { it.sizeBytes }
                        "${file.extension.uppercase()} · $fileCount files · ${formatBytes(totalSize)}"
                    } else {
                        "${file.extension.uppercase()} · ${formatBytes(file.length())}"
                    }
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (entries != null) {
                    val fileNames = remember(entries) { entries.filter { !it.isDirectory }.map { it.name }.toSet() }
                    val allSelected = fileNames.isNotEmpty() && selected.size == fileNames.size
                    IconButton(onClick = { selected = if (allSelected) emptySet() else fileNames }) {
                        Icon(
                            Icons.Default.SelectAll,
                            if (allSelected) "Deselect all" else "Select all",
                            tint = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            when {
                vm.error != null -> Text(vm.error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
                entries == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp))
                else -> {
                    val visible = remember(entries, filter) {
                        if (filter.isBlank()) entries else entries.filter { it.name.contains(filter, ignoreCase = true) }
                    }
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Filter archive entries…") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = {
                            if (filter.isNotEmpty()) IconButton({ filter = "" }) { Icon(Icons.Default.Close, "Clear") }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                    )
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(visible, key = { it.name }) { e ->
                            val isSelected = e.name in selected
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !e.isDirectory) {
                                        selected = if (isSelected) selected - e.name else selected + e.name
                                    },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                ),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (!e.isDirectory) {
                                        Checkbox(isSelected, null)
                                    } else {
                                        Spacer(Modifier.width(12.dp))
                                    }
                                    Icon(
                                        if (e.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                                        null,
                                        modifier = Modifier.padding(horizontal = 8.dp).size(20.dp),
                                        tint = if (e.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                        if (!e.isDirectory && e.sizeBytes >= 0) {
                                            Text(formatBytes(e.sizeBytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        OutlinedButton(
                            enabled = selected.isNotEmpty(),
                            onClick = { onExtract(selected) },
                            shape = CircleShape,
                        ) { Text("Extract ${selected.size} selected") }
                        Button(
                            onClick = { onExtract(null) },
                            shape = CircleShape,
                        ) { Text("Extract all") }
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
