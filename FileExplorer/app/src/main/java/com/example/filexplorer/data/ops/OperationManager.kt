package com.example.filexplorer.data.ops

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.example.filexplorer.domain.model.*
import android.net.Uri
import android.provider.OpenableColumns
import com.example.filexplorer.data.remote.RemotePaths
import com.example.filexplorer.domain.repository.RemoteAccountRepository
import com.example.filexplorer.domain.repository.ArchiveRepository
import com.example.filexplorer.domain.repository.StorageRepository
import com.example.filexplorer.domain.repository.TrashRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface FileOperation {
    data class Transfer(val request: TransferRequest) : FileOperation
    data class Compress(val sources: List<String>, val destArchive: String, val format: ArchiveFormat) : FileOperation
    data class Extract(val archive: String, val destDir: String, val entries: Set<String>?) : FileOperation
    data class DeletePermanently(val paths: List<String>) : FileOperation
    data class Trash(val paths: List<String>) : FileOperation
    data class Restore(val entries: List<TrashEntry>) : FileOperation
    /** Paste where either side is a server. Paths may be local or webdav://… . */
    data class CrossTransfer(val sources: List<String>, val destDir: String, val move: Boolean) : FileOperation
    data class Download(val accountId: String, val remotePaths: List<String>, val destDir: String) : FileOperation
    data class Upload(val accountId: String, val remoteDir: String, val uris: List<String>) : FileOperation
}

sealed interface UndoAction {
    data class MoveBack(val pairs: List<Pair<String, String>>) : UndoAction     // source -> target; undo moves target back
    data class RestoreFromTrash(val entries: List<TrashEntry>) : UndoAction
}

sealed interface OperationState {
    data object Idle : OperationState
    data class Running(val label: String, val progress: Float?, val currentItem: String, val paused: Boolean, val cancellable: Boolean = true) : OperationState
    data class AwaitingConflict(val conflict: Conflict, val running: Running) : OperationState
    data class Finished(val id: Long, val message: String, val isError: Boolean = false, val undo: UndoAction? = null) : OperationState
}

