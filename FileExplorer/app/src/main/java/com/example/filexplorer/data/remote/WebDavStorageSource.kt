package com.example.filexplorer.data.remote

import com.example.filexplorer.domain.model.ConnectionState
import com.example.filexplorer.domain.model.FileItem
import com.example.filexplorer.domain.model.RemoteAccount
import com.example.filexplorer.domain.repository.RemoteSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** WebDAV provider (Nextcloud, ownCloud, most NAS boxes). Paths passed in are remote paths like "/Docs". */
class WebDavStorageSource(override val account: RemoteAccount, password: String, http: OkHttpClient) : RemoteSource {
    private val client = WebDavClient(http, account.url, account.username, password, account.allowInsecure)
    override val id = account.id
    override val displayName = account.name
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connection: StateFlow<ConnectionState> = _state.asStateFlow()

    private fun friendly(e: Exception): Exception = when (e) {
        is WebDavException, is IllegalArgumentException -> e
        is UnknownHostException -> java.io.IOException("Server not found. Check the address and your connection")
        is SocketTimeoutException -> java.io.IOException("The server took too long to respond")
        is SSLException -> java.io.IOException("Secure connection failed (the certificate may not be trusted)")
        else -> e
    }

    /** Runs blocking network code off the main thread. [block] gets the coroutine Job so long transfers can honour cancellation. */
    private suspend fun <T> io(block: (Job) -> T): Result<T> = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext().job
        try {
            Result.success(block(job)).also { _state.value = ConnectionState.Connected }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val f = friendly(e)
            _state.value = ConnectionState.Error(f.message ?: "Connection failed")
            Result.failure(f)
        }
    }

    private fun DavEntry.toItem() = FileItem(RemotePaths.build(account.id, path), name, isDirectory, sizeBytes, modifiedMs, name.startsWith("."))

    override suspend fun connect() = io { client.list("/") }.map { }
    override suspend fun disconnect() { _state.value = ConnectionState.Disconnected }
    override suspend fun list(path: String) = io { client.list(path).map { it.toItem() } }
    override suspend fun stat(path: String) = io { client.stat(path).toItem() }

    override suspend fun download(remotePath: String, dest: File, onBytes: (Int) -> Unit): Result<Unit> = io { job ->
        val parent = dest.absoluteFile.parentFile
            ?: throw IllegalArgumentException("Invalid download destination: ${dest.path}")
        check(parent.mkdirs() || parent.isDirectory) { "Could not create download folder: ${parent.path}" }
        val tmp = Files.createTempFile(parent.toPath(), ".${dest.name}.", ".part").toFile()
        try {
            tmp.outputStream().buffered().use { out ->
                client.download(remotePath, out) { n -> job.ensureActive(); onBytes(n) }
                out.flush()
            }
            job.ensureActive()
            try {
                Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            tmp.delete()
        }
    }

    /** Downloads a file or a whole folder into [destDir] (never overwrites: collisions get " (1)"). Returns the file count. */
    override suspend fun downloadTree(remotePath: String, destDir: File, onBytes: (Int) -> Unit): Result<Int> = io { job ->
        fun fetch(path: String, into: File): Int {
            job.ensureActive()
            val entry = client.stat(path)
            val name = entry.name.ifEmpty { account.name }
            check(into.mkdirs() || into.isDirectory) { "Could not create download folder: ${into.path}" }
            if (entry.isDirectory) {
                val dir = unique(File(into, name))
                check(dir.mkdirs() || dir.isDirectory) { "Could not create folder: ${dir.path}" }
                return client.list(path).sumOf { fetch(it.path, dir) }
            }
            val target = unique(File(into, name))
            val tmp = Files.createTempFile(into.toPath(), ".${target.name}.", ".part").toFile()
            try {
                tmp.outputStream().buffered().use { out ->
                    client.download(path, out) { n -> job.ensureActive(); onBytes(n) }
                    out.flush()
                }
                job.ensureActive()
                Files.move(tmp.toPath(), target.toPath())
            } finally { tmp.delete() }
            return 1
        }
        fetch(remotePath, destDir)
    }

    private fun unique(f: File): File {
        if (!f.exists()) return f
        val base = if (f.isDirectory) f.name else f.nameWithoutExtension
        val ext = if (f.isDirectory || f.extension.isEmpty()) "" else "." + f.extension
        var i = 1; var c: File
        do { c = File(f.parentFile, "$base ($i)$ext"); i++ } while (c.exists())
        return c
    }

    /** Uploads without overwriting: if the name is taken the remote file becomes "name (1).ext". Returns the final remote path. */
    override suspend fun upload(remoteDir: String, name: String, input: InputStream, length: Long, onBytes: (Int) -> Unit): Result<String> = io { job ->
        val taken = client.list(remoteDir).map { it.name }.toSet()
        val finalName = uniqueName(name, taken)
        val target = RemotePaths.child(remoteDir, finalName)
        client.upload(target, input, length) { n -> job.ensureActive(); onBytes(n) }
        target
    }

    override suspend fun mkdir(parent: String, name: String) = io { require(name.isNotBlank() && '/' !in name) { "Invalid folder name" }; client.mkcol(RemotePaths.child(parent, name)) }
    override suspend fun delete(paths: List<String>) = io { paths.forEach { client.delete(it) } }
    override suspend fun rename(path: String, newName: String) = io {
        require(newName.isNotBlank() && '/' !in newName) { "Invalid name" }
        client.move(path, RemotePaths.child(RemotePaths.parentOf(path), newName))
    }

    /** Server-side COPY/MOVE into [destDir]; the new name never collides ("name (1).ext"). Returns the new remote path. */
    override suspend fun transferInto(from: String, destDir: String, move: Boolean): Result<String> = io {
        val fromSegs = RemotePaths.segments(from)
        val destSegs = RemotePaths.segments(destDir)
        require(destSegs.size < fromSegs.size || destSegs.take(fromSegs.size) != fromSegs) { "Cannot put a folder inside itself" }
        val taken = client.list(destDir).map { it.name }.toSet()
        val to = RemotePaths.child(destDir, uniqueName(fromSegs.last(), taken))
        if (move) client.move(from, to) else client.copy(from, to)
        to
    }

    /** Uploads a local file or folder tree into [remoteDir]. Returns the number of files sent. */
    override suspend fun uploadTree(local: File, remoteDir: String, onBytes: (Int) -> Unit): Result<Int> = io { job ->
        fun up(f: File, dir: String, dirIsFresh: Boolean): Int {
            job.ensureActive()
            val name = if (dirIsFresh) f.name else uniqueName(f.name, client.list(dir).map { it.name }.toSet())
            val target = RemotePaths.child(dir, name)
            if (f.isDirectory) {
                client.mkcol(target)
                val children = f.listFiles() ?: throw java.io.IOException("Could not read local folder: ${f.path}")
                return children.sumOf { up(it, target, true) }     // brand-new folder: no name collisions possible
            }
            f.inputStream().use { client.upload(target, it, f.length()) { n -> job.ensureActive(); onBytes(n) } }
            return 1
        }
        up(local, remoteDir, false)
    }
}

fun uniqueName(name: String, taken: Set<String>): String {
    if (name !in taken) return name
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var i = 1; var c: String
    do { c = "$base ($i)$ext"; i++ } while (c in taken)
    return c
}
