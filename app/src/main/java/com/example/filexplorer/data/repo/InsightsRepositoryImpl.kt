package com.example.filexplorer.data.repo

import com.example.filexplorer.data.engine.RustEngine
import com.example.filexplorer.data.local.toFileItem
import com.example.filexplorer.data.prefs.AppPreferences
import com.example.filexplorer.domain.model.FileItem
import com.example.filexplorer.domain.repository.InsightsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class InsightsRepositoryImpl @Inject constructor(private val prefs: AppPreferences) : InsightsRepository {

    private fun files(root: String) = File(root).walkTopDown().onEnter { it.canRead() && !it.name.startsWith(".FileExplorerTrash") }.filter { it.isFile }

    override suspend fun largest(root: String, limit: Int) = withContext(Dispatchers.IO) {
        files(root).sortedByDescending { it.length() }.take(limit).map { it.toFileItem() }.toList()
    }

    /** size -> (4 KB head+tail fingerprint) -> full SHA-256. Cheap filters first, so we only fully hash real candidates. */
    override suspend fun duplicates(root: String, onProgress: (String) -> Unit): List<List<FileItem>> {
        if (RustEngine.available && prefs.settings.first().useRustEngine) {
            try { return duplicatesWith(root, useRust = true, onProgress) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) { /* fall back to Kotlin */ }
        }
        return duplicatesWith(root, useRust = false, onProgress)
    }

    /** Strict variant (no fallback) used by the Settings benchmark. */
    suspend fun duplicatesWith(root: String, useRust: Boolean, onProgress: (String) -> Unit = {}): List<List<FileItem>> =
        if (useRust) withContext(Dispatchers.IO) { RustEngine.duplicates(root).map { g -> g.paths.map { File(it).toFileItem() } } }
        else duplicatesKotlin(root, onProgress)

    private suspend fun duplicatesKotlin(root: String, onProgress: (String) -> Unit): List<List<FileItem>> = withContext(Dispatchers.IO) {
        val bySize = files(root).filter { it.length() > 0 }.groupBy { it.length() }.filterValues { it.size > 1 }
        val result = mutableListOf<List<FileItem>>()
        for ((_, sameSize) in bySize) {
            currentCoroutineContext().ensureActive()
            val byFingerprint = sameSize.groupBy { fingerprint(it) }.filterValues { it.size > 1 }
            for ((_, candidates) in byFingerprint) {
                val byHash = candidates.groupBy { onProgress(it.name); StorageRepositoryImpl.hash(it, "SHA-256") }.filterValues { it.size > 1 }
                byHash.values.forEach { g -> result += g.map { it.toFileItem() } }
            }
        }
        result.sortedByDescending { it.first().sizeBytes * (it.size - 1) }   // most reclaimable first
    }

    private fun fingerprint(f: File): String {
        val md = MessageDigest.getInstance("SHA-1")
        RandomAccessFile(f, "r").use { raf ->
            val buf = ByteArray(4096)
            var n = raf.read(buf); if (n > 0) md.update(buf, 0, n)
            if (raf.length() > 8192) { raf.seek(raf.length() - 4096); n = raf.read(buf); if (n > 0) md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    override suspend fun emptyFolders(root: String) = withContext(Dispatchers.IO) {
        File(root).walkBottomUp().filter { it.isDirectory && it.path != root && it.list()?.isEmpty() == true && !it.name.startsWith(".") }
            .map { it.toFileItem() }.toList()
    }

    override suspend fun oldDownloads(downloadsDir: String, olderThanDays: Int) = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - olderThanDays * 86_400_000L
        File(downloadsDir).listFiles()?.filter { it.lastModified() < cutoff }?.sortedBy { it.lastModified() }?.map { it.toFileItem() } ?: emptyList()
    }
}
