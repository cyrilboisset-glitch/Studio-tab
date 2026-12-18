package com.studiotab.app.player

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

/** Service de premier plan de la préparation des pistes : la file continue même si on quitte l'appli. */
class PreparationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private val container get() = (application as StudioTabApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            container.notifier.preparationProgress("Préparation des pistes", "Démarrage…", 0, indeterminate = true),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
        )
        if (loop?.isActive != true) {
            loop = scope.launch {
                val manager = container.preparation
                val notifications = getSystemService(NotificationManager::class.java)
                val updater = launch {
                    var last = ""
                    combine(manager.status, manager.queued) { s, q -> s to q }.collect { (status, queued) ->
                        if (status is PreparationManager.Status.Running) {
                            val percent = (status.fraction * 100).toInt()
                            val waiting = if (queued.isNotEmpty()) " · ${queued.size} en attente" else ""
                            val text = "$percent %$waiting"
                            if (text != last) {
                                last = text
                                notifications.notify(
                                    NOTIFICATION_ID,
                                    container.notifier.preparationProgress(status.base, text, percent, indeterminate = false),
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
        container.preparation.cancelAll()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object { const val NOTIFICATION_ID = 2002 }
}

/** Bouton « Annuler » de la notification de préparation. */
class PreparationCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as StudioTabApp).container.preparation.cancelAll()
    }
}
