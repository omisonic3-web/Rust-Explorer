package com.example.filexplorer.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.filexplorer.data.prefs.AppPreferences
import com.example.filexplorer.domain.model.*
import com.example.filexplorer.domain.repository.StorageRepository
import com.example.filexplorer.domain.usecase.SearchFilesUseCase
import com.example.filexplorer.ui.components.FileRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SizeFilter(val label: String, val min: Long?, val max: Long?) {
    ANY("Any size", null, null), SMALL("< 1 MB", null, 1L shl 20), MEDIUM("1–100 MB", 1L shl 20, 100L shl 20), LARGE("> 100 MB", 100L shl 20, null)
}
enum class DateFilter(val label: String, val days: Int?) { ANY("Any time", null), WEEK("Past week", 7), MONTH("Past month", 30), YEAR("Past year", 365) }

data class SearchFilters(
    val text: String = "", val categories: Set<FileCategory> = emptySet(), val size: SizeFilter = SizeFilter.ANY,
    val date: DateFilter = DateFilter.ANY, val wholeStorage: Boolean = true,
)

@HiltViewModel
class SearchViewModel @Inject constructor(repo: StorageRepository, search: SearchFilesUseCase, private val prefs: AppPreferences) : ViewModel() {
    private val root = repo.volumes().firstOrNull()?.rootPath ?: "/storage/emulated/0"
    val filters = MutableStateFlow(SearchFilters())
    val currentFolder = MutableStateFlow<String?>(null)
    val history = prefs.searchHistory.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val results: StateFlow<List<FileItem>> = search(combine(filters, currentFolder) { f, folder ->
        SearchQuery(
            text = f.text, rootPath = if (f.wholeStorage) root else (folder ?: root), categories = f.categories, minSizeBytes = f.size.min, maxSizeBytes = f.size.max,
            modifiedAfterMs = f.date.days?.let { System.currentTimeMillis() - it * 86_400_000L },
        )
    }).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun update(f: (SearchFilters) -> SearchFilters) = filters.update(f)
    fun commit() = viewModelScope.launch { prefs.addSearch(filters.value.text) }
    fun clearHistory() = viewModelScope.launch { prefs.clearSearchHistory() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(currentFolder: String?, onOpenFolder: (String) -> Unit, vm: SearchViewModel = hiltViewModel()) {
    val f by vm.filters.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()

    LaunchedEffect(currentFolder) { vm.currentFolder.value = currentFolder }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp)) {
            Text("SEARCH FILE SYSTEM", style = MaterialTheme.typography.titleLarge)
            Text("FIND FILES  //  FILTER BY TYPE, SIZE AND DATE", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary)
        }
        OutlinedTextField(f.text, { t -> vm.update { it.copy(text = t) } },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            label = { Text("Search files") },
            trailingIcon = { if (f.text.isNotEmpty()) IconButton({ vm.update { it.copy(text = "") } }) { Icon(Icons.Default.Close, "Clear") } }, keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { vm.commit() }),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search))
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(f.wholeStorage, { vm.update { it.copy(wholeStorage = true) } }, { Text("Whole storage") })
            FilterChip(!f.wholeStorage, { vm.update { it.copy(wholeStorage = false) } }, { Text("Current folder") }, enabled = currentFolder != null)
            FileCategory.values().filter { it != FileCategory.OTHER }.forEach { c ->
                FilterChip(c in f.categories, { vm.update { s -> s.copy(categories = if (c in s.categories) s.categories - c else s.categories + c) } },
                    { Text(c.name.lowercase().replaceFirstChar { it.uppercase() }) })
            }
            SizeFilter.values().filter { it != SizeFilter.ANY }.forEach { z ->
                FilterChip(f.size == z, { vm.update { s -> s.copy(size = if (s.size == z) SizeFilter.ANY else z) } }, { Text(z.label) })
            }
            DateFilter.values().filter { it != DateFilter.ANY }.forEach { d ->
                FilterChip(f.date == d, { vm.update { s -> s.copy(date = if (s.date == d) DateFilter.ANY else d) } }, { Text(d.label) })
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
            if (f.text.isBlank() && f.categories.isEmpty() && f.size == SizeFilter.ANY && f.date == DateFilter.ANY) {
                if (history.isNotEmpty()) {
                    item { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Recent searches", style = MaterialTheme.typography.titleSmall); TextButton(vm::clearHistory) { Text("Clear") } } }
                    items(history) { h -> ListItem({ Text(h) }, Modifier.clickable { vm.update { it.copy(text = h) } }, leadingContent = { Icon(Icons.Default.History, null) }) }
                }
            } else {
                items(results, key = { it.path }) { item ->
                    FileRow(item, selected = false, selecting = false, starred = false,
                        onClick = { vm.commit(); onOpenFolder(if (item.isDirectory) item.path else item.parent) }, onLongClick = {})
                }
            }
        }
    }
}
