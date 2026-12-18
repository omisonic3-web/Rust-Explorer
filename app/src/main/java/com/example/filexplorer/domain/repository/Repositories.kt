package com.example.filexplorer.domain.repository

import com.example.filexplorer.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Low-level provider contract. Local storage, SMB, FTP, WebDAV or cloud providers implement this. */
interface StorageSource {
    val id: String
    val displayName: String
    val connection: StateFlow<ConnectionState>
    suspend fun connect(): Result<Unit>
    suspend fun disconnect()
    suspend fun list(path: String): Result<List<FileItem>>
    suspend fun stat(path: String): Result<FileItem>
}

interface StorageRepository {
    fun volumes(): List<StorageVolumeInfo>
    suspend fun list(path: String, sort: SortOption, showHidden: Boolean): Result<List<FileItem>>
    suspend fun breakdown(volume: StorageVolumeInfo): StorageBreakdown
    fun search(query: SearchQuery): Flow<FileItem>
    suspend fun createFolder(parent: String, name: String): Result<String>
    suspend fun rename(path: String, newName: String): Result<String>
    suspend fun deletePermanently(paths: List<String>): Result<Unit>
    suspend fun details(path: String, withChecksums: Boolean): Result<FileDetails>
}

interface TrashRepository {
    fun observe(): Flow<List<TrashEntry>>
    suspend fun moveToTrash(paths: List<String>): Result<List<TrashEntry>>
    suspend fun restore(entries: List<TrashEntry>): Result<Unit>
    suspend fun deleteForever(entries: List<TrashEntry>): Result<Unit>
    suspend fun purgeExpired(olderThanDays: Int = 30)
}

interface LibraryRepository {
    fun starred(): Flow<Set<String>>
    fun pinned(): Flow<List<String>>
    suspend fun setStarred(paths: Collection<String>, starred: Boolean)
    suspend fun setPinned(paths: Collection<String>, pinned: Boolean)
    fun recents(limit: Int = 50): Flow<List<String>>
    suspend fun markOpened(path: String)
    fun folderPrefs(path: String): Flow<FolderPrefs?>
    suspend fun saveFolderPrefs(path: String, prefs: FolderPrefs)
}

interface ArchiveRepository {
    suspend fun listEntries(archivePath: String): Result<List<ArchiveEntry>>
    /** [entries] == null extracts everything. Returns number of files written. */
    suspend fun extract(archivePath: String, destDir: String, entries: Set<String>?, onBytes: (Long) -> Unit = {}): Result<Int>
    suspend fun compress(sources: List<String>, destArchive: String, format: ArchiveFormat, onBytes: (Long) -> Unit = {}): Result<Unit>
}

interface InsightsRepository {
    suspend fun largest(root: String, limit: Int = 50): List<FileItem>
    suspend fun duplicates(root: String, onProgress: (String) -> Unit = {}): List<List<FileItem>>
    suspend fun emptyFolders(root: String): List<FileItem>
    suspend fun oldDownloads(downloadsDir: String, olderThanDays: Int = 90): List<FileItem>
}

/** Everything the UI and the operation manager need from a server, whatever the protocol. Paths are remote paths like "/Docs/a.txt". */
interface RemoteSource : StorageSource {
    val account: RemoteAccount
    suspend fun download(remotePath: String, dest: java.io.File, onBytes: (Int) -> Unit): Result<Unit>
    suspend fun downloadTree(remotePath: String, destDir: java.io.File, onBytes: (Int) -> Unit): Result<Int>
    suspend fun upload(remoteDir: String, name: String, input: java.io.InputStream, length: Long, onBytes: (Int) -> Unit): Result<String>
    suspend fun uploadTree(local: java.io.File, remoteDir: String, onBytes: (Int) -> Unit): Result<Int>
    suspend fun mkdir(parent: String, name: String): Result<Unit>
    suspend fun delete(paths: List<String>): Result<Unit>
    suspend fun rename(path: String, newName: String): Result<Unit>
    suspend fun transferInto(from: String, destDir: String, move: Boolean): Result<String>
}

interface RemoteAccountRepository {
    fun observe(): Flow<List<RemoteAccount>>
    /** Verifies the connection first; nothing is saved when it fails. */
    suspend fun add(server: NewRemoteServer): Result<RemoteAccount>
    suspend fun remove(id: String)
    suspend fun source(id: String): RemoteSource?
}
