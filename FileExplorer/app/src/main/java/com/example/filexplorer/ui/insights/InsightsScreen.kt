package com.example.filexplorer.ui.insights

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.filexplorer.data.ops.FileOperation
import com.example.filexplorer.data.ops.OperationManager
import com.example.filexplorer.domain.model.FileItem
import com.example.filexplorer.domain.repository.InsightsRepository
import com.example.filexplorer.domain.repository.StorageRepository
import com.example.filexplorer.ui.components.FileRow
import com.example.filexplorer.util.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

enum class InsightKind(val title: String) { LARGEST("Largest"), DUPLICATES("Duplicates"), EMPTY("Empty folders"), OLD_DOWNLOADS("Old downloads") }

data class InsightsUiState(
    val kind: InsightKind = InsightKind.LARGEST,
    val loading: Boolean = false,
    val progress: String = "",
    val groups: List<List<FileItem>> = emptyList(),   // largest/empty/old = one item per group; duplicates = real groups
    val selected: Set<String> = emptySet(),
)

@HiltViewModel
class InsightsViewModel @Inject constructor(
    private val insights: InsightsRepository, repo: StorageRepository, private val ops: OperationManager,
) : ViewModel() {
    private val root = repo.volumes().firstOrNull()?.rootPath ?: "/storage/emulated/0"
    private val _state = MutableStateFlow(InsightsUiState())
    val state: StateFlow<InsightsUiState> = _state
    private var job: Job? = null

    init { scan(InsightKind.LARGEST) }

    fun scan(kind: InsightKind) {
        job?.cancel()
        _state.value = InsightsUiState(kind = kind, loading = true)
        job = viewModelScope.launch {
            val groups: List<List<FileItem>> = runCatching {
                when (kind) {
                    InsightKind.LARGEST -> insights.largest(root).map { listOf(it) }
                    InsightKind.DUPLICATES -> insights.duplicates(root) { name -> _state.update { it.copy(progress = name) } }
                    InsightKind.EMPTY -> insights.emptyFolders(root).map { listOf(it) }
                    InsightKind.OLD_DOWNLOADS -> insights.oldDownloads("$root/Download").map { listOf(it) }
                }
            }.getOrDefault(emptyList())
            _state.update { it.copy(loading = false, groups = groups) }
        }
    }

    fun toggle(path: String) = _state.update { it.copy(selected = if (path in it.selected) it.selected - path else it.selected + path) }

    /** Keeps the first file of every duplicate group, selects the rest. Never selects every copy. */
    fun selectAllButFirst() = _state.update { s -> s.copy(selected = s.groups.flatMap { it.drop(1) }.map { it.path }.toSet()) }

    fun trashSelected() {
        val s = _state.value
        if (s.selected.isEmpty()) return
        ops.submit(FileOperation.Trash(s.selected.toList()))
        _state.update { it.copy(selected = emptySet(), groups = it.groups.map { g -> g.filter { f -> f.path !in s.selected } }.filter { g -> g.isNotEmpty() && (it.kind != InsightKind.DUPLICATES || g.size > 1) }) }
    }
}

@Composable
fun InsightsScreen(vm: InsightsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("STORAGE INSIGHTS", style = MaterialTheme.typography.titleLarge)
            Text("CLEAN  //  ANALYZE LOCAL STORAGE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        ScrollableTabRow(selectedTabIndex = s.kind.ordinal, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.primary) {
            InsightKind.values().forEach { k -> Tab(s.kind == k, { vm.scan(k) }, text = { Text(k.title) }) }
        }
        if (s.loading) Column(Modifier.padding(16.dp)) { LinearProgressIndicator(Modifier.fillMaxWidth()); if (s.progress.isNotEmpty()) Text("Hashing ${s.progress}", style = MaterialTheme.typography.bodySmall) }
        if (s.selected.isNotEmpty() || s.kind == InsightKind.DUPLICATES) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.kind == InsightKind.DUPLICATES) TextButton(vm::selectAllButFirst) { Text("Keep one of each") }
            Spacer(Modifier.weight(1f))
            Button(vm::trashSelected, enabled = s.selected.isNotEmpty()) { Text("Trash ${s.selected.size} (${formatBytes(s.groups.flatten().filter { it.path in s.selected }.sumOf { it.sizeBytes })})") }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (!s.loading && s.groups.isEmpty()) item { Text("No matching items found.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            s.groups.forEachIndexed { gi, group ->
                if (s.kind == InsightKind.DUPLICATES) item(key = "h$gi") {
                    Text("${group.size} copies · ${formatBytes(group.first().sizeBytes)} each", style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp), color = MaterialTheme.colorScheme.primary)
                }
                items(group, key = { it.path }) { f ->
                    FileRow(f, f.path in s.selected, selecting = true, starred = false, onClick = { vm.toggle(f.path) }, onLongClick = { vm.toggle(f.path) })
                }
            }
        }
    }
}
