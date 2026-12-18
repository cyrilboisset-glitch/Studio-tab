package com.studiotab.app.work

import android.content.Context
import android.provider.MediaStore
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.studiotab.app.StudioTabApp
import java.util.concurrent.TimeUnit

/**
 * Surveillance en arrière-plan : cherche les nouveaux morceaux dans « 1 Sources » et les nouveaux
 * fichiers audio du dossier de récupération, puis notifie.
 *
 * Déclenchement : (1) dès qu'Android signale un changement dans la médiathèque audio,
 * (2) toutes les ~15 min en filet de sécurité (minimum imposé par Android).
 */
class WatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as StudioTabApp).container
        try {
            if (container.settings.current().rootTree != null) {
                val newSongs = container.library.scan()
                val newInbox = container.inbox.pending().filter { !it.notified }
                if (!container.appVisible) {
                    container.notifier.newSources(newSongs)
                    if (newInbox.isNotEmpty()) {
                        container.notifier.inbox(newInbox)
                        container.inbox.markNotified(newInbox.map { it.mediaId })
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Surveillance en échec", e)
        }
        // Un déclenchement par changement de contenu ne tire qu'une fois : on le replanifie.
        if (inputData.getBoolean(KEY_CONTENT_TRIGGER, false)) {
            Watchers.enqueueContentTrigger(applicationContext, append = true)
        }
        return Result.success()
    }

    companion object {
        const val KEY_CONTENT_TRIGGER = "content_trigger"
        private const val TAG = "WatchWorker"
    }
}

object Watchers {
    private const val PERIODIC = "watch-periodic"
    private const val CONTENT = "watch-content"

    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WatchWorker>(15, TimeUnit.MINUTES).build(),
        )
        enqueueContentTrigger(context, append = false)
    }

    fun enqueueContentTrigger(context: Context, append: Boolean) {
        val constraints = Constraints.Builder()
            .addContentUriTrigger(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true)
            .setTriggerContentUpdateDelay(15, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(2, TimeUnit.MINUTES)
            .build()
        val request = OneTimeWorkRequestBuilder<WatchWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(WatchWorker.KEY_CONTENT_TRIGGER to true))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            CONTENT,
            if (append) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }
}
