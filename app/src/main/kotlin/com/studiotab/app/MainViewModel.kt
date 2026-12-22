package com.studiotab.app

import android.app.Application
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.studiotab.app.data.importing.ImportCandidate
import com.studiotab.app.data.inbox.FolderChoice
import com.studiotab.app.data.inbox.InboxItem
import com.studiotab.app.data.settings.AppSettings
import com.studiotab.app.data.settings.SeparationRun
import com.studiotab.app.separation.SeparationManager
import com.studiotab.app.separation.SeparationService
import com.studiotab.app.update.UpdateInfo
import com.studiotab.app.update.UpdateState
import com.studiotab.app.data.storage.SafFolder
import com.studiotab.app.domain.AlreadyExistsException
import com.studiotab.app.domain.ConflictMode
import com.studiotab.app.domain.FolderKind
import com.studiotab.app.domain.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Événements ponctuels vers l'interface. */
sealed interface UiEvent {
    data class Message(val text: String) : UiEvent

    /** Ouvrir un dossier dans le gestionnaire de fichiers ; [names] sert de secours (affichage dans l'appli). */
    data class OpenFolder(
        val label: String,
        val documentUri: Uri,
        val treeDocumentUri: Uri,
        val names: List<String>,
    ) : UiEvent
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StudioTabApp).container
    private val resolver = application.contentResolver

    val settings: StateFlow<AppSettings?> = container.settings.data
        .map<AppSettings, AppSettings?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val songs: StateFlow<List<Song>> = container.library.observeSongs()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val separationStatus: StateFlow<SeparationManager.Status> = container.separation.status
    val tvCast = container.tvCast
    val studio = container.studio
    val audioRoute = container.audioRouting.route
    val separationQueue: StateFlow<List<String>> = container.separation.queued
    val separationFailures: StateFlow<Map<String, String>> = container.separation.failures

    // Préparation des pistes pour le lecteur (décodage gardé sur le téléphone, fait en arrière-plan).
    val preparationStatus: StateFlow<com.studiotab.app.player.PreparationManager.Status> = container.preparation.status
    val preparationQueue: StateFlow<List<String>> = container.preparation.queued
    val preparationFailures: StateFlow<Map<String, String>> = container.preparation.failures
    val preparedReady: StateFlow<Set<String>> = container.preparation.ready
    private val _preparedUsedMb = MutableStateFlow(0L)
    val preparedUsedMb: StateFlow<Long> = _preparedUsedMb

    val tabs = container.tabs

    fun prepare(base: String) = container.preparation.request(base)
    fun cancelPreparation(base: String) = container.preparation.cancel(base)

    fun refreshPreparedUsage() {
        viewModelScope.launch(Dispatchers.IO) { _preparedUsedMb.value = container.preparation.usedBytes() / 1_000_000 }
    }

    fun setPreparedLimit(mb: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            container.settings.setPreparedLimitMb(mb)
            container.preparedStore.evict(mb * 1_000_000L, container.preparation.protectedBases())
            container.preparation.refreshReady()
            _preparedUsedMb.value = container.preparation.usedBytes() / 1_000_000
        }
    }

    fun clearPrepared() {
        viewModelScope.launch(Dispatchers.IO) {
            container.preparation.clearAll()
            _preparedUsedMb.value = container.preparation.usedBytes() / 1_000_000
        }
    }
    val runs: StateFlow<Map<String, SeparationRun>> = container.settings.runs
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Lecteur multipiste (vit autant que l'appli, pas que l'écran). */
    val player = container.player
    val setlists = container.setlists
    val pedal = container.pedal

    /** Pont Bluetooth vers le NUX Mighty Plug Pro (vit autant que l'appli). */
    val plugPro = container.plugPro
    val profiles = container.profiles

    /** Analyse du son d'une piste guitare ou basse (phase 6). */
    val analysis = container.analysis

    /** Simulateur d'ampli et d'effets en temps réel. */
    val sim = container.sim

    /** Boucle de correction (enregistrer, comparer, corriger). */
    val correction = container.correction

    val updateState: StateFlow<UpdateState> = container.updater.state
    fun checkUpdate() = container.updater.check()
    fun installUpdate(info: UpdateInfo) = container.updater.downloadAndInstall(info)
    fun cancelUpdate() = container.updater.cancel()
    fun dismissUpdate() = container.updater.dismiss()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val _inbox = MutableStateFlow<List<InboxItem>>(emptyList())
    val inbox: StateFlow<List<InboxItem>> = _inbox

    private val _queue = MutableStateFlow<List<ImportCandidate>>(emptyList())
    val importQueue: StateFlow<List<ImportCandidate>> = _queue

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing

    private val _folderChoices = MutableStateFlow<List<FolderChoice>?>(null)
    val folderChoices: StateFlow<List<FolderChoice>?> = _folderChoices

    private val _navigateTo = MutableStateFlow<String?>(null)
    val navigateTo: StateFlow<String?> = _navigateTo

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private var sourcesObserverUri: Uri? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = requestRefresh()
    }

    init {
        // Détection pendant que l'appli est ouverte : médiathèque audio + dossier « 1 Sources ».
        resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        // La sortie du son suit toujours le réglage, même avant la première ouverture du lecteur.
        viewModelScope.launch {
            container.settings.data.map { it.audioOutput }.distinctUntilChanged()
                .collect { container.audioRouting.setMode(com.studiotab.app.audio.OutputMode.fromKey(it)) }
        }
        viewModelScope.launch {
            for (request in refreshRequests) {
                doRefresh()
                delay(500) // regroupe les rafales de notifications de changement
            }
        }
    }

    override fun onCleared() {
        resolver.unregisterContentObserver(observer)
        super.onCleared()
    }

    // ───────────────────────── Actualisation ─────────────────────────

    fun requestRefresh() {
        refreshRequests.trySend(Unit)
    }

    private suspend fun doRefresh() {
        _scanning.value = true
        try {
            container.library.scan()
            _inbox.value = container.inbox.pending()
            observeSources()
        } catch (e: Exception) {
            message("Erreur pendant l'analyse : ${e.message}")
        } finally {
            _scanning.value = false
        }
    }

    private suspend fun observeSources() {
        val layout = container.storage.layout() ?: return
        val uri = layout.sources.childrenUri
        if (uri == sourcesObserverUri) return
        sourcesObserverUri = uri
        try {
            resolver.registerContentObserver(uri, false, observer)
        } catch (_: Exception) {
            // Certains fournisseurs ne notifient pas : le scan à la reprise et le worker prennent le relais.
        }
    }

    private fun refreshInbox() {
        viewModelScope.launch { _inbox.value = container.inbox.pending() }
    }

    // ───────────────────────── Configuration ─────────────────────────

    fun onRootPicked(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                resolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (e: Exception) {
                message("Android n'a pas accordé l'accès durable à ce dossier. Choisissez-en un autre.")
                return@launch
            }
            container.storage.setRoot(uri)
            container.library.reset()
            val layout = container.storage.layout()
            if (layout == null) {
                message("Impossible de créer les dossiers ici. Choisissez un autre emplacement.")
            } else {
                message("Dossiers « Backing Tracks » prêts.")
            }
            requestRefresh()
        }
    }

    fun finishOnboarding() {
        viewModelScope.launch { container.settings.setOnboardingDone() }
    }

    fun loadFolderChoices() {
        viewModelScope.launch { _folderChoices.value = container.inbox.availableFolders() }
    }

    fun dismissFolderChoices() {
        _folderChoices.value = null
    }

    fun saveInboxFolders(folders: Set<String>) {
        viewModelScope.launch {
            container.settings.setInboxFolders(folders)
            _folderChoices.value = null
            requestRefresh()
        }
    }

    fun setIncludeOld(value: Boolean) {
        viewModelScope.launch {
            container.settings.setIncludeOld(value)
            refreshInbox()
        }
    }

    fun setNotifications(value: Boolean) {
        viewModelScope.launch { container.settings.setNotifications(value) }
    }

    // ───────────────────────── Navigation ─────────────────────────

    fun requestNavigation(destination: String) {
        _navigateTo.value = destination
    }

    fun clearNavigation() {
        _navigateTo.value = null
    }

    // ───────────────────────── Import ─────────────────────────

    /** Fichiers venus du menu Partager ou du sélecteur de fichiers. */
    fun addUris(uris: List<Uri>) {
        viewModelScope.launch {
            var failed = 0
            for (uri in uris) {
                try {
                    val candidate = container.importer.stage(uri)
                    _queue.update { it + candidate }
                } catch (e: Exception) {
                    failed++
                }
            }
            if (failed > 0) message("$failed fichier(s) illisible(s) ignoré(s).")
        }
    }

    /** Ouvre la fenêtre d'import (noms modifiables) pour un fichier du dossier de récupération. */
    fun reviewInboxItem(item: InboxItem) {
        viewModelScope.launch {
            if (_queue.value.any { it.inboxMediaId == item.mediaId }) return@launch
            val candidate = container.importer.fromInbox(item)
            _queue.update { it + candidate }
        }
    }

    fun importCurrent(artist: String, title: String, mode: ConflictMode) {
        val candidate = _queue.value.firstOrNull() ?: return
        if (_importing.value) return
        viewModelScope.launch {
            _importing.value = true
            try {
                val base = container.library.import(candidate, artist, title, mode)
                candidate.inboxMediaId?.let { container.inbox.markImported(it) }
                message("Importé : $base")
                dropHead(candidate)
                refreshInbox()
                requestRefresh()
            } catch (e: AlreadyExistsException) {
                message("« ${e.baseName} » existe déjà.")
            } catch (e: Exception) {
                message("Import impossible : ${e.message}")
            } finally {
                _importing.value = false
            }
        }
    }

    fun skipCurrent() {
        _queue.value.firstOrNull()?.let { dropHead(it) }
    }

    private fun dropHead(candidate: ImportCandidate) {
        container.importer.cleanup(candidate)
        _queue.update { list -> list.filterNot { it.key == candidate.key } }
    }

    fun ignoreInboxItem(item: InboxItem) {
        viewModelScope.launch {
            container.inbox.markIgnored(item.mediaId)
            refreshInbox()
        }
    }

    /** Importe tout le dossier de récupération avec les noms automatiques ; les doublons sont laissés de côté. */
    fun importAllInbox() {
        val items = _inbox.value
        if (items.isEmpty() || _importing.value) return
        viewModelScope.launch {
            _importing.value = true
            var done = 0
            var duplicates = 0
            var failed = 0
            for (item in items) {
                try {
                    val candidate = container.importer.fromInbox(item)
                    container.library.import(candidate, candidate.artist, candidate.title, ConflictMode.SKIP)
                    container.inbox.markImported(item.mediaId)
                    done++
                } catch (e: AlreadyExistsException) {
                    duplicates++
                } catch (e: Exception) {
                    failed++
                }
            }
            _importing.value = false
            val parts = buildList {
                add("$done importé(s)")
                if (duplicates > 0) add("$duplicates déjà présent(s)")
                if (failed > 0) add("$failed en échec")
            }
            message(parts.joinToString(", "))
            refreshInbox()
            requestRefresh()
        }
    }

    // ───────────────────────── Séparation des pistes ─────────────────────────

    /** Met le morceau en file d'attente et démarre le service de premier plan. */
    fun separate(base: String) {
        if (!container.separation.enqueue(base)) return
        ContextCompat.startForegroundService(getApplication(), Intent(getApplication(), SeparationService::class.java))
    }

    fun cancelSeparation(base: String) = container.separation.cancel(base)

    fun setSeparationThreads(value: Int) {
        viewModelScope.launch { container.settings.setSeparationThreads(value) }
    }

    // ───────────────────────── Chansons ─────────────────────────

    fun renameSong(oldBase: String, artist: String, title: String, onDone: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val newBase = container.library.rename(oldBase, artist, title)
                container.settings.moveRun(oldBase, newBase)
                container.settings.moveMix(oldBase, newBase)
                container.player.unloadIf(oldBase)
                container.takeStore.move(oldBase, newBase)
                container.profiles.songRenamed(oldBase, newBase)
                container.setlists.songRenamed(oldBase, newBase)
                requestRefresh()
                onDone(newBase)
            } catch (e: AlreadyExistsException) {
                message("« ${e.baseName} » existe déjà.")
            } catch (e: Exception) {
                message("Renommage impossible : ${e.message}")
            }
        }
    }

    /** Prépare l'ouverture d'un des dossiers dans le gestionnaire de fichiers. */
    fun openFolder(kind: FolderKind, base: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val layout = container.storage.layout()
                if (layout == null) {
                    message("Le dossier « Backing Tracks » n'est pas accessible.")
                    return@launch
                }
                var folder: SafFolder = when (kind) {
                    FolderKind.SOURCES -> layout.sources
                    FolderKind.STEMS -> layout.stems
                    FolderKind.BACKING -> layout.backing
                    FolderKind.TABS -> layout.tabs
                }
                var label = "Backing Tracks/" + when (kind) {
                    FolderKind.SOURCES -> com.studiotab.app.domain.Naming.SOURCES
                    FolderKind.STEMS -> com.studiotab.app.domain.Naming.STEMS
                    FolderKind.BACKING -> com.studiotab.app.domain.Naming.BACKING
                    FolderKind.TABS -> com.studiotab.app.domain.Naming.TABS
                }
                // Pistes et tablatures : on ouvre le dossier de la chanson s'il existe déjà.
                if (base != null && (kind == FolderKind.STEMS || kind == FolderKind.TABS)) {
                    container.saf.findChild(folder, base)?.takeIf { it.isDir }?.let {
                        folder = it.asFolder
                        label += "/$base"
                    }
                }
                val names = container.saf.list(folder).map { if (it.isDir) it.name + "/" else it.name }.sorted()
                val authority = folder.tree.authority ?: ""
                _events.send(
                    UiEvent.OpenFolder(
                        label = label,
                        documentUri = DocumentsContract.buildDocumentUri(authority, folder.docId),
                        treeDocumentUri = folder.uri,
                        names = names,
                    ),
                )
            } catch (e: Exception) {
                message("Impossible d'ouvrir le dossier : ${e.message}")
            }
        }
    }

    // ───────────────────────── Tablature Guitar Pro ─────────────────────────

    fun importTab(base: String, uri: android.net.Uri) {
        viewModelScope.launch {
            message(container.tabs.import(base, uri))
            requestRefresh()
        }
    }

    fun savePdfTab() {
        viewModelScope.launch {
            message(container.tabs.savePdf())
            requestRefresh()
        }
    }

    fun removeTab(base: String) {
        viewModelScope.launch {
            message(container.tabs.remove(base))
            requestRefresh()
        }
    }

    fun setTv(on: Boolean) = container.tvCast.setEnabled(on)

    fun setAudioOutput(key: String) {
        viewModelScope.launch {
            container.settings.setAudioOutput(key)
            container.audioRouting.setMode(com.studiotab.app.audio.OutputMode.fromKey(key))
        }
    }

    fun notify(text: String) = message(text)

    fun audioReport(): String = container.audioRouting.report()

    private fun message(text: String) {
        _events.trySend(UiEvent.Message(text))
    }
}
