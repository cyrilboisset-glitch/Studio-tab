package com.studiotab.app.player

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import com.studiotab.app.MainActivity
import com.studiotab.app.R
import com.studiotab.app.StudioTabApp
import com.studiotab.engine.practice.PedalMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Service de premier plan du lecteur : garde la lecture en vie quand on quitte l'appli, et affiche la notification
 * avec ses commandes (lecture/pause, arrêt) ainsi que la session média (écran verrouillé, casque Bluetooth).
 */
class PlayerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var session: MediaSession
    private var watcher: Job? = null
    private var idleStop: Job? = null

    private val player get() = (application as StudioTabApp).container.player
    private val pedal get() = (application as StudioTabApp).container.pedal

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Casque débranché : on coupe le son plutôt que de le jouer sur le haut-parleur.
            player.pause()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "StudioTab").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = player.play()
                override fun onPause() = player.pause()
                override fun onStop() = player.unload()
                override fun onSeekTo(pos: Long) = player.seekToMs(pos)
                // Boutons « suivant » et « précédent » (casque, pédale) quand l'appli n'est pas à l'écran.
                override fun onSkipToNext() = pedal.press(PedalMap.KEY_MEDIA_NEXT)
                override fun onSkipToPrevious() = pedal.press(PedalMap.KEY_MEDIA_PREVIOUS)
            })
            isActive = true
        }
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // À appeler tout de suite après startForegroundService().
        startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        when (intent?.action) {
            ACTION_TOGGLE -> player.togglePlay()
            ACTION_STOP -> player.unload()
        }
        if (watcher?.isActive != true) {
            watcher = scope.launch {
                player.state.collect { s ->
                    if (s.base == null) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@collect
                    }
                    updateSession()
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
                }
            }
            // En pause depuis plus de 15 minutes : on libère tout (mémoire, notification).
            scope.launch {
                player.state.map { it.playing }.distinctUntilChanged().collect { playing ->
                    idleStop?.cancel()
                    if (!playing) idleStop = launch {
                        delay(15 * 60_000L)
                        player.unload()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun updateSession() {
        val s = player.state.value
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, s.durationMs)
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(
                    if (s.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    s.positionMs, if (s.playing) s.speed else 0f,
                )
                .build(),
        )
    }

    private fun buildNotification(): Notification {
        val s = player.state.value
        val open = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(code: Int, name: String): PendingIntent = PendingIntent.getService(
            this, code, Intent(this, PlayerService::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggle = Notification.Action.Builder(
            Icon.createWithResource(this, if (s.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play),
            if (s.playing) "Pause" else "Lecture",
            action(11, ACTION_TOGGLE),
        ).build()
        val stop = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Arrêter", action(12, ACTION_STOP),
        ).build()
        val status = when (s.phase) {
            PlayerPhase.PREPARING -> "Préparation des pistes… ${(s.progress * 100).toInt()} %"
            PlayerPhase.ERROR -> "Lecture impossible"
            else -> s.artist.ifBlank { "Studio Tab" }
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(s.title.ifBlank { "Studio Tab" })
            .setContentText(status)
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(toggle)
            .addAction(stop)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { unregisterReceiver(noisy) }
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "player"
        const val NOTIFICATION_ID = 2002
        const val ACTION_TOGGLE = "com.studiotab.app.player.TOGGLE"
        const val ACTION_STOP = "com.studiotab.app.player.STOP"
    }
}
