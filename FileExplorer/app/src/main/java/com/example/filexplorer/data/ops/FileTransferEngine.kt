package com.example.filexplorer.data.ops

import com.example.filexplorer.data.repo.uniqueSibling
import com.example.filexplorer.domain.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileTransferEngine @Inject constructor() {

    suspend fun execute(
        req: TransferRequest,
        paused: StateFlow<Boolean>,
        resolver: suspend (Conflict) -> ConflictResolution,
        onProgress: (TransferProgress) -> Unit,
    ): TransferResult = withContext(Dispatchers.IO) {
        val destDir = File(req.destDir)
        val total = req.sources.sumOf { sizeOf(File(it)) }
        var done = 0L
        var skipped = 0
        var applyAll: ConflictResolution? = null
        val completed = mutableListOf<Pair<String, String>>()
        val failed = mutableListOf<String>()

        fun report(name: String) = onProgress(TransferProgress(done, total, name))

        suspend fun copyFile(src: File, dst: File) {
            src.inputStream().use { input ->
                dst.outputStream().use { out ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (paused.value) paused.first { !it }
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        report(src.name)
                    }
                }
            }
            dst.setLastModified(src.lastModified())
        }

        suspend fun transfer(src: File, dir: File) {
            currentCoroutineContext().ensureActive()
            var target = File(dir, src.name)
            val sameFile = target.exists() && target.canonicalPath == src.canonicalPath

            if (src.isDirectory && (dir.canonicalPath == src.canonicalPath || dir.canonicalPath.startsWith(src.canonicalPath + File.separator))) {
                failed += "${src.name}: cannot copy a folder into itself"; return
            }
            if (sameFile && req.type == TransferType.MOVE) { skipped++; done += sizeOf(src); return }   // no-op move

            if (target.exists()) {
                if (src.isDirectory && target.isDirectory && !sameFile) {
                    // folders merge silently; conflicts are asked per file inside
                    src.listFiles()?.forEach { transfer(it, target) }
                    if (req.type == TransferType.MOVE) src.delete()   // only succeeds when empty
                    return
                }
                val resolution = if (sameFile) ConflictResolution(ConflictDecision.KEEP_BOTH)
                else applyAll ?: resolver(Conflict(src.absolutePath, target.absolutePath, src.isDirectory)).also { if (it.applyToAll) applyAll = it }
                when (resolution.decision) {
                    ConflictDecision.SKIP -> { skipped++; done += sizeOf(src); report(src.name); return }
                    ConflictDecision.REPLACE -> target.deleteRecursively()
                    ConflictDecision.KEEP_BOTH -> target = uniqueSibling(target)
                }
            }

            runCatching {
                if (src.isDirectory) {
                    check(target.mkdirs()) { "mkdirs failed" }
                    src.listFiles()?.forEach { transfer(it, target) }
                    if (req.type == TransferType.MOVE) src.delete()
                } else {
                    val len = src.length()
                    if (req.type == TransferType.MOVE && src.renameTo(target)) {
                        done += len; report(src.name)
                    } else {
                        copyFile(src, target)
                        if (req.type == TransferType.MOVE) check(src.delete()) { "copied but could not delete source" }
                    }
                }
                completed += src.absolutePath to target.absolutePath
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                failed += "${src.name}: ${it.message}"
            }
        }

        for (s in req.sources) transfer(File(s), destDir)
        TransferResult(completed, skipped, failed)
    }

    private fun sizeOf(f: File): Long = if (f.isFile) f.length() else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
