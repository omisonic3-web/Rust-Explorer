package com.example.filexplorer.data.local

import com.example.filexplorer.domain.model.ConnectionState
import com.example.filexplorer.domain.model.FileItem
import com.example.filexplorer.domain.repository.StorageSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

fun File.toFileItem(): FileItem = FileItem(
    path = absolutePath,
    name = name,
    isDirectory = isDirectory,
    sizeBytes = if (isFile) length() else 0L,
    modifiedMs = lastModified(),
    isHidden = isHidden || name.startsWith("."),
    childCount = if (isDirectory) list()?.size else null,
)

/** Direct java.io access; requires MANAGE_EXTERNAL_STORAGE (or legacy storage permission) to be useful. */
@Singleton
class LocalStorageSource @Inject constructor() : StorageSource {
    override val id = "local"
    override val displayName = "This device"
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Connected)
    override val connection: StateFlow<ConnectionState> = _state.asStateFlow()

    override suspend fun connect() = Result.success(Unit)
    override suspend fun disconnect() = Unit

    override suspend fun list(path: String): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(path)
            if (!dir.exists()) throw FileNotFoundException("$path does not exist")
            if (!dir.isDirectory) throw IOException("$path is not a folder")
            val children = dir.listFiles() ?: throw SecurityException("No read access to $path")
            children.map { it.toFileItem() }
        }
    }

    override suspend fun stat(path: String) = withContext(Dispatchers.IO) {
        runCatching { File(path).also { if (!it.exists()) throw FileNotFoundException(path) }.toFileItem() }
    }
}
