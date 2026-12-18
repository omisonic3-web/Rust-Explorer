package com.example.filexplorer.ui.dashboard

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import kotlinx.coroutines.joinAll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.filexplorer.data.local.toFileItem
import com.example.filexplorer.domain.model.*
import com.example.filexplorer.domain.repository.LibraryRepository
import com.example.filexplorer.domain.repository.RemoteAccountRepository
import com.example.filexplorer.domain.repository.StorageRepository
import com.example.filexplorer.domain.repository.TrashRepository
import com.example.filexplorer.ui.components.StorageBar
import com.example.filexplorer.ui.components.iconFor
import com.example.filexplorer.util.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

sealed interface DashboardUiState {
    data object Loading : DashboardUiState
    data class Ready(
        val volumes: List<StorageVolumeInfo>,
        val breakdowns: Map<String, StorageBreakdown>,   // filled in progressively as each scan completes
        val pinned: List<FileItem>,
        val trashCount: Int,
        val servers: List<RemoteAccount>,
    ) : DashboardUiState
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val repo: StorageRepository,
    library: LibraryRepository,
    trash: TrashRepository,
    private val remotes: RemoteAccountRepository,
) : ViewModel() {
    private val breakdowns = MutableStateFlow<Map<String, StorageBreakdown>>(emptyMap())
    private val volumes = MutableStateFlow<List<StorageVolumeInfo>?>(null)
    val refreshing = MutableStateFlow(false)

    val state: StateFlow<DashboardUiState> = combine(volumes, breakdowns, library.pinned(), trash.observe(), remotes.observe()) { v, b, pins, t, servers ->
        if (v == null) DashboardUiState.Loading
        else DashboardUiState.Ready(v, b, pins.map(::File).filter { it.exists() }.map { it.toFileItem() }, t.size, servers)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState.Loading)

    init { refresh() }

    suspend fun addServer(server: NewRemoteServer): Result<Unit> = remotes.add(server).map { }
    fun removeServer(id: String) = viewModelScope.launch { remotes.remove(id) }

    fun refresh() = viewModelScope.launch {
        refreshing.value = true
        val v = repo.volumes(); volumes.value = v
        v.map { vol -> launch { breakdowns.update { it + (vol.id to repo.breakdown(vol)) } } }.joinAll()
        refreshing.value = false
    }
}

