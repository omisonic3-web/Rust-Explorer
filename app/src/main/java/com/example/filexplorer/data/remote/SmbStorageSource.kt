package com.example.filexplorer.data.remote

import com.example.filexplorer.domain.model.ConnectionState
import com.example.filexplorer.domain.model.FileItem
import com.example.filexplorer.domain.model.RemoteAccount
import com.example.filexplorer.domain.repository.RemoteSource
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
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
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** "/a/b" -> "a\b" (SMB paths are relative to the share root and use backslashes). Traversal segments are dropped. */
fun toSmbPath(path: String): String = RemotePaths.segments(path).joinToString("\\")

/** SMB2/3 file share (Windows, Samba, most NAS). [account.url] holds "host" or "host:port"; [account.share] the share name. */
class SmbStorageSource(override val account: RemoteAccount, private val password: String) : RemoteSource {
    override val id = account.id
    override val displayName = account.name
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connection: StateFlow<ConnectionState> = _state.asStateFlow()

    private val client = SMBClient(SmbConfig.builder().withTimeout(20, TimeUnit.SECONDS).withSoTimeout(30, TimeUnit.SECONDS).build())
    private var diskShare: DiskShare? = null

    @Synchronized
    private fun share(): DiskShare {
        diskShare?.takeIf { it.isConnected }?.let { return it }
        val host = account.url.substringBefore(':').trim()
        val port = account.url.substringAfter(':', "").toIntOrNull()
        val conn = if (port != null) client.connect(host, port) else client.connect(host)
        val ctx = if (account.username.isBlank()) AuthenticationContext.anonymous()
                  else AuthenticationContext(account.username, password.toCharArray(), account.domain.ifBlank { null })
        val s = conn.authenticate(ctx).connectShare(account.share) as? DiskShare ?: throw IOException("\"${account.share}\" is not a file share")
        diskShare = s
        return s
    }

    @Synchronized private fun reset() { runCatching { diskShare?.close() }; diskShare = null }

    private fun friendly(e: Exception): Exception = when (e) {
        is SMBApiException -> IOException(when (e.status.name) {
            "STATUS_LOGON_FAILURE" -> "Wrong username or password"
            "STATUS_BAD_NETWORK_NAME" -> "Share \"${account.share}\" not found"
            "STATUS_ACCESS_DENIED" -> "Access denied"
            "STATUS_OBJECT_NAME_NOT_FOUND", "STATUS_OBJECT_PATH_NOT_FOUND" -> "Not found on the server"
            "STATUS_OBJECT_NAME_COLLISION" -> "An item with that name already exists"
            "STATUS_DISK_FULL" -> "The server is out of storage"
            else -> "Server error ${e.status.name}"
        })
        is UnknownHostException -> IOException("Server not found. Check the address and your connection")
        is ConnectException, is SocketTimeoutException -> IOException("Cannot reach the server")
        else -> e
    }

