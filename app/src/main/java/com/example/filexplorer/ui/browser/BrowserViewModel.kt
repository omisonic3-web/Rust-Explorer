package com.example.filexplorer.ui.browser

import android.content.Context
import androidx.lifecycle.ViewModel
import com.example.filexplorer.data.remote.RemotePaths
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.lifecycle.viewModelScope
import com.example.filexplorer.data.local.toFileItem
import com.example.filexplorer.data.ops.FileOperation
import com.example.filexplorer.data.ops.OperationManager
import com.example.filexplorer.data.ops.OperationState
import com.example.filexplorer.data.prefs.AppPreferences
import com.example.filexplorer.data.repo.uniqueSibling
import com.example.filexplorer.domain.model.*
import com.example.filexplorer.domain.repository.*
import com.example.filexplorer.domain.usecase.BatchRenameUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class Clipboard(val paths: List<String>, val move: Boolean)

sealed interface BrowserUiState {
    val target: BrowseTarget
    data class Loading(override val target: BrowseTarget) : BrowserUiState
    data class Error(override val target: BrowseTarget, val message: String) : BrowserUiState
    data class Content(
        override val target: BrowseTarget,
        val title: String,
        val crumbs: List<Pair<String, BrowseTarget>>,   // label -> where tapping it goes
        val items: List<FileItem>,
        val selection: Set<String>,
        val viewMode: ViewMode,
        val sort: SortOption,
        val starred: Set<String>,
        val clipboard: Clipboard?,
        val loadingMore: Boolean,
    ) : BrowserUiState {
        val inTrash get() = target is BrowseTarget.Trash
        val isFolder get() = target is BrowseTarget.Folder
        val isRemote get() = target is BrowseTarget.Remote
    }
}

sealed interface BrowserEvent {
    data class Message(val text: String) : BrowserEvent
    data class OpenImage(val path: String) : BrowserEvent
    data class OpenText(val path: String) : BrowserEvent
    data class OpenMedia(val path: String) : BrowserEvent
    data class OpenArchive(val path: String) : BrowserEvent
    data class OpenExternal(val path: String) : BrowserEvent
    data class Share(val paths: List<String>) : BrowserEvent
    data class Details(val details: FileDetails) : BrowserEvent
}

private sealed interface Load {
    data object Loading : Load
    data class Failed(val msg: String) : Load
    data class Loaded(val items: List<FileItem>, val partial: Boolean = false) : Load
}

