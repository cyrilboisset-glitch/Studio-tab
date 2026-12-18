package com.studiotab.app.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.app.PendingIntent
import com.studiotab.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val build: Int) : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val fraction: Float) : UpdateState
    data object Installing : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Mise à jour de l'appli depuis la dernière version publiée sur GitHub (onglet Releases).
 * Le réseau n'est utilisé QUE quand l'utilisateur appuie sur le bouton : une requête vers l'API GitHub
 * (numéro de la dernière version), puis, s'il confirme, le téléchargement de l'APK. Aucune donnée n'est envoyée.
 */
class Updater(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    private val dir get() = File(context.cacheDir, "update")

    /** Après une mise à jour réussie, l'APK téléchargé ne sert plus : on libère ses ~185 Mo. */
    fun purge() {
        dir.deleteRecursively()
    }

    fun check() {
        if (job?.isActive == true) return
        _state.value = UpdateState.Checking
        job = scope.launch {
            _state.value = try {
                val json = httpGet("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/tags/${BuildConfig.UPDATE_TAG}")
                val info = UpdateParser.parse(json) ?: error("réponse de GitHub illisible")
                if (info.build > BuildConfig.VERSION_CODE) UpdateState.Available(info) else UpdateState.UpToDate(BuildConfig.VERSION_CODE)
            } catch (e: Exception) {
                UpdateState.Failed(explain(e))
            }
        }
    }

    fun downloadAndInstall(info: UpdateInfo) {
        if (job?.isActive == true) return
        _state.value = UpdateState.Downloading(info, 0f)
        job = scope.launch {
            try {
                dir.mkdirs()
                if (dir.usableSpace < info.sizeBytes + 50_000_000L) error("pas assez de place libre sur le téléphone")
                val part = File(dir, "StudioTab.apk.part")
                val apk = File(dir, "StudioTab.apk")
                part.delete()
                apk.delete()
                download(info, part)
                if (!part.renameTo(apk)) error("impossible d'enregistrer le fichier")
                _state.value = UpdateState.Installing
                install(apk)
            } catch (e: kotlinx.coroutines.CancellationException) {
                File(dir, "StudioTab.apk.part").delete()
                _state.value = UpdateState.Idle
                throw e
            } catch (e: Exception) {
                File(dir, "StudioTab.apk.part").delete()
                _state.value = UpdateState.Failed(explain(e))
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun dismiss() {
        if (job?.isActive != true) _state.value = UpdateState.Idle
    }

    /** Appelé par le récepteur quand Android refuse ou annule l'installation. */
    fun installFailed(message: String) {
        _state.value = UpdateState.Failed(message)
    }

    private fun httpGet(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode != 200) error("GitHub répond ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "StudioTab-updater")
        c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
        return c
    }

    private suspend fun download(info: UpdateInfo, out: File) {
        val c = open(info.url)
        try {
            if (c.responseCode != 200) error("téléchargement refusé (${c.responseCode})")
            var done = 0L
            var lastReport = 0L
            c.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (done - lastReport > 512 * 1024) {
                            lastReport = done
                            _state.value = UpdateState.Downloading(info, (done.toFloat() / info.sizeBytes).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            if (done != info.sizeBytes) error("téléchargement incomplet ($done sur ${info.sizeBytes} octets)")
        } finally {
            c.disconnect()
        }
    }

    private fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("StudioTab.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val callback = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, UpdateInstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(callback.intentSender)
        }
    }

    private fun explain(e: Exception): String = when (e) {
        is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException ->
            "pas de connexion Internet"
        else -> e.message ?: e.javaClass.simpleName
    }
}