    private suspend fun <T> io(block: (Job) -> T): Result<T> = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext().job
        try {
            Result.success(block(job)).also { _state.value = ConnectionState.Connected }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (e is IOException || e is com.hierynomus.protocol.transport.TransportException) reset()   // reconnect next time
            val f = friendly(e)
            _state.value = ConnectionState.Error(f.message ?: "Connection failed")
            Result.failure(f)
        }
    }

    private data class Entry(val name: String, val isDir: Boolean, val size: Long, val modified: Long)

    private fun entries(path: String): List<Entry> = share().list(toSmbPath(path))
        .filter { it.fileName != "." && it.fileName != ".." }
        .map { Entry(it.fileName, EnumWithValue.EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY), it.endOfFile, it.lastWriteTime.toEpochMillis()) }

    private fun Entry.toItem(dir: String) = FileItem(RemotePaths.build(account.id, RemotePaths.child(dir, name)), name, isDir, if (isDir) 0 else size, modified, name.startsWith("."))

    private fun exists(p: String) = share().fileExists(p) || share().folderExists(p)

    private fun openRead(p: String) = share().openFile(p, EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
    private fun createNew(p: String) = share().openFile(p, EnumSet.of(AccessMask.GENERIC_WRITE), EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL), SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_CREATE, null)

    private fun pump(input: InputStream, out: java.io.OutputStream, job: Job, onBytes: (Int) -> Unit) {
        val buf = ByteArray(64 * 1024)
        while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); job.ensureActive(); onBytes(n) }
    }

    override suspend fun connect() = io { share() }.map { }
    override suspend fun disconnect() { reset(); _state.value = ConnectionState.Disconnected }
    override suspend fun list(path: String) = io { entries(path).map { it.toItem(path) } }

    override suspend fun stat(path: String) = io {
        if (RemotePaths.segments(path).isEmpty()) FileItem(RemotePaths.build(account.id, "/"), account.name, true, 0, 0)
        else share().getFileInformation(toSmbPath(path)).let { i ->
            FileItem(RemotePaths.build(account.id, path), RemotePaths.segments(path).last(), i.standardInformation.isDirectory,
                i.standardInformation.endOfFile, i.basicInformation.lastWriteTime.toEpochMillis())
        }
    }

    override suspend fun download(remotePath: String, dest: File, onBytes: (Int) -> Unit): Result<Unit> = io { job ->
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, ".${dest.name}.part")
        try {
            openRead(toSmbPath(remotePath)).use { f -> f.inputStream.use { inp -> tmp.outputStream().buffered().use { pump(inp, it, job, onBytes) } } }
            check(tmp.renameTo(dest) || (dest.delete() && tmp.renameTo(dest))) { "Could not save ${dest.name}" }
        } finally { tmp.delete() }
    }

    override suspend fun downloadTree(remotePath: String, destDir: File, onBytes: (Int) -> Unit): Result<Int> = io { job ->
        fun fetch(path: String, into: File): Int {
            job.ensureActive()
            val segs = RemotePaths.segments(path)
            val isDir = segs.isEmpty() || share().folderExists(toSmbPath(path))
            val name = segs.lastOrNull() ?: account.name
            val target = uniqueLocal(File(into, name))
            if (isDir) { target.mkdirs(); return entries(path).sumOf { fetch(RemotePaths.child(path, it.name), target) } }
            into.mkdirs()
            val tmp = File(into, ".${target.name}.part")
            try {
                openRead(toSmbPath(path)).use { f -> f.inputStream.use { inp -> tmp.outputStream().buffered().use { pump(inp, it, job, onBytes) } } }
                check(tmp.renameTo(target)) { "Could not save ${target.name}" }
            } finally { tmp.delete() }
            return 1
        }
        fetch(remotePath, destDir)
    }

    private fun uniqueLocal(f: File): File {
        if (!f.exists()) return f
        val base = if (f.isDirectory) f.name else f.nameWithoutExtension
        val ext = if (f.isDirectory || f.extension.isEmpty()) "" else "." + f.extension
        var i = 1; var c: File
        do { c = File(f.parentFile, "$base ($i)$ext"); i++ } while (c.exists())
        return c
    }

    override suspend fun upload(remoteDir: String, name: String, input: InputStream, length: Long, onBytes: (Int) -> Unit): Result<String> = io { job ->
        val finalName = uniqueName(name, entries(remoteDir).map { it.name }.toSet())
        val target = RemotePaths.child(remoteDir, finalName)
        createNew(toSmbPath(target)).use { f -> f.outputStream.use { pump(input, it, job, onBytes) } }
        target
    }

    override suspend fun uploadTree(local: File, remoteDir: String, onBytes: (Int) -> Unit): Result<Int> = io { job ->
        fun up(f: File, dir: String, fresh: Boolean): Int {
            job.ensureActive()
            val name = if (fresh) f.name else uniqueName(f.name, entries(dir).map { it.name }.toSet())
            val target = RemotePaths.child(dir, name)
            if (f.isDirectory) { share().mkdir(toSmbPath(target)); return f.listFiles()?.sumOf { up(it, target, true) } ?: 0 }
            f.inputStream().use { inp -> createNew(toSmbPath(target)).use { out -> out.outputStream.use { pump(inp, it, job, onBytes) } } }
            return 1
        }
        up(local, remoteDir, false)
    }

    override suspend fun mkdir(parent: String, name: String) = io {
        require(name.isNotBlank() && '/' !in name && '\\' !in name) { "Invalid folder name" }
        val p = toSmbPath(RemotePaths.child(parent, name))
        check(!exists(p)) { "A folder with that name already exists" }
        share().mkdir(p)
    }

    override suspend fun delete(paths: List<String>) = io {
        paths.forEach { val p = toSmbPath(it); if (share().folderExists(p)) share().rmdir(p, true) else share().rm(p) }
    }

    private fun renameTo(from: String, to: String) {
        check(!exists(to)) { "An item with that name already exists" }
        share().open(from, EnumSet.of(AccessMask.DELETE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null).use { it.rename(to) }
    }

    override suspend fun rename(path: String, newName: String) = io {
        require(newName.isNotBlank() && '/' !in newName && '\\' !in newName) { "Invalid name" }
        renameTo(toSmbPath(path), toSmbPath(RemotePaths.child(RemotePaths.parentOf(path), newName)))
    }

    /** Move = rename inside the share (instant). Copy streams through the phone because SMB has no portable server-side copy. */
    override suspend fun transferInto(from: String, destDir: String, move: Boolean): Result<String> = io { job ->
        val fromSegs = RemotePaths.segments(from); val destSegs = RemotePaths.segments(destDir)
        require(destSegs.size < fromSegs.size || destSegs.take(fromSegs.size) != fromSegs) { "Cannot put a folder inside itself" }
        val to = RemotePaths.child(destDir, uniqueName(fromSegs.last(), entries(destDir).map { it.name }.toSet()))
        if (move) { renameTo(toSmbPath(from), toSmbPath(to)); return@io to }
        fun copy(src: String, dst: String) {
            job.ensureActive()
            if (share().folderExists(toSmbPath(src))) {
                share().mkdir(toSmbPath(dst))
                entries(src).forEach { copy(RemotePaths.child(src, it.name), RemotePaths.child(dst, it.name)) }
            } else openRead(toSmbPath(src)).use { i -> i.inputStream.use { inp -> createNew(toSmbPath(dst)).use { o -> o.outputStream.use { pump(inp, it, job) { } } } } }
        }
        copy(from, to)
        to
    }
}