@Singleton
class OperationManager @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val engine: FileTransferEngine,
    private val archive: ArchiveRepository,
    private val storage: StorageRepository,
    private val trash: TrashRepository,
    private val remotes: RemoteAccountRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = Channel<FileOperation>(Channel.UNLIMITED)
    private val _state = MutableStateFlow<OperationState>(OperationState.Idle)
    val state: StateFlow<OperationState> = _state.asStateFlow()
    private val paused = MutableStateFlow(false)
    private var current: Job? = null
    private var pendingConflict: CompletableDeferred<ConflictResolution>? = null
    private var finishedId = 0L

    init {
        scope.launch {
            for (op in queue) {
                paused.value = false
                val job = launch { run(op) }
                current = job
                job.join()
            }
        }
    }

    fun submit(op: FileOperation) {
        ContextCompat.startForegroundService(ctx, Intent(ctx, OperationService::class.java))
        queue.trySend(op)
    }

    fun pause() { paused.value = true; (_state.value as? OperationState.Running)?.let { _state.value = it.copy(paused = true) } }
    fun resume() { paused.value = false; (_state.value as? OperationState.Running)?.let { _state.value = it.copy(paused = false) } }
    fun cancel() { pendingConflict?.cancel(); current?.cancel() }
    fun resolveConflict(r: ConflictResolution) { pendingConflict?.complete(r) }
    fun dismissFinished() { if (_state.value is OperationState.Finished) _state.value = OperationState.Idle }

    fun undo(action: UndoAction) {
        when (action) {
            is UndoAction.RestoreFromTrash -> submit(FileOperation.Restore(action.entries))
            is UndoAction.MoveBack -> {
                // group by original parent so each undo is one transfer request
                action.pairs.groupBy({ File(it.first).parent!! }, { it.second }).forEach { (dir, targets) ->
                    submit(FileOperation.Transfer(TransferRequest(TransferType.MOVE, targets, dir)))
                }
            }
        }
    }

    private suspend fun run(op: FileOperation) {
        val label = when (op) {
            is FileOperation.Transfer -> if (op.request.type == TransferType.COPY) "Copying" else "Moving"
            is FileOperation.Compress -> "Compressing"
            is FileOperation.Extract -> "Extracting"
            is FileOperation.DeletePermanently -> "Deleting"
            is FileOperation.Trash -> "Moving to trash"
            is FileOperation.Restore -> "Restoring"
            is FileOperation.CrossTransfer -> if (op.move) "Moving" else "Copying"
            is FileOperation.Download -> "Downloading"
            is FileOperation.Upload -> "Uploading"
        }
        var running = OperationState.Running(label, null, "", false)
        _state.value = running
        try {
            val finished: OperationState.Finished = when (op) {
                is FileOperation.Transfer -> {
                    val r = engine.execute(op.request, paused,
                        resolver = { c ->
                            val d = CompletableDeferred<ConflictResolution>()
                            pendingConflict = d
                            _state.value = OperationState.AwaitingConflict(c, running)
                            try { d.await() } finally { pendingConflict = null; _state.value = running }
                        },
                        onProgress = { p -> running = running.copy(progress = p.fraction, currentItem = p.currentName, paused = paused.value); _state.value = running })
                    val verb = if (op.request.type == TransferType.COPY) "Copied" else "Moved"
                    val msg = buildString {
                        append("$verb ${r.completed.size} item(s)")
                        if (r.skipped > 0) append(", skipped ${r.skipped}")
                        if (r.failed.isNotEmpty()) append(", ${r.failed.size} failed: ${r.failed.first()}")
                    }
                    done(msg, r.failed.isNotEmpty() && r.completed.isEmpty(),
                        undo = if (op.request.type == TransferType.MOVE && r.completed.isNotEmpty()) UndoAction.MoveBack(r.completed) else null)
                }
                is FileOperation.Compress -> {
                    val total = op.sources.sumOf { s -> File(s).walkTopDown().filter { it.isFile }.sumOf { it.length() } }.coerceAtLeast(1)
                    var written = 0L
                    archive.compress(op.sources, op.destArchive, op.format) { n -> written += n; running = running.copy(progress = written.toFloat() / total, currentItem = File(op.destArchive).name); _state.value = running }
                        .fold({ done("Created ${File(op.destArchive).name}") }, { done("Compress failed: ${it.message}", true) })
                }
                is FileOperation.Extract -> {
                    val total = (File(op.archive).length() * 2).coerceAtLeast(1)   // rough estimate; progress is indicative
                    var written = 0L
                    archive.extract(op.archive, op.destDir, op.entries) { n -> written += n; running = running.copy(progress = (written.toFloat() / total).coerceAtMost(0.99f), currentItem = File(op.archive).name); _state.value = running }
                        .fold({ done("Extracted $it file(s)") }, { done("Extract failed: ${it.message}", true) })
                }
                is FileOperation.DeletePermanently -> storage.deletePermanently(op.paths)
                    .fold({ done("Deleted ${op.paths.size} item(s)") }, { done(it.message ?: "Delete failed", true) })
                is FileOperation.Trash -> trash.moveToTrash(op.paths)
                    .fold({ done("Moved ${it.size} item(s) to trash", undo = UndoAction.RestoreFromTrash(it)) }, { done(it.message ?: "Trash failed", true) })
                is FileOperation.CrossTransfer -> {
                    val destRemote = RemotePaths.parse(op.destDir)
                    val srcRemotes = op.sources.map { RemotePaths.parse(it) }
                    var count = 0; var error: String? = null
                    when {
                        destRemote != null && srcRemotes.all { it == null } -> {          // phone -> server
                            val src = remotes.source(destRemote.first)
                            if (src == null) error = "Server not found" else for (p in op.sources) {
                                val f = File(p)
                                running = running.copy(currentItem = f.name); _state.value = running
                                src.uploadTree(f, destRemote.second) { }.fold({ uploaded ->
                                    count += uploaded
                                    if (op.move && !f.deleteRecursively()) {
                                        error = "Uploaded to the server, but could not remove the local source: ${f.name}"
                                    }
                                }, { error = it.message })
                                if (error != null) break
                            }
                        }
                        destRemote == null && srcRemotes.all { it != null } -> {          // server -> phone
                            val src = srcRemotes.map { it!!.first }.toSet().singleOrNull()?.let { remotes.source(it) }
                            if (src == null) error = "Items must come from a single server" else {
                                val dest = File(op.destDir).also { it.mkdirs() }
                                for (rp in srcRemotes.map { it!!.second }) {
                                    running = running.copy(currentItem = rp.substringAfterLast('/')); _state.value = running
                                    src.downloadTree(rp, dest) { }.fold({ count += it }, { error = it.message })
                                    if (error != null) break
                                    if (op.move) src.delete(listOf(rp)).onFailure { error = "Copied, but could not delete on the server: ${it.message}" }
                                    if (error != null) break
                                }
                            }
                        }
                        destRemote != null && srcRemotes.all { it != null } -> {          // server -> server
                            if (srcRemotes.map { it!!.first }.toSet() != setOf(destRemote.first)) error = "Copying between two different servers isn't supported yet"
                            else {
                                val src = remotes.source(destRemote.first)
                                if (src == null) error = "Server not found" else for (rp in srcRemotes.map { it!!.second }) {
                                    running = running.copy(currentItem = rp.substringAfterLast('/')); _state.value = running
                                    src.transferInto(rp, destRemote.second, op.move).fold({ count++ }, { error = it.message })
                                    if (error != null) break
                                }
                            }
                        }
                        else -> error = "Cannot mix server and phone items in one paste"
                    }
                    val verb = if (op.move) "Moved" else "Copied"
                    if (error == null) done("$verb $count item(s)") else done(if (count > 0) "$verb $count, then: $error" else error!!, count == 0)
                }
                is FileOperation.Download -> {
                    val src = remotes.source(op.accountId)
                    if (src == null) done("Server not found", true) else {
                        val dest = File(op.destDir).also { it.mkdirs() }
                        var count = 0; var error: Throwable? = null
                        for (rp in op.remotePaths) {
                            running = running.copy(currentItem = rp.substringAfterLast('/')); _state.value = running
                            src.downloadTree(rp, dest) { }.fold({ count += it }, { error = it })
                            if (error != null) break
                        }
                        error?.let { done("Download failed: ${it.message}", true) } ?: done("Downloaded $count file(s) to ${dest.name}")
                    }
                }
                is FileOperation.Upload -> {
                    val src = remotes.source(op.accountId)
                    if (src == null) done("Server not found", true) else {
                        val cr = ctx.contentResolver
                        data class Picked(val uri: Uri, val name: String, val size: Long)
                        val picked = op.uris.map { Uri.parse(it) }.map { u ->
                            var name = "upload"; var size = -1L
                            cr.query(u, null, null, null, null)?.use { c ->
                                if (c.moveToFirst()) {
                                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                                }
                            }
                            Picked(u, name, size)
                        }
                        val total = picked.sumOf { it.size.coerceAtLeast(0) }.coerceAtLeast(1)
                        var sent = 0L; var ok = 0; var error: String? = null
                        for (f in picked) {
                            running = running.copy(currentItem = f.name); _state.value = running
                            val input = cr.openInputStream(f.uri)
                            if (input == null) { error = "Cannot read ${f.name}"; continue }
                            input.use {
                                src.upload(op.remoteDir, f.name, it, f.size) { n -> sent += n; running = running.copy(progress = (sent.toFloat() / total).coerceAtMost(1f)); _state.value = running }
                                    .fold({ ok++ }, { e -> error = e.message })
                            }
                        }
                        done(if (error == null) "Uploaded $ok file(s)" else "Uploaded $ok, failed: $error", ok == 0 && error != null)
                    }
                }
                is FileOperation.Restore -> trash.restore(op.entries)
                    .fold({ done("Restored ${op.entries.size} item(s)") }, { done(it.message ?: "Restore failed", true) })
            }
            _state.value = finished
        } catch (e: CancellationException) {
            _state.value = done("Cancelled", false)
            throw e
        } catch (e: Exception) {
            _state.value = done(e.message ?: "Operation failed", true)
        }
    }

    private fun done(msg: String, error: Boolean = false, undo: UndoAction? = null) = OperationState.Finished(++finishedId, msg, error, undo)
}