private val TEXT_EXT = setOf("txt", "md", "json", "xml", "log", "csv", "kt", "java", "py", "js", "html", "css", "yml", "yaml", "ini", "conf", "properties", "gradle", "sh")
private val ARCHIVE_EXT = setOf("zip", "7z", "tar", "gz", "tgz", "rar")

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BrowserViewModel @Inject constructor(
    private val repo: StorageRepository,
    private val library: LibraryRepository,
    private val trash: TrashRepository,
    private val ops: OperationManager,
    private val prefs: AppPreferences,
    private val batchRename: BatchRenameUseCase,
    private val remotes: RemoteAccountRepository,
    @ApplicationContext private val appCtx: Context,
) : ViewModel() {

    private val volumes = repo.volumes()
    private val primaryRoot = volumes.firstOrNull()?.rootPath ?: "/storage/emulated/0"

    private val target = MutableStateFlow<BrowseTarget>(BrowseTarget.Folder(primaryRoot))
    private val reload = MutableStateFlow(0)
    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private val clipboard = MutableStateFlow<Clipboard?>(null)
    private val trashEntries = trash.observe().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _events = Channel<BrowserEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val accounts = remotes.observe().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun prefsKey(t: BrowseTarget) = when (t) {
        is BrowseTarget.Folder -> t.path
        is BrowseTarget.Remote -> "remote:${t.accountId}${t.path}"
        else -> "virtual:${t::class.simpleName}"
    }

    private val folderPrefs = target.flatMapLatest { t ->
        library.folderPrefs(prefsKey(t)).map { it ?: if (t is BrowseTarget.LargeFiles) FolderPrefs(SortOption(SortField.SIZE, false)) else FolderPrefs() }
    }

    private val load: Flow<Load> = combine(target, reload, folderPrefs, prefs.settings.map { it.showHidden }.distinctUntilChanged()) { t, _, p, hidden ->
        Triple(t, p, hidden)
    }.flatMapLatest { (t, p, hidden) ->
        flow {
            emit(Load.Loading)
            when (t) {
                is BrowseTarget.Folder -> repo.list(t.path, p.sort, hidden)
                    .fold({ emit(Load.Loaded(it)) }, { emit(Load.Failed(it.message ?: "Cannot open folder")) })
                is BrowseTarget.Category -> emitAll(searchFlow(SearchQuery(rootPath = t.rootPath, categories = setOf(t.category), includeHidden = hidden, limit = 5000), p.sort))
                is BrowseTarget.LargeFiles -> emitAll(searchFlow(SearchQuery(rootPath = t.rootPath, minSizeBytes = StorageBreakdown.LARGE_FILE_THRESHOLD, includeHidden = hidden, limit = 1000), p.sort))
                is BrowseTarget.Remote -> {
                    val src = remotes.source(t.accountId)
                    if (src == null) emit(Load.Failed("This server is no longer saved"))
                    else src.list(t.path).fold(
                        { items -> emit(Load.Loaded(items.filter { hidden || !it.isHidden }.sortedWith(p.sort.comparator()))) },
                        { emit(Load.Failed(it.message ?: "Cannot reach the server")) })
                }
                BrowseTarget.Recents -> emitAll(library.recents(100).map { Load.Loaded(existing(it)) })
                BrowseTarget.Favorites -> emitAll(library.starred().map { Load.Loaded(existing(it.toList()).sortedWith(p.sort.comparator())) })
                BrowseTarget.Trash -> emitAll(trashEntries.map { l ->
                    Load.Loaded(l.map { FileItem(it.trashPath, it.name, it.isDirectory, it.sizeBytes, it.deletedAtMs) })
                })
            }
        }
    }

    private fun existing(paths: List<String>) = paths.map(::File).filter { it.exists() }.map { it.toFileItem() }

    /** Streams results in batches (every ~250 ms) so large scans stay responsive; last emission is not partial. */
    private fun searchFlow(q: SearchQuery, sort: SortOption): Flow<Load> = flow {
        val acc = ArrayList<FileItem>()
        var lastEmit = 0L
        repo.search(q).collect { item ->
            acc += item
            val now = System.currentTimeMillis()
            if (now - lastEmit > 250) { lastEmit = now; emit(Load.Loaded(acc.sortedWith(sort.comparator()), partial = true)) }
        }
        emit(Load.Loaded(acc.sortedWith(sort.comparator()), partial = false))
    }

    val uiState: StateFlow<BrowserUiState> = combine(
        target, load, combine(selection, clipboard) { s, c -> s to c }, folderPrefs, library.starred(),
    ) { t, l, (sel, clip), p, starred ->
        when (l) {
            Load.Loading -> BrowserUiState.Loading(t)
            is Load.Failed -> BrowserUiState.Error(t, l.msg)
            is Load.Loaded -> BrowserUiState.Content(t, titleOf(t), crumbsOf(t), l.items, sel.intersect(l.items.map { it.path }.toSet()), p.viewMode, p.sort, starred, clip, l.partial)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BrowserUiState.Loading(target.value))

    init {
        viewModelScope.launch {
            ops.state.filterIsInstance<OperationState.Finished>().collect { reload.value++; selection.value = emptySet() }
        }
    }

    // ---- navigation -------------------------------------------------------------------------

    fun refresh() { reload.value++ }

    fun browse(t: BrowseTarget) { selection.value = emptySet(); target.value = t }

    fun canGoUp(): Boolean = when (val t = target.value) {
        is BrowseTarget.Folder -> volumes.none { it.rootPath == t.path }
        else -> true
    }

    /** @return true if the back press was consumed. */
    fun onBack(): Boolean {
        if (selection.value.isNotEmpty()) { selection.value = emptySet(); return true }
        if (!canGoUp()) return false
        when (val t = target.value) {
            is BrowseTarget.Folder -> browse(BrowseTarget.Folder(File(t.path).parent ?: primaryRoot))
            is BrowseTarget.Remote ->
                if (t.path == "/") browse(BrowseTarget.Folder(primaryRoot)) else browse(BrowseTarget.Remote(t.accountId, RemotePaths.parentOf(t.path)))
            else -> browse(BrowseTarget.Folder(primaryRoot))
        }
        return true
    }

    private fun titleOf(t: BrowseTarget) = when (t) {
        is BrowseTarget.Folder -> volumes.firstOrNull { it.rootPath == t.path }?.label ?: File(t.path).name
        is BrowseTarget.Remote ->
            if (t.path == "/") accounts.value.firstOrNull { it.id == t.accountId }?.name ?: "Server" else t.path.substringAfterLast('/')
        is BrowseTarget.Category -> t.category.name.lowercase().replaceFirstChar { it.uppercase() }
        is BrowseTarget.LargeFiles -> "Large files"
        BrowseTarget.Recents -> "Recent"
        BrowseTarget.Favorites -> "Favorites"
        BrowseTarget.Trash -> "Trash"
    }

    private fun crumbsOf(t: BrowseTarget): List<Pair<String, BrowseTarget>> {
        if (t is BrowseTarget.Remote) {
            val crumbs = mutableListOf<Pair<String, BrowseTarget>>((accounts.value.firstOrNull { it.id == t.accountId }?.name ?: "Server") to BrowseTarget.Remote(t.accountId, "/"))
            var acc = ""
            RemotePaths.segments(t.path).forEach { seg -> acc += "/$seg"; crumbs += seg to BrowseTarget.Remote(t.accountId, acc) }
            return crumbs
        }
        if (t !is BrowseTarget.Folder) return emptyList()
        val vol = volumes.filter { t.path == it.rootPath || t.path.startsWith(it.rootPath + "/") }.maxByOrNull { it.rootPath.length } ?: return emptyList()
        val crumbs = mutableListOf<Pair<String, BrowseTarget>>(vol.label to BrowseTarget.Folder(vol.rootPath))
        var acc = vol.rootPath
        t.path.removePrefix(vol.rootPath).split('/').filter { it.isNotEmpty() }.forEach { seg -> acc += "/$seg"; crumbs += seg to BrowseTarget.Folder(acc) }
        return crumbs
    }

    // ---- selection --------------------------------------------------------------------------

    fun toggleSelect(path: String) { selection.update { if (path in it) it - path else it + path } }
    fun selectAll() { (uiState.value as? BrowserUiState.Content)?.let { c -> selection.value = c.items.map { it.path }.toSet() } }
    fun clearSelection() { selection.value = emptySet() }

    fun open(item: FileItem) = viewModelScope.launch {
        if (selection.value.isNotEmpty()) { toggleSelect(item.path); return@launch }
        if (target.value is BrowseTarget.Trash) { _events.send(BrowserEvent.Message("Restore the item to open it")); return@launch }
        if (RemotePaths.isRemote(item.path)) { openRemote(item); return@launch }
        if (item.isDirectory) { browse(BrowseTarget.Folder(item.path)); return@launch }
        library.markOpened(item.path)
        dispatchOpen(item)
    }

    private suspend fun dispatchOpen(item: FileItem) {
        _events.send(when {
            item.category == FileCategory.IMAGES -> BrowserEvent.OpenImage(item.path)
            item.category == FileCategory.AUDIO || item.category == FileCategory.VIDEOS -> BrowserEvent.OpenMedia(item.path)
            item.extension in ARCHIVE_EXT -> BrowserEvent.OpenArchive(item.path)
            item.extension in TEXT_EXT -> BrowserEvent.OpenText(item.path)
            else -> BrowserEvent.OpenExternal(item.path)
        })
    }

    /** Folders navigate; files are downloaded to the app cache (cleared daily) and opened with the normal viewers. */
    private suspend fun openRemote(item: FileItem) {
        val (id, rp) = RemotePaths.parse(item.path) ?: return
        if (item.isDirectory) { browse(BrowseTarget.Remote(id, rp)); return }
        val src = remotes.source(id) ?: run { _events.send(BrowserEvent.Message("Server not found")); return }
        val cacheFile = File(appCtx.cacheDir, "remote/$id/" + RemotePaths.segments(rp).joinToString("/"))
        _events.send(BrowserEvent.Message("Downloading ${item.name}…"))
        src.download(rp, cacheFile) { }.fold(
            { dispatchOpen(FileItem(cacheFile.absolutePath, item.name, false, item.sizeBytes, item.modifiedMs)) },
            { _events.send(BrowserEvent.Message(it.message ?: "Download failed")) })
    }

    fun downloadSelection() {
        val t = target.value as? BrowseTarget.Remote ?: return
        val paths = selection.value.mapNotNull { RemotePaths.parse(it)?.second }
        ops.submit(FileOperation.Download(t.accountId, paths, File(primaryRoot, "Download").absolutePath))
        selection.value = emptySet()
    }

    fun upload(uris: List<String>) {
        val t = target.value as? BrowseTarget.Remote ?: return
        if (uris.isNotEmpty()) ops.submit(FileOperation.Upload(t.accountId, t.path, uris))
    }

    // ---- view / sort --------------------------------------------------------------------------

    private fun currentPrefs() = (uiState.value as? BrowserUiState.Content)?.let { FolderPrefs(it.sort, it.viewMode) } ?: FolderPrefs()
    fun setViewMode(m: ViewMode) = viewModelScope.launch { library.saveFolderPrefs(prefsKey(target.value), currentPrefs().copy(viewMode = m)) }
    fun setSort(s: SortOption) = viewModelScope.launch { library.saveFolderPrefs(prefsKey(target.value), currentPrefs().copy(sort = s)) }

    // ---- clipboard / operations ---------------------------------------------------------------

    fun copySelection() { clipboard.value = Clipboard(selection.value.toList(), move = false); selection.value = emptySet() }
    fun cutSelection() { clipboard.value = Clipboard(selection.value.toList(), move = true); selection.value = emptySet() }
    fun cancelClipboard() { clipboard.value = null }

    fun paste() {
        val clip = clipboard.value ?: return
        val t = target.value
        val destDir = when (t) {
            is BrowseTarget.Folder -> t.path
            is BrowseTarget.Remote -> RemotePaths.build(t.accountId, t.path)
            else -> return
        }
        if (t is BrowseTarget.Remote || clip.paths.any { RemotePaths.isRemote(it) }) {
            ops.submit(FileOperation.CrossTransfer(clip.paths, destDir, clip.move))
        } else {
            ops.submit(FileOperation.Transfer(TransferRequest(if (clip.move) TransferType.MOVE else TransferType.COPY, clip.paths, destDir)))
        }
        clipboard.value = null
    }

    fun trashSelection() { ops.submit(FileOperation.Trash(selection.value.toList())); selection.value = emptySet() }
    fun deleteSelectionPermanently() {
        val rt = target.value as? BrowseTarget.Remote
        if (rt != null) {
            val paths = selection.value.mapNotNull { RemotePaths.parse(it)?.second }
            selection.value = emptySet()
            viewModelScope.launch {
                remotes.source(rt.accountId)?.delete(paths)?.fold(
                    { _events.send(BrowserEvent.Message("Deleted ${paths.size} item(s) from the server")); reload.value++ },
                    { _events.send(BrowserEvent.Message(it.message ?: "Delete failed")); reload.value++ })
            }
            return
        }
        if (target.value is BrowseTarget.Trash) {
            val entries = trashEntries.value.filter { it.trashPath in selection.value }
            viewModelScope.launch { trash.deleteForever(entries); selection.value = emptySet() }
        } else { ops.submit(FileOperation.DeletePermanently(selection.value.toList())); selection.value = emptySet() }
    }
    fun restoreSelection() {
        ops.submit(FileOperation.Restore(trashEntries.value.filter { it.trashPath in selection.value })); selection.value = emptySet()
    }
    fun emptyTrash() = viewModelScope.launch { trash.deleteForever(trashEntries.value) }

    fun createFolder(name: String) = viewModelScope.launch {
        when (val t = target.value) {
            is BrowseTarget.Folder -> repo.createFolder(t.path, name).fold({ reload.value++ }, { _events.send(BrowserEvent.Message(it.message ?: "Could not create folder")) })
            is BrowseTarget.Remote -> remotes.source(t.accountId)?.mkdir(t.path, name)
                ?.fold({ reload.value++ }, { _events.send(BrowserEvent.Message(it.message ?: "Could not create folder")) })
            else -> Unit
        }
    }

    fun rename(path: String, newName: String) = viewModelScope.launch {
        val remote = RemotePaths.parse(path)
        val result = if (remote != null) remotes.source(remote.first)?.rename(remote.second, newName) ?: Result.failure(IllegalStateException("Server not found"))
                     else repo.rename(path, newName).map { }
        result.fold({ selection.value = emptySet(); reload.value++ }, { _events.send(BrowserEvent.Message(it.message ?: "Rename failed")) })
    }

    fun batchRename(pattern: String, start: Int) = viewModelScope.launch {
        val paths = selection.value.toList().sortedBy { it.lowercase() }
        batchRename(paths, pattern, start).fold(
            { _events.send(BrowserEvent.Message("Renamed $it item(s)")); selection.value = emptySet(); reload.value++ },
            { _events.send(BrowserEvent.Message(it.message ?: "Batch rename failed")) })
    }

    fun compress(name: String, format: ArchiveFormat) {
        val dir = (target.value as? BrowseTarget.Folder)?.path ?: return
        val ext = if (format == ArchiveFormat.ZIP) "zip" else "7z"
        var dest = File(dir, "${name.removeSuffix(".$ext")}.$ext")
        if (dest.exists()) dest = uniqueSibling(dest)
        ops.submit(FileOperation.Compress(selection.value.toList(), dest.absolutePath, format))
        selection.value = emptySet()
    }

    fun extractHere(archive: String, entries: Set<String>? = null) {
        val parent = File(archive).parentFile ?: return
        var dest = File(parent, File(archive).name.substringBefore('.'))
        if (dest.exists()) dest = uniqueSibling(dest)
        ops.submit(FileOperation.Extract(archive, dest.absolutePath, entries))
        selection.value = emptySet()
    }

    fun toggleStar() = viewModelScope.launch {
        val sel = selection.value
        val allStarred = (uiState.value as? BrowserUiState.Content)?.starred?.containsAll(sel) == true
        library.setStarred(sel, !allStarred); selection.value = emptySet()
    }
    fun pin() = viewModelScope.launch { library.setPinned(selection.value, true); _events.send(BrowserEvent.Message("Pinned to Quick access")); selection.value = emptySet() }
    fun share() = viewModelScope.launch { _events.send(BrowserEvent.Share(selection.value.toList())); selection.value = emptySet() }

    fun showDetails() = viewModelScope.launch {
        val path = selection.value.singleOrNull() ?: return@launch
        repo.details(path, withChecksums = false).fold({ _events.send(BrowserEvent.Details(it)) }, { _events.send(BrowserEvent.Message(it.message ?: "Cannot read properties")) })
    }

    suspend fun withChecksums(path: String): FileDetails? = repo.details(path, withChecksums = true).getOrNull()

    fun selectedArchive(): String? = (uiState.value as? BrowserUiState.Content)?.let { c ->
        c.items.singleOrNull { it.path in c.selection && it.extension in ARCHIVE_EXT }?.path
    }
}
