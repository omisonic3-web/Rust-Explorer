package com.example.filexplorer.domain.model

fun SortOption.comparator(): Comparator<FileItem> {
    val key: Comparator<FileItem> = when (field) {
        SortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        SortField.SIZE -> compareBy { it.sizeBytes }
        SortField.DATE -> compareBy { it.modifiedMs }
        SortField.TYPE -> compareBy<FileItem> { it.extension }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
    val directed = if (ascending) key else key.reversed()
    return if (foldersFirst) compareByDescending<FileItem> { it.isDirectory }.then(directed) else directed
}