private data class Tile(val label: String, val icon: ImageVector, val target: BrowseTarget)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(onBrowse: (BrowseTarget) -> Unit, vm: DashboardViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val s = state as? DashboardUiState.Ready ?: run { Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }; return }
    val root = s.volumes.firstOrNull()?.rootPath ?: "/storage/emulated/0"
    val tiles = listOf(
        Tile("Recent", Icons.Default.History, BrowseTarget.Recents), Tile("Favorites", Icons.Default.Star, BrowseTarget.Favorites),
        Tile("Downloads", Icons.Default.Download, BrowseTarget.Folder("$root/${Environment.DIRECTORY_DOWNLOADS}")),
        Tile("Images", Icons.Default.Image, BrowseTarget.Category(FileCategory.IMAGES, root)), Tile("Videos", Icons.Default.Movie, BrowseTarget.Category(FileCategory.VIDEOS, root)),
        Tile("Audio", Icons.Default.MusicNote, BrowseTarget.Category(FileCategory.AUDIO, root)), Tile("Documents", Icons.Default.Description, BrowseTarget.Category(FileCategory.DOCUMENTS, root)),
        Tile("APKs", Icons.Default.Android, BrowseTarget.Category(FileCategory.APKS, root)), Tile("Trash (${s.trashCount})", Icons.Default.Delete, BrowseTarget.Trash),
    )
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<RemoteAccount?>(null) }
    val scope = rememberCoroutineScope()
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.statusBarsPadding()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(13.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderSpecial,
                            contentDescription = "Rust Explorer",
                            modifier = Modifier.padding(4.dp).size(42.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("My storage", style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface)
                            Surface(
                                shape = androidx.compose.foundation.shape.CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Text("Rust Explorer", modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Text("YOUR FILES  ·  READY TO EXPLORE", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("LOCAL", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("SYSTEM OVERVIEW", style = MaterialTheme.typography.labelLarge)
                            Text("${s.volumes.size} storage volume(s) detected", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Default.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        item { Text("STORAGE VOLUMES", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
        items(s.volumes, key = { it.id }) { v -> VolumeCard(v, s.breakdowns[v.id], onBrowse) }
        item { Text("Quick access", style = MaterialTheme.typography.titleMedium) }
        items(tiles.chunked(2)) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { t -> TileButton(t, Modifier.weight(1f)) { onBrowse(t.target) } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Servers", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton({ showAdd = true }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Add server") }
            }
        }
        if (s.servers.isEmpty()) item { Text("Connect to Nextcloud / WebDAV or a Windows / Samba / NAS share (SMB).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(s.servers, key = { it.id }) { a ->
            ListItem({ Text(a.name) }, Modifier.clickable { onBrowse(BrowseTarget.Remote(a.id, "/")) },
                leadingContent = { Icon(if (a.protocol == RemoteProtocol.SMB) Icons.Default.Dns else Icons.Default.Cloud, null) },
                supportingContent = { Text(if (a.protocol == RemoteProtocol.SMB) "smb://${a.url}/${a.share}" else a.url, maxLines = 1) },
                trailingContent = { IconButton({ removing = a }) { Icon(Icons.Default.Delete, "Remove server") } })
        }
        if (s.pinned.isNotEmpty()) {
            item { Text("Pinned", style = MaterialTheme.typography.titleMedium) }
            items(s.pinned, key = { it.path }) { p ->
                ListItem({ Text(p.name) }, Modifier.clickable { onBrowse(if (p.isDirectory) BrowseTarget.Folder(p.path) else BrowseTarget.Folder(p.parent)) },
                    leadingContent = { Icon(iconFor(p), null) }, supportingContent = { Text(p.parent) })
            }
        }
    }
    }
    if (showAdd) AddServerDialog(onDismiss = { showAdd = false }, onAdd = { srv -> vm.addServer(srv).also { if (it.isSuccess) showAdd = false } })
    removing?.let { a ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remove ${a.name}?") },
            text = { Text("The saved login is deleted from this device. Files on the server are not touched.") },
            confirmButton = { TextButton({ vm.removeServer(a.id); removing = null }) { Text("Remove") } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } })
    }
}

@Composable
private fun AddServerDialog(onDismiss: () -> Unit, onAdd: suspend (NewRemoteServer) -> Result<Unit>) {
    var protocol by remember { mutableStateOf(RemoteProtocol.WEBDAV) }
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("https://") }
    var share by remember { mutableStateOf("") }
    var domain by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var insecure by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val isSmb = protocol == RemoteProtocol.SMB
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Add server") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!isSmb, { protocol = RemoteProtocol.WEBDAV; if (address.isEmpty()) address = "https://" }, { Text("WebDAV") })
                    FilterChip(isSmb, { protocol = RemoteProtocol.SMB; if (address.startsWith("http")) address = "" }, { Text("SMB / Windows share") })
                }
                OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true)
                OutlinedTextField(address, { address = it }, singleLine = true,
                    label = { Text(if (isSmb) "Host or IP" else "Server address") },
                    supportingText = { Text(if (isSmb) "e.g. 192.168.1.10 or nas.local" else "Nextcloud: https://host/remote.php/dav/files/USER/") })
                if (isSmb) {
                    OutlinedTextField(share, { share = it }, label = { Text("Share name") }, singleLine = true, supportingText = { Text("e.g. Public, Media, home") })
                    OutlinedTextField(domain, { domain = it }, label = { Text("Domain (optional)") }, singleLine = true)
                }
                OutlinedTextField(user, { user = it }, label = { Text(if (isSmb) "Username (empty = guest)" else "Username") }, singleLine = true)
                OutlinedTextField(pass, { pass = it }, label = { Text(if (isSmb) "Password" else "Password / app password") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                if (!isSmb && address.trim().startsWith("http://", ignoreCase = true)) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(insecure, { insecure = it }); Text("Allow insecure HTTP (password is sent unencrypted)", style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            val ready = if (isSmb) address.isNotBlank() && share.isNotBlank() else address.length > 8 && user.isNotBlank() && pass.isNotEmpty()
            TextButton(enabled = !busy && ready, onClick = {
                busy = true; error = null
                scope.launch {
                    onAdd(NewRemoteServer(protocol, name, address, user, pass, insecure, share, domain)).onFailure { error = it.message ?: "Could not connect" }
                    busy = false
                }
            }) { Text("Connect") }
        },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text("Cancel") } })
}

