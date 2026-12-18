package com.example.filexplorer.data.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.fileexplorer_core.CancelToken
import uniffi.fileexplorer_core.CoreException
import uniffi.fileexplorer_core.DuplicateGroup
import uniffi.fileexplorer_core.ScanTotals
import uniffi.fileexplorer_core.engineVersion
import uniffi.fileexplorer_core.findDuplicates
import uniffi.fileexplorer_core.scanTotals

/**
 * Thin, coroutine-friendly wrapper around the Rust core (UniFFI + JNA).
 * If the native library is missing or does not match, [available] is false and callers use the Kotlin implementation.
 */
object RustEngine {
    val version: String? by lazy { runCatching { engineVersion() }.getOrNull() }
    val available: Boolean get() = version != null

    /** Runs [block] on the IO dispatcher and trips the Rust CancelToken as soon as the calling coroutine is cancelled. */
    private suspend fun <T> cancellable(block: (CancelToken) -> T): T = coroutineScope {
        val token = CancelToken()
        val watcher = launch { try { awaitCancellation() } finally { token.cancel() } }
        try {
            withContext(Dispatchers.IO) { block(token) }
        } catch (e: CoreException.Cancelled) {
            throw CancellationException("Scan cancelled")
        } finally {
            watcher.cancel()
            token.close()
        }
    }

    suspend fun totals(root: String, largeThreshold: Long, trackPrefix: String): ScanTotals =
        cancellable { scanTotals(root, largeThreshold.toULong(), trackPrefix, it) }

    suspend fun duplicates(root: String): List<DuplicateGroup> =
        cancellable { findDuplicates(root, it) }
}
