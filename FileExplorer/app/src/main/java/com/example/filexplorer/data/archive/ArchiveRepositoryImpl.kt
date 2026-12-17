package com.example.filexplorer.data.archive

import com.example.filexplorer.domain.model.ArchiveEntry
import com.example.filexplorer.domain.model.ArchiveFormat
import com.example.filexplorer.domain.repository.ArchiveRepository
import com.github.junrar.Archive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ArchiveRepositoryImpl @Inject constructor() : ArchiveRepository {

    private enum class Kind { ZIP, SEVEN_Z, TAR, TAR_GZ, GZ, RAR }

    private fun kindOf(f: File): Kind {
        val n = f.name.lowercase()
        return when {
            n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".apk") -> Kind.ZIP
            n.endsWith(".7z") -> Kind.SEVEN_Z
            n.endsWith(".tar.gz") || n.endsWith(".tgz") -> Kind.TAR_GZ
            n.endsWith(".tar") -> Kind.TAR
            n.endsWith(".gz") -> Kind.GZ
            n.endsWith(".rar") -> Kind.RAR
            else -> throw IllegalArgumentException("Unsupported archive type: ${f.name}")
        }
    }

    /** Streams every entry once. [open] is lazy and only valid inside [action]. */
    private suspend fun forEachEntry(file: File, action: suspend (ArchiveEntry, () -> InputStream) -> Unit) {
        when (kindOf(file)) {
            Kind.ZIP -> ZipFile(file).use { z ->
                for (e in z.entries()) action(ArchiveEntry(e.name, e.isDirectory, e.size.coerceAtLeast(0))) { z.getInputStream(e) }
            }
            Kind.SEVEN_Z -> SevenZFile.builder().setFile(file).get().use { sz ->
                val stream = object : InputStream() {
                    override fun read() = sz.read()
                    override fun read(b: ByteArray, off: Int, len: Int) = sz.read(b, off, len)
                }
                while (true) {
                    val e = sz.nextEntry ?: break
                    action(ArchiveEntry(e.name, e.isDirectory, e.size)) { stream }
                }
            }
            Kind.TAR, Kind.TAR_GZ -> {
                val raw = file.inputStream().buffered()
                TarArchiveInputStream(if (kindOf(file) == Kind.TAR_GZ) GzipCompressorInputStream(raw) else raw).use { tar ->
                    while (true) {
                        val e = tar.nextEntry ?: break
                        action(ArchiveEntry(e.name, e.isDirectory, e.size)) { tar }
                    }
                }
            }
            Kind.GZ -> GzipCompressorInputStream(file.inputStream().buffered()).use { gz ->
                action(ArchiveEntry(file.nameWithoutExtension, false, -1)) { gz }
            }
            Kind.RAR -> Archive(file).use { rar ->
                for (h in rar.fileHeaders) action(ArchiveEntry(h.fileName.replace('\\', '/'), h.isDirectory, h.fullUnpackSize)) { rar.getInputStream(h) }
            }
        }
    }

    override suspend fun listEntries(archivePath: String) = withContext(Dispatchers.IO) {
        runCatching {
            val out = mutableListOf<ArchiveEntry>()
            forEachEntry(File(archivePath)) { entry, _ ->
                currentCoroutineContext().ensureActive()
                out += entry
            }
            out
        }
    }

    override suspend fun extract(archivePath: String, destDir: String, entries: Set<String>?, onBytes: (Long) -> Unit) =
        withContext(Dispatchers.IO) {
            runCatching {
                val requestedDest = File(destDir)
                require(requestedDest.mkdirs() || requestedDest.isDirectory) {
                    "Could not create extraction destination: ${requestedDest.path}"
                }
                val dest = requestedDest.canonicalFile
                require(dest.isDirectory) { "Extraction destination is not a directory: ${dest.path}" }
                var count = 0
                forEachEntry(File(archivePath)) { entry, open ->
                    currentCoroutineContext().ensureActive()
                    if (entries != null && entry.name !in entries) return@forEachEntry
                    // Reject absolute paths before resolving against the destination. File(parent, child)
                    // may treat an absolute child differently across platforms, so containment alone
                    // is not a sufficient archive-path policy.
                    val archivePath = entry.name.replace('\\\\', '/')
                    require(
                        !archivePath.startsWith("/") &&
                            !archivePath.startsWith("//") &&
                            !Regex("^[A-Za-z]:").containsMatchIn(archivePath)
                    ) { "Unsafe absolute archive entry path: ${entry.name}" }
                    val target = File(dest, archivePath).canonicalFile
                    // zip-slip guard: never write outside the destination
                    require(target.path == dest.path || target.path.startsWith(dest.path + File.separator)) { "Unsafe entry path: ${entry.name}" }
                    if (entry.isDirectory) {
                        require(target.mkdirs() || target.isDirectory) {
                            "Could not create archive directory: ${target.path}"
                        }
                        return@forEachEntry
                    }
                    val parent = target.parentFile
                        ?: throw IllegalArgumentException("Invalid destination for archive entry: ${entry.name}")
                    require(parent.mkdirs() || parent.isDirectory) { "Could not create destination folder: ${parent.path}" }

                    // Write beside the destination first. A corrupt/cancelled entry must
                    // never truncate an existing file or leave a partially extracted one.
                    val temporary = Files.createTempFile(parent.toPath(), ".${target.name}.", ".extracting").toFile()
                    try {
                        open().use { input ->
                            temporary.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    onBytes(n.toLong())
                                }
                                out.fd.sync()
                            }
                        }
                        try {
                            Files.move(
                                temporary.toPath(),
                                target.toPath(),
                                StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING
                            )
                        } catch (_: AtomicMoveNotSupportedException) {
                            Files.move(
                                temporary.toPath(),
                                target.toPath(),
                                StandardCopyOption.REPLACE_EXISTING
                            )
                        }
                    } finally {
                        temporary.delete()
                    }
                    count++
                }
                count
            }
        }

    override suspend fun compress(sources: List<String>, destArchive: String, format: ArchiveFormat, onBytes: (Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val dest = File(destArchive)
            runCatching {
                val parent = dest.absoluteFile.parentFile
                    ?: throw IllegalArgumentException("Invalid archive destination: $destArchive")
                require(parent.mkdirs() || parent.isDirectory) {
                    "Could not create archive destination folder: ${parent.path}"
                }
                val temporary = Files.createTempFile(parent.toPath(), ".${dest.name}.", ".creating").toFile()
                try {
                    val files = sources.map(::File).flatMap { root ->
                        require(root.exists()) { "Source does not exist: ${root.path}" }
                        val base = root.absoluteFile.parentFile
                            ?: throw IllegalArgumentException("Invalid source path: ${root.path}")
                        (if (root.isDirectory) root.walkTopDown().toList() else listOf(root))
                            .map { it to it.relativeTo(base).path.replace('\\', '/') }
                    }
                    when (format) {
                        ArchiveFormat.ZIP -> ZipOutputStream(temporary.outputStream().buffered()).use { zip ->
                            for ((f, name) in files) {
                                currentCoroutineContext().ensureActive()
                                if (f.isDirectory) { zip.putNextEntry(ZipEntry("$name/")); zip.closeEntry(); continue }
                                zip.putNextEntry(ZipEntry(name).apply { time = f.lastModified() })
                                f.inputStream().use { input ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        zip.write(buf, 0, n)
                                        onBytes(n.toLong())
                                    }
                                }
                                zip.closeEntry()
                            }
                        }
                        ArchiveFormat.SEVEN_Z -> SevenZOutputFile(temporary).use { sz ->
                            for ((f, name) in files) {
                                currentCoroutineContext().ensureActive()
                                sz.putArchiveEntry(sz.createArchiveEntry(f, name))
                                if (f.isFile) {
                                    f.inputStream().use { input ->
                                        val buf = ByteArray(64 * 1024)
                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            sz.write(buf, 0, n)
                                            onBytes(n.toLong())
                                        }
                                    }
                                }
                                sz.closeArchiveEntry()
                            }
                        }
                    }
                    // Publish only a complete archive. A failed/cancelled compression
                    // leaves any previous destination untouched.
                    try {
                        Files.move(
                            temporary.toPath(), dest.toPath(),
                            StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING
                        )
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(temporary.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                } finally {
                    temporary.delete()
                }
                Unit
            }
        }
}
