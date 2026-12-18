package com.studiotab.app.separation

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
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

/**
 * Service de premier plan : garde le calcul en vie quand on quitte l'appli ou que l'écran s'éteint,
 * et affiche la progression dans une notification.
 */
class SeparationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null

    private val container get() = (application as StudioTabApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Doit être appelé tout de suite après startForegroundService().
        startForeground(
            NOTIFICATION_ID,
            container.notifier.separationProgress("Séparation des pistes", "Préparation…", 0, indeterminate = true),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
        )
        if (loop?.isActive != true) {
            loop = scope.launch {
                val manager = container.separation
                val notifications = getSystemService(NotificationManager::class.java)
                val updater = launch {
                    var last = ""
                    combine(manager.status, manager.queued) { s, q -> s to q }.collect { (status, queued) ->
                        if (status is SeparationManager.Status.Running) {
                            val percent = (status.fraction * 100).toInt()
                            val eta = status.etaMs?.let { " · reste ~" + formatEta(it) } ?: ""
                            val waiting = if (queued.isNotEmpty()) " · ${queued.size} en attente" else ""
                            val text = "${status.stage.label} — $percent %$eta$waiting"
                            if (text != last) {
                                last = text
                                notifications.notify(
                                    NOTIFICATION_ID,
                                    container.notifier.separationProgress(status.base, text, percent, indeterminate = false),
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

    /** Android coupe les services « traitement média » après plusieurs heures d'affilée. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        container.separation.cancelAll()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun formatEta(ms: Long): String {
        val s = ms / 1000
        return if (s >= 60) "${s / 60} min" else "$s s"
    }

    companion object {
        const val NOTIFICATION_ID = 2001
    }
}

/** Bouton « Annuler » de la notification. */
class SeparationCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as StudioTabApp).container.separation.cancelAll()
    }
}