@Composable
private fun TileButton(t: Tile, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val accent = when (t.label.substringBefore(" ")) {
        "Videos" -> cs.tertiary
        "Audio" -> cs.secondary
        "Images" -> Color(0xFFB88A42)
        "APKs" -> Color(0xFF4F987B)
        "Downloads" -> Color(0xFF6488C5)
        "Documents" -> cs.primary
        "Trash" -> cs.error
        else -> cs.primary
    }
    Card(
        onClick = onClick,
        modifier = modifier.heightIn(min = 94.dp),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
        border = androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.75f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = MaterialTheme.shapes.large,
                color = accent.copy(alpha = if (cs.background == Color.Black) 0.22f else 0.13f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(t.icon, contentDescription = null, tint = accent, modifier = Modifier.size(23.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(t.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text("Browse files", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = "Open ${t.label}",
                tint = cs.onSurfaceVariant.copy(alpha = 0.7f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VolumeCard(v: StorageVolumeInfo, b: StorageBreakdown?, onBrowse: (BrowseTarget) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val palette = mapOf(
        FileCategory.IMAGES to cs.primary, FileCategory.VIDEOS to cs.tertiary, FileCategory.AUDIO to cs.secondary,
        FileCategory.DOCUMENTS to cs.error, FileCategory.APKS to cs.inversePrimary, FileCategory.ARCHIVES to cs.outline, FileCategory.OTHER to cs.onSurfaceVariant,
    )
    val total = v.totalBytes.coerceAtLeast(1).toFloat()
    val usedRatio = (v.usedBytes / total).coerceIn(0f, 1f)
    val usedPercent = (usedRatio * 100).toInt()
    val almostFull = usedRatio >= 0.9f
    Card(
        Modifier.fillMaxWidth().clickable { onBrowse(BrowseTarget.Folder(v.rootPath)) },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
        border = androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.8f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = cs.primary.copy(alpha = 0.12f),
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (v.isRemovable) Icons.Default.SdCard else Icons.Default.PhoneAndroid,
                            contentDescription = null, tint = cs.primary)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(v.label, style = MaterialTheme.typography.titleMedium)
                    Text(if (v.isRemovable) "REMOVABLE STORAGE" else "INTERNAL STORAGE",
                        style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
                Surface(
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = if (almostFull) cs.errorContainer else cs.secondaryContainer,
                ) {
                    Text(
                        if (almostFull) "Almost full" else "$usedPercent% used",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (almostFull) cs.onErrorContainer else cs.onSecondaryContainer,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(formatBytes(v.usedBytes), style = MaterialTheme.typography.headlineSmall,
                        color = cs.onSurface)
                    Spacer(Modifier.width(6.dp))
                    Text("used of ${formatBytes(v.totalBytes)}", style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 3.dp))
                    Spacer(Modifier.weight(1f))
                    Text("${formatBytes(v.freeBytes)} free", style = MaterialTheme.typography.labelLarge,
                        color = if (almostFull) cs.error else cs.primary)
                }
                if (b == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Analyzing storage…", style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant)
                } else {
                    val segs = palette.map { (c, color) ->
                        ((b.bytesByCategory[c] ?: 0L) / total).coerceAtLeast(0f) to color
                    } + ((b.appsAndSystemBytes / total).coerceAtLeast(0f) to cs.surfaceTint.copy(alpha = 0.45f))
                    StorageBar(segs, Modifier.height(12.dp))
                    Text("SPACE BY CATEGORY", style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FileCategory.values().forEach { c ->
                            val bytes = b.bytesByCategory[c] ?: 0L
                            if (bytes > 0) AssistChip(
                                onClick = { onBrowse(BrowseTarget.Category(c, v.rootPath)) },
                                label = { Text("${c.name.lowercase().replaceFirstChar { it.uppercase() }} · ${formatBytes(bytes)}") },
                                leadingIcon = { Box(Modifier.size(9.dp).background(palette.getValue(c), androidx.compose.foundation.shape.CircleShape)) },
                            )
                        }
                        if (b.downloadsBytes > 0) AssistChip(
                            onClick = { onBrowse(BrowseTarget.Folder("${v.rootPath}/${Environment.DIRECTORY_DOWNLOADS}")) },
                            label = { Text("Downloads · ${formatBytes(b.downloadsBytes)}") },
                        )
                        if (b.largeFilesBytes > 0) AssistChip(
                            onClick = { onBrowse(BrowseTarget.LargeFiles(v.rootPath)) },
                            label = { Text("Large files · ${formatBytes(b.largeFilesBytes)}") },
                        )
                        if (b.appsAndSystemBytes > 0) AssistChip(
                            onClick = {},
                            label = { Text("Apps & system · ${formatBytes(b.appsAndSystemBytes)}") },
                        )
                    }
                }
            }
        }
    }
}
