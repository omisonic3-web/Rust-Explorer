package com.example.filexplorer.ui.browser

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.filexplorer.domain.model.*
import com.example.filexplorer.domain.usecase.BatchRenamePlanner
import com.example.filexplorer.ui.components.*
import com.example.filexplorer.ui.theme.LocalIsFrostedSkin
import com.example.filexplorer.ui.theme.LocalIsRustTechSkin
import com.example.filexplorer.ui.viewer.ArchiveSheet
import com.example.filexplorer.ui.viewer.MediaPlayerScreen
import com.example.filexplorer.util.openExternally
import com.example.filexplorer.util.share

private sealed interface Dialog {
    data object NewFolder : Dialog
    data object Rename : Dialog
    data object BatchRename : Dialog
    data object Compress : Dialog
    data object ConfirmDelete : Dialog
    data class Details(val d: FileDetails) : Dialog
    data class Archive(val path: String) : Dialog
    data class Media(val path: String) : Dialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    pendingTarget: BrowseTarget?,
    onTargetConsumed: () -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenText: (String) -> Unit,
    onFolderChanged: (String?) -> Unit = {},
    vm: BrowserViewModel = hiltViewModel(),
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = LocalSnackbar.current
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> -> vm.upload(uris.map { it.toString() }) }

    LaunchedEffect(pendingTarget) { pendingTarget?.let { vm.browse(it); onTargetConsumed() } }
    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            when (e) {
                is BrowserEvent.Message -> snackbar.showSnackbar(e.text)
                is BrowserEvent.OpenImage -> onOpenImage(e.path)
                is BrowserEvent.OpenText -> onOpenText(e.path)
                is BrowserEvent.OpenMedia -> dialog = Dialog.Media(e.path)
                is BrowserEvent.OpenArchive -> dialog = Dialog.Archive(e.path)
                is BrowserEvent.OpenExternal -> openExternally(ctx, e.path)
                is BrowserEvent.Share -> share(ctx, e.paths)
                is BrowserEvent.Details -> dialog = Dialog.Details(e.details)
            }
        }
    }
    val content = state as? BrowserUiState.Content
    LaunchedEffect(state.target) { onFolderChanged((state.target as? BrowseTarget.Folder)?.path) }
    BackHandler(enabled = content?.selection?.isNotEmpty() == true || vm.canGoUp()) { vm.onBack() }

    Scaffold(
        containerColor = if (LocalIsFrostedSkin.current || LocalIsRustTechSkin.current) Color.Transparent else MaterialTheme.colorScheme.background,
        topBar = { BrowserTopBar(state, vm, onNewFolder = { dialog = Dialog.NewFolder }, onUpload = { picker.launch(arrayOf("*/*")) }) },
        bottomBar = {
            if (content != null) AnimatedContent(
                targetState = when { content.selection.isNotEmpty() -> 1; content.clipboard != null -> 2; else -> 0 }, label = "bottom",
            ) { mode ->
                when (mode) {
                    1 -> ContextActionBar(content, vm,
                        onRename = { dialog = if (content.selection.size == 1) Dialog.Rename else Dialog.BatchRename },
                        onCompress = { dialog = Dialog.Compress },
                        onDelete = { dialog = Dialog.ConfirmDelete },
                        onOpenArchive = { vm.selectedArchive()?.let { dialog = Dialog.Archive(it) } })
                    2 -> PasteBar(content.clipboard!!, canPaste = content.isFolder || content.isRemote, onPaste = vm::paste, onCancel = vm::cancelClipboard)
                    else -> Spacer(Modifier.height(0.dp))
                }
            }
        },
    ) { pad ->
        PullToRefreshBox(isRefreshing = state is BrowserUiState.Loading, onRefresh = vm::refresh, modifier = Modifier.padding(pad).fillMaxSize()) {
            when (val s = state) {
                is BrowserUiState.Loading -> Unit   // the pull-to-refresh indicator doubles as the loading spinner
                is BrowserUiState.Error -> EmptyState(Icons.Default.ErrorOutline, s.message,
                    hint = if (s.target is BrowseTarget.Remote) "Check that the server is reachable" else null,
                    actionLabel = "Try again", onAction = vm::refresh, isError = true)
                is BrowserUiState.Content -> {
                    if (s.items.isEmpty() && !s.loadingMore) {
                        val (icon, title, hint) = when (s.target) {
                            is BrowseTarget.Trash -> Triple(Icons.Default.DeleteSweep, "Trash is empty", "Deleted items stay here for 30 days")
                            BrowseTarget.Favorites -> Triple(Icons.Default.StarBorder, "No favorites yet", "Select items and choose Star")
                            BrowseTarget.Recents -> Triple(Icons.Default.History, "Nothing opened recently", null)
                            else -> Triple(Icons.Default.FolderOpen, "This folder is empty", null)
                        }
                        EmptyState(icon, title, hint)
                    } else FileList(s, vm)
                    if (s.loadingMore) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                }
            }
        }
    }

    when (val d = dialog) {
        Dialog.NewFolder -> TextPrompt("New folder", "Folder name", "", onDismiss = { dialog = null }) { vm.createFolder(it); dialog = null }
        Dialog.Rename -> {
            val item = content?.items?.firstOrNull { it.path in content.selection }
            TextPrompt("Rename", "Name", item?.name ?: "", onDismiss = { dialog = null }) { item?.let { i -> vm.rename(i.path, it) }; dialog = null }
        }
        Dialog.BatchRename -> BatchRenameDialog(content?.selection?.map { it.substringAfterLast('/') }?.sorted() ?: emptyList(),
            onDismiss = { dialog = null }) { p, n -> vm.batchRename(p, n); dialog = null }
        Dialog.Compress -> CompressDialog(onDismiss = { dialog = null }) { name, fmt -> vm.compress(name, fmt); dialog = null }
        Dialog.ConfirmDelete -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Delete permanently?") },
            text = { Text("${content?.selection?.size ?: 0} item(s) will be deleted and cannot be restored.") },
            confirmButton = { TextButton(onClick = { vm.deleteSelectionPermanently(); dialog = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } })
        is Dialog.Details -> DetailsSheet(d.d, loadChecksums = { vm.withChecksums(d.d.item.path) }, onDismiss = { dialog = null })
        is Dialog.Archive -> ArchiveSheet(d.path, onExtract = { entries -> vm.extractHere(d.path, entries); dialog = null }, onDismiss = { dialog = null })
        is Dialog.Media -> MediaPlayerScreen(d.path, onDismiss = { dialog = null })
        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserTopBar(state: BrowserUiState, vm: BrowserViewModel, onNewFolder: () -> Unit, onUpload: () -> Unit) {
    val content = state as? BrowserUiState.Content
    var sortMenu by remember { mutableStateOf(false) }
    if (content != null && content.selection.isNotEmpty()) {
        TopAppBar(
            title = { Text("${content.selection.size} SELECTED", style = MaterialTheme.typography.titleMedium) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            navigationIcon = { IconButton(vm::clearSelection) { Icon(Icons.Default.Close, "Clear selection") } },
            actions = { IconButton(vm::selectAll) { Icon(Icons.Default.SelectAll, "Select all") } },
        )
        return
    }
    Column {
        TopAppBar(
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text((content?.title ?: "Files").uppercase(), style = MaterialTheme.typography.titleMedium)
                    if (content != null) Text("${content.items.size} ITEMS  //  RUST EXPLORER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = if (LocalIsFrostedSkin.current || LocalIsRustTechSkin.current) Color.Transparent else MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            navigationIcon = { if (vm.canGoUp()) IconButton({ vm.onBack() }) { Icon(Icons.Default.ArrowBack, "Up") } },
            actions = {
                if (content != null) {
                    IconButton({ vm.setViewMode(if (content.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST) }) {
                        Icon(if (content.viewMode == ViewMode.LIST) Icons.Default.GridView else Icons.Default.ViewList, "Switch view")
                    }
                    Box {
                        IconButton({ sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort") }
                        DropdownMenu(sortMenu, { sortMenu = false }) {
                            SortField.values().forEach { f ->
                                DropdownMenuItem(
                                    text = { Text(f.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                    leadingIcon = { if (content.sort.field == f) Icon(Icons.Default.Check, null) },
                                    onClick = { vm.setSort(content.sort.copy(field = f)); sortMenu = false })
                            }
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text(if (content.sort.ascending) "Ascending" else "Descending") },
                                onClick = { vm.setSort(content.sort.copy(ascending = !content.sort.ascending)); sortMenu = false })
                        }
                    }
                    if (content.isFolder || content.isRemote) IconButton(onNewFolder) { Icon(Icons.Default.CreateNewFolder, "New folder") }
                    if (content.isRemote) IconButton(onUpload) { Icon(Icons.Default.Upload, "Upload") }
                    if (content.inTrash && content.items.isNotEmpty()) IconButton(vm::emptyTrash) { Icon(Icons.Default.DeleteSweep, "Empty trash") }
                }
            },
        )
        if (content != null && content.crumbs.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                content.crumbs.forEachIndexed { i, (label, crumbTarget) ->
                    if (i > 0) Icon(Icons.Default.ChevronRight, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(
                        label,
                        Modifier.padding(horizontal = 3.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                            .background(if (i == content.crumbs.lastIndex) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { vm.browse(crumbTarget) }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (i == content.crumbs.lastIndex) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun FileList(s: BrowserUiState.Content, vm: BrowserViewModel) {
    val selecting = s.selection.isNotEmpty()
    if (s.viewMode == ViewMode.LIST) {
        LazyColumn(Modifier.fillMaxSize()) {
            items(s.items, key = { it.path }) { item ->
                FileRow(item, item.path in s.selection, selecting, item.path in s.starred, { vm.open(item) }, { vm.toggleSelect(item.path) }, Modifier.animateItem())
            }
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cols = (maxWidth / 120.dp).toInt().coerceIn(2, 4)
            LazyVerticalGrid(GridCells.Fixed(cols), contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(s.items, key = { it.path }) { item ->
                    FileGridCell(item, item.path in s.selection, { vm.open(item) }, { vm.toggleSelect(item.path) }, Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
private fun ContextActionBar(s: BrowserUiState.Content, vm: BrowserViewModel, onRename: () -> Unit, onCompress: () -> Unit, onDelete: () -> Unit, onOpenArchive: () -> Unit) {
    var more by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).navigationBarsPadding(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        color = cs.surfaceContainerHigh,
        border = androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.65f)),
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (s.isRemote) {
                ActionButton(Icons.Default.ContentCopy, "Copy", vm::copySelection)
                ActionButton(Icons.Default.ContentCut, "Move", vm::cutSelection)
                ActionButton(Icons.Default.Download, "Download", vm::downloadSelection)
                if (s.selection.size == 1) ActionButton(Icons.Default.Edit, "Rename", onRename)
                ActionButton(Icons.Default.Delete, "Delete", onDelete)
            } else if (s.inTrash) {
                ActionButton(Icons.Default.RestoreFromTrash, "Restore", vm::restoreSelection)
                ActionButton(Icons.Default.DeleteForever, "Delete", onDelete)
            } else {
                if (s.isFolder) { ActionButton(Icons.Default.ContentCopy, "Copy", vm::copySelection); ActionButton(Icons.Default.ContentCut, "Move", vm::cutSelection) }
                ActionButton(Icons.Default.Share, "Share", vm::share)
                ActionButton(Icons.Default.Delete, "Trash", vm::trashSelection)
                Box {
                    ActionButton(Icons.Default.MoreVert, "More") { more = true }
                    DropdownMenu(more, { more = false }) {
                        if (s.isFolder) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Default.Edit, null) },
                                onClick = { more = false; onRename() },
                            )
                            DropdownMenuItem(
                                text = { Text("Compress…") },
                                leadingIcon = { Icon(Icons.Default.FolderZip, null) },
                                onClick = { more = false; onCompress() },
                            )
                        }
                        if (vm.selectedArchive() != null) {
                            DropdownMenuItem(
                                text = { Text("Browse archive") },
                                leadingIcon = { Icon(Icons.Default.FolderOpen, null) },
                                onClick = { more = false; onOpenArchive() },
                            )
                            DropdownMenuItem(
                                text = { Text("Extract here") },
                                leadingIcon = { Icon(Icons.Default.Unarchive, null) },
                                onClick = { more = false; vm.selectedArchive()?.let { vm.extractHere(it) } },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Star / unstar") },
                            leadingIcon = { Icon(Icons.Default.Star, null) },
                            onClick = { more = false; vm.toggleStar() },
                        )
                        DropdownMenuItem(
                            text = { Text("Pin to Quick access") },
                            leadingIcon = { Icon(Icons.Default.PushPin, null) },
                            onClick = { more = false; vm.pin() },
                        )
                        if (s.selection.size == 1) {
                            DropdownMenuItem(
                                text = { Text("Properties") },
                                leadingIcon = { Icon(Icons.Default.Info, null) },
                                onClick = { more = false; vm.showDetails() },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Delete permanently", color = cs.error) },
                            leadingIcon = { Icon(Icons.Default.DeleteForever, null, tint = cs.error) },
                            onClick = { more = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PasteBar(clip: Clipboard, canPaste: Boolean, onPaste: () -> Unit, onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).navigationBarsPadding(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        color = cs.surfaceContainerHigh,
        border = androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.65f)),
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                if (clip.move) Icons.Default.ContentCut else Icons.Default.ContentCopy,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                "${clip.paths.size} item(s) to ${if (clip.move) "move" else "copy"}",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
            )
            TextButton(onCancel) { Text("Cancel") }
            Button(onPaste, enabled = canPaste, shape = androidx.compose.foundation.shape.CircleShape) {
                Text(if (canPaste) "Paste here" else "Open folder")
            }
        }
    }
}

@Composable
private fun TextPrompt(title: String, label: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
private fun BatchRenameDialog(names: List<String>, onDismiss: () -> Unit, onConfirm: (String, Int) -> Unit) {
    var pattern by remember { mutableStateOf("IMG_{###}") }
    var start by remember { mutableStateOf("1") }
    val plan = remember(pattern, start, names) { BatchRenamePlanner.plan(names, pattern, start.toIntOrNull() ?: 1) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Batch rename") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(pattern, { pattern = it }, label = { Text("Pattern") }, supportingText = { Text("{###} counter · {name} original name") }, singleLine = true)
                OutlinedTextField(start, { start = it.filter(Char::isDigit) }, label = { Text("Start at") }, singleLine = true)
                when (plan) {
                    is BatchRenamePlanner.Plan.Ok -> plan.renames.take(3).forEach { (o, n) -> Text("$o → $n", style = MaterialTheme.typography.bodySmall) }
                    is BatchRenamePlanner.Plan.Invalid -> Text(plan.reason, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton({ onConfirm(pattern, start.toIntOrNull() ?: 1) }, enabled = plan is BatchRenamePlanner.Plan.Ok) { Text("Rename") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
private fun CompressDialog(onDismiss: () -> Unit, onConfirm: (String, ArchiveFormat) -> Unit) {
    var name by remember { mutableStateOf("Archive") }
    var fmt by remember { mutableStateOf(ArchiveFormat.ZIP) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Compress") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Archive name") }, singleLine = true)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(fmt == ArchiveFormat.ZIP, { fmt = ArchiveFormat.ZIP }, { Text("ZIP") })
                    FilterChip(fmt == ArchiveFormat.SEVEN_Z, { fmt = ArchiveFormat.SEVEN_Z }, { Text("7z") })
                }
            }
        },
        confirmButton = { TextButton({ onConfirm(name.trim(), fmt) }, enabled = name.isNotBlank()) { Text("Compress") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
