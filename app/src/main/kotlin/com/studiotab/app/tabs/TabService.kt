package com.studiotab.app.tabs

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.studiotab.app.StudioTabApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Service de premier plan : garde la transcription en vie quand on quitte l'appli, avec une notification de progression. */
class TabService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null

    private val container get() = (application as StudioTabApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            container.notifier.tabProgress("Tablatures", "Préparation…", 0, indeterminate = true),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
        )
        if (loop?.isActive != true) {
            loop = scope.launch {
                val manager = container.tabs
                val notifications = getSystemService(NotificationManager::class.java)
                val updater = launch {
                    var last = ""
                    combine(manager.status, manager.queued) { s, q -> s to q }.collect { (status, queued) ->
                        if (status is TabManager.Status.Running) {
                            val percent = (status.fraction * 100).toInt()
                            val waiting = if (queued.isNotEmpty()) " · ${queued.size} en attente" else ""
                            val text = "${status.instrument.label} — ${status.stage.label} — $percent %$waiting"
                            if (text != last) {
                                last = text
                                notifications.notify(
                                    NOTIFICATION_ID,
                                    container.notifier.tabProgress(status.base, text, percent, indeterminate = false),
                                )
                            }
                        }
                    }
                }
                try {
                    while (manager.hasWork()) manager.runQueue()
                } finally {
                    updater.cancel()
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        container.tabs.cancelAll()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 2002
    }
}
