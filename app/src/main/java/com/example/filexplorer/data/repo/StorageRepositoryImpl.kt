package com.example.filexplorer.data.repo

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.webkit.MimeTypeMap
import com.example.filexplorer.data.engine.RustEngine
import com.example.filexplorer.data.local.LocalStorageSource
import com.example.filexplorer.data.prefs.AppPreferences
import com.example.filexplorer.data.local.toFileItem
import com.example.filexplorer.domain.model.*
import com.example.filexplorer.domain.repository.StorageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StorageRepositoryImpl @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val local: LocalStorageSource,
    private val prefs: AppPreferences,
) : StorageRepository {

    override fun volumes(): List<StorageVolumeInfo> {
        val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        return sm.storageVolumes.mapNotNull { v ->
            val dir = v.directory ?: return@mapNotNull null
            if (v.state != Environment.MEDIA_MOUNTED) return@mapNotNull null
            val st = StatFs(dir.path)
            StorageVolumeInfo(
                id = v.uuid ?: "primary",
                label = if (v.isPrimary) "Internal storage" else v.getDescription(ctx),
                rootPath = dir.absolutePath,
                totalBytes = st.totalBytes,
                freeBytes = st.availableBytes,
                isRemovable = v.isRemovable,
            )
        }
    }

    override suspend fun list(path: String, sort: SortOption, showHidden: Boolean) =
        local.list(path).map { items -> items.filter { showHidden || !it.isHidden }.sortedWith(sort.comparator()) }

    /** Uses the Rust engine when it is switched on and loadable; any engine failure silently falls back to Kotlin. */
    override suspend fun breakdown(volume: StorageVolumeInfo): StorageBreakdown {
        if (RustEngine.available && prefs.settings.first().useRustEngine) {
            try { return breakdownRust(volume) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) { /* fall through to Kotlin */ }
        }
        return breakdownKotlin(volume)
    }

    /** Strict variants (no fallback) so the Settings benchmark can compare the two engines honestly. */
    suspend fun breakdownWith(volume: StorageVolumeInfo, useRust: Boolean): StorageBreakdown =
        if (useRust) breakdownRust(volume) else breakdownKotlin(volume)

    private suspend fun breakdownRust(volume: StorageVolumeInfo): StorageBreakdown {
        val t = RustEngine.totals(volume.rootPath, StorageBreakdown.LARGE_FILE_THRESHOLD, "${volume.rootPath}/${Environment.DIRECTORY_DOWNLOADS}")
        val sums = mapOf(
            FileCategory.IMAGES to t.images.toLong(), FileCategory.VIDEOS to t.videos.toLong(), FileCategory.AUDIO to t.audio.toLong(),
            FileCategory.DOCUMENTS to t.documents.toLong(), FileCategory.APKS to t.apks.toLong(), FileCategory.ARCHIVES to t.archives.toLong(),
            FileCategory.OTHER to t.other.toLong(),
        )
        return StorageBreakdown(volume, sums, t.trackedBytes.toLong(), t.largeFiles.toLong(), (volume.usedBytes - sums.values.sum()).coerceAtLeast(0))
    }

    private suspend fun breakdownKotlin(volume: StorageVolumeInfo): StorageBreakdown = withContext(Dispatchers.IO) {
        val sums = FileCategory.values().associateWith { 0L }.toMutableMap()
        var large = 0L
        File(volume.rootPath).walkTopDown().onEnter { it.canRead() }.forEach { f ->
            currentCoroutineContext().ensureActive()
            if (f.isFile) {
                val len = f.length()
                val cat = FileCategory.fromExtension(f.extension)
                sums[cat] = sums.getValue(cat) + len
                if (len >= StorageBreakdown.LARGE_FILE_THRESHOLD) large += len
            }
        }
        val downloads = File(volume.rootPath, Environment.DIRECTORY_DOWNLOADS).walkTopDown()
            .filter { it.isFile }.sumOf { it.length() }
        val attributed = sums.values.sum()
        StorageBreakdown(volume, sums, downloads, large, (volume.usedBytes - attributed).coerceAtLeast(0))
    }

    override fun search(query: SearchQuery): Flow<FileItem> = flow {
        val root = File(query.rootPath)
        val needle = query.text.trim().lowercase()
        var emitted = 0
        for (f in root.walkTopDown().onEnter { it == root || query.includeHidden || !(it.isHidden || it.name.startsWith(".")) }) {
            currentCoroutineContext().ensureActive()
            if (f == root) continue
            if (!query.includeHidden && (f.isHidden || f.name.startsWith("."))) continue
            if (needle.isNotEmpty() && !f.name.lowercase().contains(needle)) continue
            if (query.categories.isNotEmpty() && (f.isDirectory || FileCategory.fromExtension(f.extension) !in query.categories)) continue
            if (f.isFile) {
                val len = f.length()
                if (query.minSizeBytes != null && len < query.minSizeBytes) continue
                if (query.maxSizeBytes != null && len > query.maxSizeBytes) continue
            } else if (query.minSizeBytes != null || query.maxSizeBytes != null) continue
            if (query.modifiedAfterMs != null && f.lastModified() < query.modifiedAfterMs) continue
            emit(f.toFileItem())
            if (++emitted >= query.limit) break
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun createFolder(parent: String, name: String) = withContext(Dispatchers.IO) {
        runCatching {
            require(isValidName(name)) { "Invalid folder name" }
            val dir = File(parent, name)
            check(!dir.exists()) { "\"$name\" already exists" }
            check(dir.mkdirs()) { "Could not create folder" }
            dir.absolutePath
        }
    }

    override suspend fun rename(path: String, newName: String) = withContext(Dispatchers.IO) {
        runCatching {
            require(isValidName(newName) || newName.startsWith(".rn_tmp_")) { "Invalid name" }
            val src = File(path)
            val dst = File(src.parentFile, newName)
            check(!dst.exists() || dst.canonicalPath == src.canonicalPath) { "\"$newName\" already exists" }
            check(src.renameTo(dst)) { "Rename failed" }
            dst.absolutePath
        }
    }

    private fun isValidName(n: String) = n.isNotBlank() && n != "." && n != ".." && '/' !in n && '\u0000' !in n && n.length <= 255

    override suspend fun deletePermanently(paths: List<String>) = withContext(Dispatchers.IO) {
        runCatching {
            val failed = paths.filter { !File(it).deleteRecursively() }
            check(failed.isEmpty()) { "Could not delete ${failed.size} item(s)" }
        }
    }

    override suspend fun details(path: String, withChecksums: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(path)
            val item = f.toFileItem()
            val files = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.toList() else listOf(f)
            val perms = listOf(if (f.canRead()) "r" else "-", if (f.canWrite()) "w" else "-", if (f.canExecute()) "x" else "-").joinToString("")
            val (sha, md5) = if (withChecksums && f.isFile) hash(f, "SHA-256") to hash(f, "MD5") else null to null
            FileDetails(
                item = item,
                mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.extension),
                permissions = perms,
                totalSizeBytes = files.sumOf { it.length() },
                itemCount = if (f.isDirectory) files.size else null,
                sha256 = sha, md5 = md5,
            )
        }
    }

    companion object {
        fun hash(file: File, algo: String): String {
            val md = MessageDigest.getInstance(algo)
            file.inputStream().buffered().use { ins ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
