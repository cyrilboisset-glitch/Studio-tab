package com.studiotab.app

import android.app.Application
import android.content.Context
import com.studiotab.app.analysis.AnalysisController
import com.studiotab.app.correction.CorrectionController
import com.studiotab.app.sim.LiveRig
import com.studiotab.app.sim.SimController
import com.studiotab.app.data.importing.Importer
import com.studiotab.app.data.inbox.InboxRepository
import com.studiotab.app.data.library.AppDatabase
import com.studiotab.app.data.library.LibraryRepository
import com.studiotab.app.data.metadata.CoverStore
import com.studiotab.app.data.metadata.MetadataReader
import com.studiotab.app.data.settings.SettingsRepository
import com.studiotab.app.data.storage.Saf
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.player.PlayerController
import com.studiotab.app.plugpro.PlugProController
import com.studiotab.app.plugpro.PlugProLink
import com.studiotab.app.separation.SeparationManager
import com.studiotab.app.update.Updater
import com.studiotab.app.work.Notifier
import com.studiotab.app.work.Watchers

/** Injection de dépendances « à la main » : un seul objet, créé au démarrage du processus. */
class AppContainer(context: Context) {
    val settings = SettingsRepository(context)
    val saf = Saf(context.contentResolver)
    private val db = AppDatabase.build(context)
    private val songDao = db.songDao()
    val storage = StorageRepository(context, settings, saf)
    private val metadata = MetadataReader(context)
    private val covers = CoverStore(context)
    val library = LibraryRepository(context, storage, saf, songDao, metadata, covers, settings)
    val inbox = InboxRepository(context, settings, db.inboxDao())
    val importer = Importer(context, metadata)
    val notifier = Notifier(context, settings)
    val separation = SeparationManager(context, settings, storage, saf, library, songDao, notifier)
    val updater = Updater(context)
    val player = PlayerController(context, settings, storage, saf, songDao)
    val plugPro = PlugProController(PlugProLink(context), settings)
    val analysis = AnalysisController(context, storage, saf)
    val liveRig = LiveRig(context)
    val sim = SimController(context, settings, liveRig)
    val correction = CorrectionController(context, analysis, liveRig, sim, plugPro)

    /** Vrai quand l'appli est à l'écran : on n'envoie alors pas de notification. */
    @Volatile
    var appVisible = false
}

class StudioTabApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.createChannels()
        container.importer.purgeStaging()
        container.updater.purge()
        removeTabsLeftovers()
        Watchers.schedule(this)
    }
}

/** La fonction « tablatures » a été retirée : on libère ce qu'elle avait gardé dans le stockage privé de l'appli. */
private fun StudioTabApp.removeTabsLeftovers() {
    java.io.File(filesDir, "tabs").deleteRecursively()
    java.io.File(filesDir, "models/nmp.onnx").delete()
}
