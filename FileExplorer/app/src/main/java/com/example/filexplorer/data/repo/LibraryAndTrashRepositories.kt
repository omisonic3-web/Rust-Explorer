package com.example.filexplorer.data.repo

import android.os.Environment
import com.example.filexplorer.data.db.*
import com.example.filexplorer.domain.model.*
import com.example.filexplorer.domain.repository.LibraryRepository
import com.example.filexplorer.domain.repository.TrashRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepositoryImpl @Inject constructor(private val db: AppDatabase) : LibraryRepository {
    override fun starred(): Flow<Set<String>> = db.library().starred().map { l -> l.map { it.path }.toSet() }
    override fun pinned(): Flow<List<String>> = db.library().pinned().map { l -> l.map { it.path } }

    override suspend fun setStarred(paths: Collection<String>, starred: Boolean) = update(paths) { it.copy(starred = starred) }
    override suspend fun setPinned(paths: Collection<String>, pinned: Boolean) = update(paths) { it.copy(pinned = pinned) }

    private suspend fun update(paths: Collection<String>, f: (LibraryEntity) -> LibraryEntity) {
        paths.forEach { p -> db.library().upsert(f(db.library().get(p) ?: LibraryEntity(p, false, false))) }
        db.library().prune()
    }

    override fun recents(limit: Int) = db.recents().recent(limit).map { l -> l.map { it.path } }
    override suspend fun markOpened(path: String) { db.recents().upsert(RecentEntity(path, System.currentTimeMillis())); db.recents().trim() }

    override fun folderPrefs(path: String): Flow<FolderPrefs?> = db.folderPrefs().observe(path).map { e ->
        e?.let {
            FolderPrefs(
                SortOption(runCatching { SortField.valueOf(it.sortField) }.getOrDefault(SortField.NAME), it.ascending, it.foldersFirst),
                runCatching { ViewMode.valueOf(it.viewMode) }.getOrDefault(ViewMode.LIST),
            )
        }
    }

    override suspend fun saveFolderPrefs(path: String, prefs: FolderPrefs) = db.folderPrefs().upsert(
        FolderPrefsEntity(path, prefs.sort.field.name, prefs.sort.ascending, prefs.sort.foldersFirst, prefs.viewMode.name)
    )
}

/** Trash lives in a hidden folder on the same volume as the file, so moving in/out is an atomic rename. */
@Singleton
class TrashRepositoryImpl @Inject constructor(
    private val db: AppDatabase,
    private val storage: StorageRepositoryImpl,
) : TrashRepository {

    override fun observe() = db.trash().all().map { l -> l.map { it.toDomain() } }

    private fun trashDirFor(path: String): File {
        val root = storage.volumes().map { it.rootPath }.filter { path.startsWith("$it/") }.maxByOrNull { it.length }
            ?: Environment.getExternalStorageDirectory().absolutePath
        return File(root, ".FileExplorerTrash").also { it.mkdirs() }
    }

    override suspend fun moveToTrash(paths: List<String>) = withContext(Dispatchers.IO) {
        runCatching {
            paths.map { p ->
                val src = File(p)
                val size = if (src.isDirectory) src.walkTopDown().filter { it.isFile }.sumOf { it.length() } else src.length()
                val id = UUID.randomUUID().toString()
                val dst = File(trashDirFor(p), id)
                if (!src.renameTo(dst)) {
                    check(src.copyRecursively(dst, overwrite = false) && src.deleteRecursively()) { "Could not move ${src.name} to trash" }
                }
                val entry = TrashEntity(id, src.name, src.absolutePath, dst.absolutePath, size, dst.isDirectory, System.currentTimeMillis())
                db.trash().insert(entry)
                entry.toDomain()
            }
        }
    }

    override suspend fun restore(entries: List<TrashEntry>) = withContext(Dispatchers.IO) {
        runCatching {
            for (e in entries) {
                val src = File(e.trashPath)
                var dst = File(e.originalPath)
                dst.parentFile?.mkdirs()
                if (dst.exists()) dst = uniqueSibling(dst)
                check(src.renameTo(dst) || (src.copyRecursively(dst) && src.deleteRecursively())) { "Could not restore ${e.name}" }
                db.trash().delete(e.id)
            }
        }
    }

    override suspend fun deleteForever(entries: List<TrashEntry>) = withContext(Dispatchers.IO) {
        runCatching { entries.forEach { File(it.trashPath).deleteRecursively(); db.trash().delete(it.id) } }
    }

    override suspend fun purgeExpired(olderThanDays: Int) = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - olderThanDays * 86_400_000L
        db.trash().olderThan(cutoff).forEach { File(it.trashPath).deleteRecursively(); db.trash().delete(it.id) }
    }

    private fun TrashEntity.toDomain() = TrashEntry(id, name, originalPath, trashPath, sizeBytes, isDirectory, deletedAt)
}

fun uniqueSibling(target: File): File {
    val base = if (target.isDirectory) target.name else target.nameWithoutExtension
    val ext = if (target.isDirectory || target.extension.isEmpty()) "" else "." + target.extension
    var i = 1
    var candidate: File
    do { candidate = File(target.parentFile, "$base ($i)$ext"); i++ } while (candidate.exists())
    return candidate
}
