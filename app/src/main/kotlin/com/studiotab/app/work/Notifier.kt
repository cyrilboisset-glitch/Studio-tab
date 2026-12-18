package com.studiotab.app.work

import android.app.NotificationChannel
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.studiotab.app.MainActivity
import com.studiotab.app.R
import com.studiotab.app.data.Permissions
import com.studiotab.app.data.inbox.InboxItem
import com.studiotab.app.separation.SeparationCancelReceiver
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.domain.Naming

class Notifier(
    private val context: Context,
    private val settings: SettingsRepository,
) {
    fun createChannels() {
        val channel = NotificationChannel(
            CHANNEL, context.getString(R.string.channel_detection), NotificationManager.IMPORTANCE_DEFAULT,
        )
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_SEPARATION, "Séparation des pistes", NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULT, "Séparation terminée", NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.createNotificationChannel(
            NotificationChannel(com.studiotab.app.player.PlayerService.CHANNEL, "Lecteur", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun openApp(requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_LIBRARY)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Notification permanente du service de séparation, avec barre de progression et bouton Annuler. */
    fun separationProgress(title: String, text: String, percent: Int, indeterminate: Boolean): Notification {
        val cancel = PendingIntent.getBroadcast(
            context, 3,
            Intent(context, SeparationCancelReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL_SEPARATION)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(4))
            .addAction(0, "Annuler", cancel)
            .build()
    }

    /** Notification permanente du service de transcription (sans bouton : le calcul dure quelques dizaines de secondes). */
    fun tabProgress(title: String, text: String, percent: Int, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(context, CHANNEL_SEPARATION)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(4))
            .build()

    fun tabsDone(base: String, instrument: String, processingMs: Long) {
        if (!Permissions.hasNotifications(context)) return
        post2(resultId(base) + 1, "Tablature prête : $instrument", "$base — traité en ${formatDuration(processingMs)}")
    }

    fun tabsFailed(base: String, message: String) {
        if (!Permissions.hasNotifications(context)) return
        post2(resultId(base) + 1, "Transcription impossible : $base", message)
    }

    fun separationDone(base: String, processingMs: Long) {
        if (!Permissions.hasNotifications(context)) return
        post2(resultId(base), "Pistes prêtes", "$base — traité en ${formatDuration(processingMs)}")
    }

    fun separationFailed(base: String, message: String) {
        if (!Permissions.hasNotifications(context)) return
        post2(resultId(base), "Séparation impossible : $base", message)
    }

    private fun resultId(base: String) = 3000 + (base.hashCode() and 0xFFF)

    private fun post2(id: Int, title: String, text: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(5))
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
        }
    }

    private suspend fun allowed(): Boolean =
        settings.current().notifications && Permissions.hasNotifications(context)

    suspend fun newSources(bases: List<String>) {
        if (bases.isEmpty() || !allowed()) return
        val title = if (bases.size == 1) "Nouveau morceau détecté" else "${bases.size} nouveaux morceaux détectés"
        post(ID_SOURCES, title, summarize(bases) + " — touchez pour ouvrir la bibliothèque.", MainActivity.OPEN_LIBRARY)
    }

    suspend fun inbox(items: List<InboxItem>) {
        if (items.isEmpty() || !allowed()) return
        val title = if (items.size == 1) "Nouveau fichier audio à importer" else "${items.size} nouveaux fichiers audio à importer"
        post(ID_INBOX, title, summarize(items.map { Naming.stem(it.displayName) }), MainActivity.OPEN_INBOX)
    }

    private fun summarize(names: List<String>): String =
        names.take(3).joinToString(", ") + if (names.size > 3) "…" else ""

    private fun post(id: Int, title: String, text: String, destination: String) {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, destination)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            // Permission retirée entre-temps : on ignore.
        }
    }

    private companion object {
        const val CHANNEL = "detection"
        const val CHANNEL_SEPARATION = "separation"
        const val CHANNEL_RESULT = "separation_result"
        const val ID_SOURCES = 1001
        const val ID_INBOX = 1002
    }
}

/** « 7 min 41 s », « 52 s », « 1 h 03 min ». */
fun formatDuration(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return when {
        h > 0 -> "%d h %02d min".format(h, m)
        m > 0 -> "%d min %02d s".format(m, s)
        else -> "$s s"
    }
}
