package com.example.filexplorer.util

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.ln
import kotlin.math.pow

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val unit = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceAtMost(4)
    return "%.1f %s".format(bytes / 1024.0.pow(unit), listOf("B", "KB", "MB", "GB", "TB")[unit])
}

fun formatDate(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

fun mimeOf(path: String): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(path.substringAfterLast('.', "").lowercase()) ?: "*/*"

fun uriFor(ctx: Context, path: String) = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(path))

fun share(ctx: Context, paths: List<String>) {
    val files = paths.map(::File).filter { it.isFile }
    val uris = ArrayList(files.map { uriFor(ctx, it.absolutePath) })
    if (uris.isEmpty()) return
    val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = if (files.size == 1) mimeOf(files.first().name) else "*/*"
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun openExternally(ctx: Context, path: String) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(ctx, path), mimeOf(path))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(intent) }
}
