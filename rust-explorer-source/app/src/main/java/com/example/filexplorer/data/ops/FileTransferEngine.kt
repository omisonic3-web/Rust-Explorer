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
import java.io.IOException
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
            val parent = dst.parentFile ?: throw IOException("Destination has no parent directory")
            check(parent.isDirectory || parent.mkdirs()) { "Could not create destination directory" }
            val temp = File.createTempFile(".${dst.name}.", ".part", parent)
            try {
                src.inputStream().use { input ->
                    temp.outputStream().use { out ->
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
                        out.fd.sync()
                    }
                }
                temp.setLastModified(src.lastModified())
                // Keep a rollback copy of the old destination until the staged file is in place.
                var backup: File? = null
                if (dst.exists()) {
                    val candidate = File.createTempFile(".${dst.name}.", ".backup", parent)
                    check(candidate.delete()) { "Could not prepare destination backup" }
                    check(dst.renameTo(candidate)) { "Could not move existing destination aside" }
                    backup = candidate
                }
                try {
                    check(temp.renameTo(dst)) { "Could not move completed temporary file into place" }
                    backup?.deleteRecursively()
                    backup = null
                } catch (e: Exception) {
                    val previous = backup
                    if (previous != null && previous.exists() && !previous.renameTo(dst)) {
                        throw IOException("Replacement failed and the previous destination could not be restored", e)
                    }
                    throw e
                }
            } finally {
                if (temp.exists()) temp.delete()
            }
        }

        suspend fun transfer(src: File, dir: File) {
            currentCoroutineContext().ensureActive()
            var target = File(dir, src.name)
            val sameFile = target.exists() && target.canonicalPath == src.canonicalPath

            if (src.isDirectory && (dir.canonicalPath == src.canonicalPath || dir.canonicalPath.startsWith(src.canonicalPath + File.separator))) {
                failed += "${src.name}: cannot copy a folder into itself"
                return
            }
            if (sameFile && req.type == TransferType.MOVE) {
                skipped++
                done += sizeOf(src)
                report(src.name)
                return
            }

            try {
                if (target.exists()) {
                    if (src.isDirectory && target.isDirectory && !sameFile) {
                        // Merge folders, but keep the source if any child fails.
                        val failuresBeforeChildren = failed.size
                        val children = src.listFiles() ?: throw IOException("Could not read source folder: ${src.name}")
                        children.forEach { transfer(it, target) }
                        if (req.type == TransferType.MOVE && failed.size == failuresBeforeChildren) {
                            if (!src.delete() && src.exists()) {
                                failed += "${src.name}: transferred contents, but could not remove source folder"
                            }
                        }
                        if (failed.size == failuresBeforeChildren) {
                            completed += src.absolutePath to target.absolutePath
                        }
                        return
                    }

                    val resolution = if (sameFile) ConflictResolution(ConflictDecision.KEEP_BOTH)
                    else applyAll ?: resolver(Conflict(src.absolutePath, target.absolutePath, src.isDirectory))
                        .also { if (it.applyToAll) applyAll = it }

                    when (resolution.decision) {
                        ConflictDecision.SKIP -> {
                            skipped++
                            done += sizeOf(src)
                            report(src.name)
                            return
                        }
                        ConflictDecision.REPLACE -> {
                            // File replacement is deferred until the temporary copy is complete.
                            // Directory replacement still needs the old tree removed before creating the new one.
                            if (src.isDirectory) {
                                check(target.deleteRecursively() || !target.exists()) {
                                    "Could not remove existing destination: ${target.name}"
                                }
                            }
                        }
                        ConflictDecision.KEEP_BOTH -> target = uniqueSibling(target)
                    }
                }

                if (src.isDirectory) {
                    check(target.mkdirs() || target.isDirectory) { "Could not create destination folder: ${target.name}" }
                    val failuresBeforeChildren = failed.size
                    val children = src.listFiles() ?: throw IOException("Could not read source folder: ${src.name}")
                    children.forEach { transfer(it, target) }

                    if (req.type == TransferType.MOVE && failed.size == failuresBeforeChildren) {
                        if (!src.delete() && src.exists()) {
                            failed += "${src.name}: copied contents, but could not remove source folder"
                        }
                    }
                    if (failed.size == failuresBeforeChildren) {
                        completed += src.absolutePath to target.absolutePath
                    }
                } else {
                    val len = src.length()
                    if (req.type == TransferType.MOVE && src.renameTo(target)) {
                        done += len
                        report(src.name)
                    } else {
                        copyFile(src, target)
                        if (req.type == TransferType.MOVE) {
                            check(src.delete()) { "Copied file, but could not delete source" }
                        }
                    }
                    completed += src.absolutePath to target.absolutePath
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += "${src.name}: ${e.message ?: e.javaClass.simpleName}"
            }
        }

        for (s in req.sources) transfer(File(s), destDir)
        TransferResult(completed, skipped, failed)
    }

    private fun sizeOf(f: File): Long =
        if (f.isFile) f.length()
        else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
