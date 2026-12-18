package com.studiotab.app.work

import android.app.NotificationChannel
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
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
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
        const val ID_SOURCES = 1001
        const val ID_INBOX = 1002
    }
}
