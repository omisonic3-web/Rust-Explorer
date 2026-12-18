package com.example.filexplorer

import android.app.Application
import com.example.filexplorer.domain.repository.TrashRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class FileExplorerApp : Application() {
    @Inject lateinit var trash: TrashRepository

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { trash.purgeExpired(30) }   // auto-purge after 30 days
            runCatching {   // downloaded-for-viewing WebDAV files live in cache for at most a day
                val cutoff = System.currentTimeMillis() - 86_400_000L
                java.io.File(cacheDir, "remote").walkBottomUp().filter { it.isFile && it.lastModified() < cutoff }.forEach { it.delete() }
            }
        }
    }
}
