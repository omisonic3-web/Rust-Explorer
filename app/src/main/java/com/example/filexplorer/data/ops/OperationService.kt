package com.example.filexplorer.data.ops

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import javax.inject.Inject

/** Keeps the process alive and mirrors [OperationManager] state into a progress notification. */
@AndroidEntryPoint
class OperationService : Service() {
    @Inject lateinit var manager: OperationManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val channelId = "file_ops"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channelId, "File operations", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, build("Working…", null), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        scope.coroutineContext.cancelChildren()
        scope.launch {
            manager.state.collectLatest { s ->
                val nm = getSystemService(NotificationManager::class.java)
                when (s) {
                    is OperationState.Running -> nm.notify(1, build("${s.label} ${s.currentItem}".trim(), s.progress, s.paused))
                    is OperationState.AwaitingConflict -> nm.notify(1, build("Waiting for your decision…", s.running.progress))
                    is OperationState.Finished, OperationState.Idle -> {
                        // small grace period so a queued operation can start without tearing the service down
                        delay(1_000)
                        if (manager.state.value !is OperationState.Running) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun build(text: String, progress: Float?, paused: Boolean = false): Notification =
        NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (paused) "Paused" else "File operation")
            .setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true)
            .apply { if (progress != null) setProgress(100, (progress * 100).toInt(), false) else setProgress(0, 0, true) }
            .build()

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
