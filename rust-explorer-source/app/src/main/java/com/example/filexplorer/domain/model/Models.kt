package com.example.filexplorer.domain.model

enum class FileCategory {
    IMAGES, VIDEOS, AUDIO, DOCUMENTS, APKS, ARCHIVES, OTHER;

    companion object {
        private val images = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg")
        private val videos = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
        private val audio = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus")
        private val docs = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "rtf", "odt", "csv", "json", "xml", "log")
        private val apks = setOf("apk", "apks", "xapk")
        private val archives = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")

        fun fromExtension(ext: String): FileCategory {
            val e = ext.lowercase()
            return when {
                e in images -> IMAGES
                e in videos -> VIDEOS
                e in audio -> AUDIO
                e in docs -> DOCUMENTS
                e in apks -> APKS
                e in archives -> ARCHIVES
                else -> OTHER
            }
        }
    }
}

data class FileItem(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val isHidden: Boolean = false,
    val childCount: Int? = null,
) {
    val extension: String get() = if (isDirectory) "" else name.substringAfterLast('.', "").lowercase()
    val category: FileCategory get() = if (isDirectory) FileCategory.OTHER else FileCategory.fromExtension(extension)
    val parent: String get() = path.substringBeforeLast('/', "")
}

enum class SortField { NAME, SIZE, DATE, TYPE }
enum class ViewMode { LIST, GRID }
data class SortOption(val field: SortField = SortField.NAME, val ascending: Boolean = true, val foldersFirst: Boolean = true)
data class FolderPrefs(val sort: SortOption = SortOption(), val viewMode: ViewMode = ViewMode.LIST)

data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val rootPath: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val isRemovable: Boolean,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0)
}

data class StorageBreakdown(
    val volume: StorageVolumeInfo,
    val bytesByCategory: Map<FileCategory, Long>,
    val downloadsBytes: Long,
    val largeFilesBytes: Long,        // files >= LARGE_FILE_THRESHOLD (overlaps categories)
    val appsAndSystemBytes: Long,     // used space we could not attribute to readable files
) {
    companion object { const val LARGE_FILE_THRESHOLD = 100L * 1024 * 1024 }
}

data class SearchQuery(
    val text: String = "",
    val rootPath: String,
    val categories: Set<FileCategory> = emptySet(),
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    val modifiedAfterMs: Long? = null,
    val includeHidden: Boolean = false,
    val limit: Int = 500,
)

data class FileDetails(
    val item: FileItem,
    val mimeType: String?,
    val permissions: String,       // e.g. "r-w-x"
    val totalSizeBytes: Long,      // recursive for directories
    val itemCount: Int?,           // recursive file count for directories
    val sha256: String? = null,
    val md5: String? = null,
)

data class TrashEntry(
    val id: String,
    val name: String,
    val originalPath: String,
    val trashPath: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val deletedAtMs: Long,
)

enum class TransferType { COPY, MOVE }
data class TransferRequest(val type: TransferType, val sources: List<String>, val destDir: String)
data class TransferResult(val completed: List<Pair<String, String>>, val skipped: Int, val failed: List<String>)
data class TransferProgress(val doneBytes: Long, val totalBytes: Long, val currentName: String) {
    val fraction: Float get() = if (totalBytes <= 0) 0f else (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

data class Conflict(val sourcePath: String, val targetPath: String, val isDirectory: Boolean)
enum class ConflictDecision { SKIP, REPLACE, KEEP_BOTH }
data class ConflictResolution(val decision: ConflictDecision, val applyToAll: Boolean = false)

enum class ArchiveFormat { ZIP, SEVEN_Z }
data class ArchiveEntry(val name: String, val isDirectory: Boolean, val sizeBytes: Long)

/** A (possibly remote) volume the browser can attach to. */
sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data object Connected : ConnectionState
    data class Error(val message: String) : ConnectionState
}

sealed interface BrowseTarget {
    data class Folder(val path: String) : BrowseTarget
    data class Category(val category: FileCategory, val rootPath: String) : BrowseTarget
    data class LargeFiles(val rootPath: String) : BrowseTarget
    data class Remote(val accountId: String, val path: String) : BrowseTarget
    data object Recents : BrowseTarget
    data object Favorites : BrowseTarget
    data object Trash : BrowseTarget
}

enum class RemoteProtocol { WEBDAV, SMB }

/** [url] is the WebDAV base URL, or "host[:port]" for SMB. */
data class RemoteAccount(
    val id: String, val name: String, val url: String, val username: String, val allowInsecure: Boolean,
    val protocol: RemoteProtocol = RemoteProtocol.WEBDAV, val share: String = "", val domain: String = "",
)

data class NewRemoteServer(
    val protocol: RemoteProtocol, val name: String, val address: String, val username: String, val password: String,
    val allowInsecure: Boolean = false, val share: String = "", val domain: String = "",
)
