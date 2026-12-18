package com.example.filexplorer.ui.dashboard

import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import kotlinx.coroutines.joinAll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.filexplorer.ui.theme.FrostedPalette
import com.example.filexplorer.ui.theme.FrostedSurface
import com.example.filexplorer.ui.theme.LocalIsFrostedSkin
import com.example.filexplorer.ui.theme.LocalIsRustTechSkin
import com.example.filexplorer.ui.theme.RustTechPalette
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
fun DashboardScreen(
    onBrowse: (BrowseTarget) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    vm: DashboardViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val s = state as? DashboardUiState.Ready ?: run { Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }; return }
    val isFrosted = LocalIsFrostedSkin.current
    val isRustTech = LocalIsRustTechSkin.current
    val root = s.volumes.firstOrNull()?.rootPath ?: "/storage/emulated/0"
    val tiles = listOf(
        Tile("Documents", Icons.Default.Description, BrowseTarget.Category(FileCategory.DOCUMENTS, root)),
        Tile("Videos", Icons.Default.Movie, BrowseTarget.Category(FileCategory.VIDEOS, root)),
        Tile("Downloads", Icons.Default.Download, BrowseTarget.Folder("$root/${Environment.DIRECTORY_DOWNLOADS}")),
        Tile("APKs", Icons.Default.Android, BrowseTarget.Category(FileCategory.APKS, root)),
        Tile("Images", Icons.Default.Image, BrowseTarget.Category(FileCategory.IMAGES, root)),
        Tile("Audio", Icons.Default.MusicNote, BrowseTarget.Category(FileCategory.AUDIO, root)),
        Tile("Recent", Icons.Default.History, BrowseTarget.Recents),
        Tile("Favorites", Icons.Default.Star, BrowseTarget.Favorites),
        Tile("Trash (${s.trashCount})", Icons.Default.Delete, BrowseTarget.Trash),
    )
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<RemoteAccount?>(null) }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.statusBarsPadding()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            if (isFrosted) {
                FrostedDashboardHeader(
                    onBrowseRoot = { onBrowse(BrowseTarget.Folder(root)) },
                    onOpenSearch = onOpenSearch,
                    onOpenSettings = onOpenSettings,
                )
            } else if (isRustTech) {
                RustTechDashboardHeader(
                    onOpenSearch = onOpenSearch,
                    onOpenSettings = onOpenSettings,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            shape = RoundedCornerShape(13.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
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
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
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
        }
        if (isRustTech) {
            items(s.volumes, key = { it.id }) { v ->
                RustTechTelemetryCard(v, s.breakdowns[v.id], onBrowse)
            }
            item {
                RustTechBracketChips(tiles = tiles, onBrowse = onBrowse)
            }
            item {
                Text(
                    "SYS://$root/",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = RustTechPalette.TextSecondary,
                )
            }
        } else if (!isFrosted) {
            item { Text("STORAGE VOLUMES", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            items(s.volumes, key = { it.id }) { v -> VolumeCard(v, s.breakdowns[v.id], onBrowse) }
            item { Text("Quick access", style = MaterialTheme.typography.titleMedium) }
            items(tiles.chunked(2)) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { t -> TileButton(t, Modifier.weight(1f)) { onBrowse(t.target) } }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        } else {
            item {
                FrostedQuickAccessGrid(
                    tiles = tiles.take(4),
                    onBrowse = onBrowse,
                )
            }
            items(s.volumes, key = { it.id }) { v ->
                FrostedMemoryStatusCard(v, s.breakdowns[v.id], onBrowse)
            }
            item { Text("More categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            items(tiles.drop(4).chunked(2)) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { t -> TileButton(t, Modifier.weight(1f)) { onBrowse(t.target) } }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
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
    val isFrosted = LocalIsFrostedSkin.current
    val accent = when (t.label.substringBefore(" ")) {
        "Videos" -> if (isFrosted) FrostedPalette.AccentBlue else cs.tertiary
        "Audio" -> if (isFrosted) FrostedPalette.AccentAmber else cs.secondary
        "Images" -> if (isFrosted) FrostedPalette.AccentRust else Color(0xFFB88A42)
        "APKs" -> if (isFrosted) FrostedPalette.AccentMint else Color(0xFF4F987B)
        "Downloads" -> if (isFrosted) FrostedPalette.AccentBlue else Color(0xFF6488C5)
        "Documents" -> if (isFrosted) FrostedPalette.AccentOrange else cs.primary
        "Trash" -> cs.error
        else -> cs.primary
    }
    Card(
        onClick = onClick,
        modifier = modifier.heightIn(min = if (isFrosted) 82.dp else 94.dp),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isFrosted) FrostedPalette.GlassSurface else cs.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, if (isFrosted) FrostedPalette.GlassBorder else cs.outlineVariant.copy(alpha = 0.75f)),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isFrosted) 2.dp else 1.dp),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(14.dp),
                color = accent.copy(alpha = if (cs.background == Color.Black) 0.22f else 0.14f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(t.icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(t.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text("Browse files", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = "Open ${t.label}",
                tint = cs.onSurfaceVariant.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun FrostedDashboardHeader(
    onBrowseRoot: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FrostedSurface(
                modifier = Modifier.size(44.dp).clickable(onClick = onBrowseRoot),
                shape = CircleShape,
                color = FrostedPalette.GlassSurfaceElevated,
                elevation = 3.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.GridView, contentDescription = "Browse", tint = FrostedPalette.TextPrimary, modifier = Modifier.size(20.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                FrostedSurface(
                    modifier = Modifier.size(44.dp).clickable(onClick = onOpenSettings),
                    shape = CircleShape,
                    color = FrostedPalette.GlassSurfaceElevated,
                    elevation = 3.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Tune, contentDescription = "Settings", tint = FrostedPalette.TextPrimary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "My storage",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = FrostedPalette.TextPrimary,
            )
            FrostedSurface(
                shape = CircleShape,
                color = FrostedPalette.GlassSurfaceElevated,
                elevation = 1.dp,
            ) {
                Text(
                    "Rust Explorer",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = FrostedPalette.TextSecondary,
                )
            }
        }
        FrostedSurface(
            modifier = Modifier.fillMaxWidth().height(50.dp).clickable(onClick = onOpenSearch),
            shape = RoundedCornerShape(25.dp),
            color = FrostedPalette.GlassSurface,
            elevation = 2.dp,
        ) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = FrostedPalette.TextSecondary, modifier = Modifier.size(20.dp))
                Text("Search files, folders...", style = MaterialTheme.typography.bodyMedium, color = FrostedPalette.TextSecondary)
            }
        }
    }
}

@Composable
private fun FrostedQuickAccessGrid(tiles: List<Tile>, onBrowse: (BrowseTarget) -> Unit) {
    FrostedSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = FrostedPalette.GlassSurfaceSubtle,
        elevation = 2.dp,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { t ->
                        val (accent, badgeBg) = when (t.label.substringBefore(" ")) {
                            "Documents" -> FrostedPalette.AccentOrange to FrostedPalette.AccentOrangeSoft
                            "Videos" -> FrostedPalette.AccentBlue to FrostedPalette.AccentBlueSoft
                            "Downloads" -> FrostedPalette.AccentRust to FrostedPalette.AccentRustSoft
                            "APKs" -> FrostedPalette.AccentMint to FrostedPalette.AccentMintSoft
                            else -> FrostedPalette.AccentOrange to FrostedPalette.AccentOrangeSoft
                        }
                        FrostedSurface(
                            modifier = Modifier.weight(1f).clickable { onBrowse(t.target) },
                            shape = RoundedCornerShape(20.dp),
                            color = FrostedPalette.GlassSurfaceElevated,
                            elevation = 2.dp,
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(40.dp),
                                    shape = RoundedCornerShape(13.dp),
                                    color = badgeBg,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(t.icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(t.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, color = FrostedPalette.TextPrimary)
                                    Text("Tap to open", style = MaterialTheme.typography.labelSmall, color = FrostedPalette.TextSecondary, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FrostedMemoryStatusCard(v: StorageVolumeInfo, b: StorageBreakdown?, onBrowse: (BrowseTarget) -> Unit) {
    val total = v.totalBytes.coerceAtLeast(1).toFloat()
    val usedRatio = (v.usedBytes / total).coerceIn(0f, 1f)
    val usedPercent = (usedRatio * 100).toInt()
    val palette = mapOf(
        FileCategory.IMAGES to FrostedPalette.AccentOrange,
        FileCategory.VIDEOS to FrostedPalette.AccentBlue,
        FileCategory.AUDIO to FrostedPalette.AccentAmber,
        FileCategory.DOCUMENTS to FrostedPalette.AccentRust,
        FileCategory.APKS to FrostedPalette.AccentMint,
        FileCategory.ARCHIVES to Color(0xFF8C7AE6),
        FileCategory.OTHER to FrostedPalette.TextSecondary,
    )
    FrostedSurface(
        modifier = Modifier.fillMaxWidth().clickable { onBrowse(BrowseTarget.Folder(v.rootPath)) },
        shape = RoundedCornerShape(28.dp),
        color = FrostedPalette.GlassSurfaceElevated,
        elevation = 4.dp,
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FrostedSurface(
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = Color.White,
                    elevation = 1.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (v.isRemovable) Icons.Default.SdCard else Icons.Default.Storage,
                            contentDescription = null,
                            tint = FrostedPalette.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (v.isRemovable) v.label else "Memory status",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = FrostedPalette.TextPrimary,
                    )
                }
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = CircleShape,
                    color = Color(0xFFF1F2F7),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.NorthEast, contentDescription = "Open storage", tint = FrostedPalette.TextPrimary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Box(
                modifier = Modifier.fillMaxWidth().height(170.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Canvas(modifier = Modifier.fillMaxWidth().height(155.dp).padding(horizontal = 18.dp)) {
                    val strokeWidth = 18.dp.toPx()
                    val diameter = (size.width - strokeWidth).coerceAtMost((size.height - strokeWidth) * 1.95f)
                    val topLeft = Offset((size.width - diameter) / 2f, strokeWidth / 2f)
                    val arcSize = Size(diameter, diameter)
                    val startAngle = 188f
                    val totalSweep = 164f

                    // Track
                    drawArc(
                        color = Color(0xFFEAEBF3),
                        startAngle = startAngle,
                        sweepAngle = totalSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )

                    // Segmented active arcs (Orange, Amber, Periwinkle Blue)
                    val activeSweep = (totalSweep * usedRatio).coerceAtLeast(18f)
                    val seg1 = (activeSweep * 0.48f)
                    val seg2 = (activeSweep * 0.28f)
                    val seg3 = (activeSweep * 0.24f)
                    val gap = 9f

                    if (seg1 > 4f) {
                        drawArc(
                            color = FrostedPalette.AccentOrange,
                            startAngle = startAngle,
                            sweepAngle = (seg1 - gap / 2f).coerceAtLeast(2f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                    }
                    if (seg2 > 4f) {
                        drawArc(
                            color = FrostedPalette.AccentAmber,
                            startAngle = startAngle + seg1 + gap / 2f,
                            sweepAngle = (seg2 - gap).coerceAtLeast(2f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                    }
                    if (seg3 > 4f) {
                        drawArc(
                            color = FrostedPalette.AccentBlue,
                            startAngle = startAngle + seg1 + seg2 + gap / 2f,
                            sweepAngle = (seg3 - gap / 2f).coerceAtLeast(2f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    Text(
                        "$usedPercent%",
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = FrostedPalette.TextPrimary,
                    )
                    Text(
                        "${formatBytes(v.usedBytes)} of ${formatBytes(v.totalBytes)} used",
                        style = MaterialTheme.typography.bodySmall,
                        color = FrostedPalette.TextPrimary.copy(alpha = 0.8f),
                    )
                    Text(
                        "Rust Engine Optimized",
                        style = MaterialTheme.typography.labelSmall,
                        color = FrostedPalette.TextSecondary,
                    )
                }
            }

            if (b == null) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = FrostedPalette.AccentOrange,
                    trackColor = Color(0xFFEAEBF3),
                )
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FileCategory.values().forEach { c ->
                        val bytes = b.bytesByCategory[c] ?: 0L
                        if (bytes > 0) AssistChip(
                            onClick = { onBrowse(BrowseTarget.Category(c, v.rootPath)) },
                            label = { Text("${c.name.lowercase().replaceFirstChar { it.uppercase() }} · ${formatBytes(bytes)}") },
                            leadingIcon = { Box(Modifier.size(8.dp).background(palette.getValue(c), CircleShape)) },
                        )
                    }
                }
            }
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

@Composable
private fun RustTechDashboardHeader(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "RUST EXPLORER // v2.4.0",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = RustTechPalette.TextPrimary,
                )
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color(0xFF28140C),
                    border = BorderStroke(1.dp, RustTechPalette.AccentOrange.copy(alpha = 0.55f)),
                ) {
                    Text(
                        "CORE: RUST // JETPACK COMPOSE",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = RustTechPalette.AccentOrange,
                    )
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Tune, contentDescription = "Settings", tint = RustTechPalette.TextSecondary)
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().height(44.dp).clickable(onClick = onOpenSearch),
            shape = RoundedCornerShape(8.dp),
            color = RustTechPalette.CardSurface,
            border = BorderStroke(1.dp, RustTechPalette.CardBorder),
        ) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = RustTechPalette.TextSecondary, modifier = Modifier.size(18.dp))
                Text(
                    "SEARCH FILE SYSTEM...",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = RustTechPalette.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun RustTechTelemetryCard(v: StorageVolumeInfo, b: StorageBreakdown?, onBrowse: (BrowseTarget) -> Unit) {
    val total = v.totalBytes.coerceAtLeast(1).toFloat()
    val usedRatio = (v.usedBytes / total).coerceIn(0f, 1f)
    val usedPercent = (usedRatio * 100f)
    val totalFiles = b?.bytesByCategory?.values?.sum()?.let { formatBytes(it) } ?: "SCANNING..."

    Surface(
        modifier = Modifier.fillMaxWidth().clickable { onBrowse(BrowseTarget.Folder(v.rootPath)) },
        shape = RoundedCornerShape(10.dp),
        color = RustTechPalette.CardSurface,
        border = BorderStroke(1.dp, RustTechPalette.CardBorder),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (v.isRemovable) "Removable Telemetry Card" else "Real-time Telemetry Card",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = RustTechPalette.TextPrimary,
            )
            Text(
                "VOLUME: ${v.label.uppercase()} // CATEGORIZED: $totalFiles",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = RustTechPalette.TextSecondary,
            )
            Canvas(Modifier.fillMaxWidth().height(76.dp)) {
                val cols = 8
                val rows = 4
                for (i in 0..cols) {
                    val x = size.width * i / cols
                    drawLine(RustTechPalette.GridLine, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                }
                for (j in 0..rows) {
                    val y = size.height * j / rows
                    drawLine(RustTechPalette.GridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                val orangePts = listOf(0.72f, 0.58f, 0.65f, 0.30f, 0.62f, 0.45f, 0.52f, 0.18f, 0.56f, 0.48f, 0.68f)
                val cyanPts = listOf(0.68f, 0.74f, 0.52f, 0.64f, 0.48f, 0.70f, 0.55f, 0.66f, 0.42f, 0.72f, 0.58f)
                fun buildWave(pts: List<Float>): Path = Path().apply {
                    pts.forEachIndexed { idx, p ->
                        val x = size.width * idx / (pts.size - 1)
                        val y = size.height * p
                        if (idx == 0) moveTo(x, y) else {
                            val prevX = size.width * (idx - 1) / (pts.size - 1)
                            val prevY = size.height * pts[idx - 1]
                            cubicTo((prevX + x) / 2f, prevY, (prevX + x) / 2f, y, x, y)
                        }
                    }
                }
                drawPath(buildWave(cyanPts), color = RustTechPalette.AccentCyan, style = Stroke(width = 2.dp.toPx()))
                drawPath(buildWave(orangePts), color = RustTechPalette.AccentOrange, style = Stroke(width = 2.5.dp.toPx()))
            }
            Box(Modifier.fillMaxWidth().height(4.dp).background(Color(0xFF1F2630), CircleShape)) {
                Box(Modifier.fillMaxWidth(usedRatio).fillMaxHeight().background(RustTechPalette.AccentOrange, CircleShape))
            }
            Text(
                "${if (v.isRemovable) "EXT" else "INTERNAL"} // ${formatBytes(v.usedBytes)} / ${formatBytes(v.totalBytes)} [${"%.1f".format(usedPercent)}%]",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = RustTechPalette.TextPrimary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RustTechBracketChips(tiles: List<Tile>, onBrowse: (BrowseTarget) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tiles.forEach { t ->
            Surface(
                modifier = Modifier.clickable { onBrowse(t.target) },
                shape = RoundedCornerShape(6.dp),
                color = RustTechPalette.CardSurface,
                border = BorderStroke(1.dp, RustTechPalette.CardBorder),
            ) {
                Text(
                    "[ ${t.label.substringBefore(" ").uppercase()} ]",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = RustTechPalette.TextPrimary,
                )
            }
        }
    }
}
