package com.example.filexplorer.domain.usecase

import com.example.filexplorer.domain.model.*
import com.example.filexplorer.domain.repository.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.FlowPreview
import javax.inject.Inject

class ListDirectoryUseCase @Inject constructor(private val repo: StorageRepository) {
    suspend operator fun invoke(path: String, sort: SortOption, showHidden: Boolean) = repo.list(path, sort, showHidden)
}

@OptIn(FlowPreview::class)
class SearchFilesUseCase @Inject constructor(private val repo: StorageRepository) {
    /** Debounces keystrokes, cancels the previous walk, and emits growing result lists. */
    operator fun invoke(queries: Flow<SearchQuery>, debounceMs: Long = 300): Flow<List<FileItem>> =
        queries.debounce(debounceMs).distinctUntilChanged().flatMapLatest { q ->
            if (q.text.isBlank() && q.categories.isEmpty() && q.minSizeBytes == null && q.modifiedAfterMs == null) {
                flowOf(emptyList())
            } else {
                repo.search(q).scan(emptyList<FileItem>()) { acc, item -> acc + item }
                    .onStart { emit(emptyList()) }
            }
        }
}

class MoveToTrashUseCase @Inject constructor(private val trash: TrashRepository) {
    suspend operator fun invoke(paths: List<String>) = trash.moveToTrash(paths)
}

/** Pure planner so rename logic is unit-testable: "IMG_{###}" -> IMG_001, IMG_002 ... */
object BatchRenamePlanner {
    private val counterToken = Regex("\\{(#+)\\}")

    sealed interface Plan {
        data class Ok(val renames: List<Pair<String, String>>) : Plan   // oldName -> newName
        data class Invalid(val reason: String) : Plan
    }

    fun plan(names: List<String>, pattern: String, start: Int = 1): Plan {
        if (pattern.isBlank()) return Plan.Invalid("Pattern is empty")
        if (pattern.contains('/') || pattern.contains('\u0000')) return Plan.Invalid("Pattern contains illegal characters")
        val renames = names.mapIndexed { i, old ->
            val base = if (old.startsWith(".")) old else old.substringBeforeLast('.', old)
            val ext = if (old.contains('.') && !old.startsWith(".")) "." + old.substringAfterLast('.') else ""
            val n = start + i
            var out = counterToken.replace(pattern) { m -> n.toString().padStart(m.groupValues[1].length, '0') }
            out = out.replace("{name}", base)
            if (!pattern.contains("{#") && !pattern.contains("{name}") && names.size > 1) out += "_$n"
            old to (out + ext)
        }
        val targets = renames.map { it.second }
        if (targets.toSet().size != targets.size) return Plan.Invalid("Pattern produces duplicate names")
        return Plan.Ok(renames)
    }
}

class BatchRenameUseCase @Inject constructor(private val repo: StorageRepository) {
    suspend operator fun invoke(paths: List<String>, pattern: String, start: Int): Result<Int> {
        val names = paths.map { it.substringAfterLast('/') }
        val plan = BatchRenamePlanner.plan(names, pattern, start)
        if (plan !is BatchRenamePlanner.Plan.Ok) return Result.failure(IllegalArgumentException((plan as BatchRenamePlanner.Plan.Invalid).reason))
        // two-phase rename (temp names) so "a"->"b", "b"->"a" style swaps cannot collide
        val temps = mutableListOf<Pair<String, String>>() // tempPath -> finalName
        for ((i, path) in paths.withIndex()) {
            val tmp = repo.rename(path, ".rn_tmp_${System.nanoTime()}_$i").getOrElse { return Result.failure(it) }
            temps += tmp to plan.renames[i].second
        }
        var ok = 0
        for ((tmp, finalName) in temps) {
            if (repo.rename(tmp, finalName).isSuccess) ok++
        }
        return Result.success(ok)
    }
}

class FindDuplicatesUseCase @Inject constructor(private val insights: InsightsRepository) {
    suspend operator fun invoke(root: String, onProgress: (String) -> Unit = {}) = insights.duplicates(root, onProgress)
}
