package com.studiotab.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.studiotab.app.MainActivity
import com.studiotab.app.MainViewModel
import com.studiotab.app.cast.TvPresentationEffect
import com.studiotab.app.tabs.TabPhase
import com.studiotab.app.UiEvent
import com.studiotab.app.analysis.AnalysisPhase
import com.studiotab.app.plugpro.PlugProLink
import com.studiotab.app.data.Permissions
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.domain.FolderKind
import com.studiotab.app.player.PreparationManager
import com.studiotab.app.separation.SeparationManager

private const val LIBRARY = "library"
private const val SONG = "song"
private const val INBOX = "inbox"
private const val SETTINGS = "settings"
private const val PLAYER = "player"
private const val TAB = "tab"
private const val PLUGPRO = "plugpro"
private const val ANALYSIS = "analysis"
private const val SIM = "sim"
private const val CORRECTION = "correction"

@Composable
fun AppRoot(vm: MainViewModel) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val songs by vm.songs.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val inbox by vm.inbox.collectAsState()
    val queue by vm.importQueue.collectAsState()
    val importing by vm.importing.collectAsState()
    val folderChoices by vm.folderChoices.collectAsState()
    val navigateTo by vm.navigateTo.collectAsState()
    val sepStatus by vm.separationStatus.collectAsState()
    val sepQueue by vm.separationQueue.collectAsState()
    val sepFailures by vm.separationFailures.collectAsState()
    val runs by vm.runs.collectAsState()
    val prepStatus by vm.preparationStatus.collectAsState()
    val prepQueue by vm.preparationQueue.collectAsState()
    val prepFailures by vm.preparationFailures.collectAsState()
    val prepReady by vm.preparedReady.collectAsState()
    val preparedUsedMb by vm.preparedUsedMb.collectAsState()
    androidx.compose.runtime.LaunchedEffect(prepReady, prepStatus is PreparationManager.Status.Running) { vm.refreshPreparedUsage() }
    val updateState by vm.updateState.collectAsState()
    val playerState by vm.player.state.collectAsState()
    val pdfDraft by vm.tabs.pdf.collectAsState()
    val tabState by vm.tabs.state.collectAsState()
    val plugProUi by vm.plugPro.ui.collectAsState()
    val profilesUi by vm.profiles.ui.collectAsState()
    val plugProFound by vm.plugPro.found.collectAsState()
    val analysisUi by vm.analysis.ui.collectAsState()
    val simUi by vm.sim.ui.collectAsState()
    val correctionUi by vm.correction.ui.collectAsState()
    val rigUi by vm.sim.rig.ui.collectAsState()
    val tvDisplays by vm.tvCast.displays.collectAsState()
    val tvOn by vm.tvCast.enabled.collectAsState()
    val audioRoute by vm.audioRoute.collectAsState()
    val studioUi by vm.studio.ui.collectAsState()

    val snackbar = remember { SnackbarHostState() }
    var screen by rememberSaveable { mutableStateOf(LIBRARY) }
    var selectedBase by rememberSaveable { mutableStateOf<String?>(null) }
    var plugProTab by rememberSaveable { mutableStateOf(0) }
    var showRename by remember { mutableStateOf(false) }
    var folderFallback by remember { mutableStateOf<UiEvent.OpenFolder?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.requestRefresh() }

    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is UiEvent.Message -> snackbar.showSnackbar(event.text)
                is UiEvent.OpenFolder -> if (!tryOpenFolder(context, event)) folderFallback = event
            }
        }
    }

    val current = settings
    if (current == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    val rootOk = remember(current.rootTree) { StorageRepository.hasPermission(context, current.rootTree) }
    val setupNeeded = !current.onboardingDone || !rootOk

    // La télé reste allumée sur la tablature même quand on change d'écran sur le téléphone (par exemple pour régler le mix).
    val tvDisplay = remember(tvDisplays) { tvDisplays.firstOrNull()?.let { vm.tvCast.display(it.id) } }
    TvPresentationEffect(display = tvDisplay, enabled = tvOn && tabState.phase == TabPhase.READY && tabState.song != null) {
        StudioTabTheme { TvTabContent(tabState, playerState) }
    }

    LaunchedEffect(navigateTo, setupNeeded) {
        val destination = navigateTo
        if (destination != null && !setupNeeded) {
            screen = when (destination) {
                MainActivity.OPEN_INBOX -> INBOX
                MainActivity.OPEN_PLAYER -> {
                    selectedBase = vm.player.state.value.base ?: selectedBase
                    if (selectedBase != null) PLAYER else LIBRARY
                }
                else -> LIBRARY
            }
            vm.clearNavigation()
        }
    }

    val soundActions = SoundActions(
        load = { id -> vm.profiles.load(id) },
        choose = vm.profiles::setSongProfile,
        openEditor = { plugProTab = 2; screen = PLUGPRO },
        paste = vm.profiles::importForSong,
        setPlayed = vm.profiles::setPlayed,
        setAutoSend = vm.profiles::setAutoSend,
    )

    // Les messages des profils (par exemple « chargé dans l'éditeur ») s'affichent aussi hors de l'écran Plug Pro.
    LaunchedEffect(profilesUi.message, screen) {
        val text = profilesUi.message
        if (text != null && screen != PLUGPRO) {
            snackbar.showSnackbar(text)
            vm.profiles.clearMessage()
        }
    }

    BackHandler(enabled = !setupNeeded && screen != LIBRARY) {
        screen = when (screen) { PLAYER, ANALYSIS, TAB -> SONG; CORRECTION -> ANALYSIS; else -> LIBRARY }
    }

    if (setupNeeded) {
        SetupScreen(
            settings = current,
            rootOk = rootOk,
            snackbar = snackbar,
            onPickRoot = vm::onRootPicked,
            onChooseInboxFolders = vm::loadFolderChoices,
            onAudioPermissionResult = vm::requestRefresh,
            onNotificationsChange = vm::setNotifications,
            onFinish = vm::finishOnboarding,
        )
    } else {
        when (screen) {
            SONG -> SongScreen(
                song = songs.firstOrNull { it.baseName == selectedBase },
                separation = SeparationUi(
                    running = (sepStatus as? SeparationManager.Status.Running)?.takeIf { it.base == selectedBase },
                    queued = selectedBase in sepQueue,
                    error = sepFailures[selectedBase],
                    run = runs[selectedBase],
                ),
                onSeparate = { selectedBase?.let(vm::separate) },
                onCancelSeparation = { selectedBase?.let(vm::cancelSeparation) },
                snackbar = snackbar,
                onBack = { screen = LIBRARY },
                onOpenFolder = { kind: FolderKind -> vm.openFolder(kind, selectedBase) },
                onRename = { showRename = true },
                onOpenPlayer = {
                    selectedBase?.let(vm.player::load)
                    screen = PLAYER
                },
                preparation = run {
                    val b = selectedBase
                    val running = (prepStatus as? PreparationManager.Status.Running)?.takeIf { it.base == b }
                    PreparationUi(
                        ready = b in prepReady,
                        running = running?.fraction,
                        queuePosition = if (b != null && b in prepQueue) prepQueue.indexOf(b) + 1 + (if (prepStatus is PreparationManager.Status.Running) 1 else 0) else null,
                        error = prepFailures[b],
                    )
                },
                sounds = com.studiotab.app.profiles.SongSounds.ui(selectedBase, profilesUi),
                soundActions = soundActions,
                onImportTab = { uri -> selectedBase?.let { vm.importTab(it, uri) } },
                pdf = pdfDraft?.takeIf { it.base == selectedBase },
                pdfActions = PdfActions(
                    onPick = { uri -> selectedBase?.let { vm.tabs.startPdf(it, uri) } },
                    setSignature = vm.tabs::setPdfSignature,
                    setTempo = vm.tabs::setPdfTempo,
                    onSave = vm::savePdfTab,
                    onCancel = vm.tabs::cancelPdf,
                ),
                onOpenTab = { selectedBase?.let { vm.tabs.open(it) }; screen = TAB },
                onRemoveTab = { selectedBase?.let(vm::removeTab) },
                onPrepare = { selectedBase?.let(vm::prepare) },
                onCancelPreparation = { selectedBase?.let(vm::cancelPreparation) },
                onOpenAnalysis = {
                    selectedBase?.let(vm.analysis::open)
                    screen = ANALYSIS
                },
            )
            SIM -> SimScreen(
                ui = simUi,
                rig = rigUi,
                plugProReady = plugProUi.link is PlugProLink.State.Ready,
                plugProHasDraft = plugProUi.draft != null,
                snackbar = snackbar,
                actions = SimActions(
                    onBack = { screen = LIBRARY },
                    start = vm.sim::start,
                    stop = vm.sim::stop,
                    refreshInputs = vm.sim::refreshInputs,
                    selectInput = vm.sim::selectInput,
                    setInputGain = vm.sim::setInputGain,
                    edit = ModuleEdit(vm.sim::setParam, vm.sim::setEffect, vm.sim::setEnabled),
                    setMaster = vm.sim::setMaster,
                    copyFromPlugPro = { plugProUi.draft?.let { vm.sim.replace(it) } },
                    sendToPlugPro = {
                        vm.plugPro.applyDraft(simUi.preset.copy())
                        plugProTab = 2
                        screen = PLUGPRO
                    },
                    reset = { vm.sim.replace(com.studiotab.engine.plugpro.PlugProPreset.defaults()) },
                    clearMessage = vm.sim::clearMessage,
                ),
            )
            CORRECTION -> CorrectionScreen(
                ui = correctionUi,
                hasReference = analysisUi.phase is AnalysisPhase.Done,
                simRunning = rigUi.running,
                plugProReady = plugProUi.link is PlugProLink.State.Ready,
                snackbar = snackbar,
                actions = CorrectionActions(
                    onBack = { vm.correction.reset(); screen = ANALYSIS },
                    setTarget = vm.correction::setTarget,
                    inputs = vm.correction::inputs,
                    selectInput = vm.correction::selectInput,
                    setSeconds = vm.correction::setSeconds,
                    record = vm.correction::record,
                    stop = vm.correction::stopRecording,
                    apply = vm.correction::applyCorrection,
                    reset = vm.correction::reset,
                    openSimulator = { screen = SIM },
                    openPlugPro = { plugProTab = 2; screen = PLUGPRO },
                    startSim = vm.sim::start,
                    stopSim = vm.sim::stop,
                ),
            )
            ANALYSIS -> AnalysisScreen(
                title = songs.firstOrNull { it.baseName == selectedBase }?.let { "${it.artist} - ${it.title}" } ?: "",
                ui = analysisUi,
                plugProReady = plugProUi.link is PlugProLink.State.Ready,
                snackbar = snackbar,
                actions = AnalysisActions(
                    onBack = { screen = SONG },
                    setInstrument = vm.analysis::setInstrument,
                    analyze = vm.analysis::analyze,
                    reset = vm.analysis::reset,
                    openCorrection = { screen = CORRECTION },
                    tryInSimulator = {
                        (analysisUi.phase as? AnalysisPhase.Done)?.let { vm.sim.replace(it.plan.preset) }
                        screen = SIM
                    },
                    sendToPlugPro = {
                        val done = analysisUi.phase as? AnalysisPhase.Done
                        if (done != null && plugProUi.link is PlugProLink.State.Ready) {
                            vm.plugPro.applyDraft(done.plan.preset)
                            plugProTab = 2
                        } else {
                            plugProTab = 0
                        }
                        screen = PLUGPRO
                    },
                ),
            )
            PLAYER -> PlayerScreen(
                state = playerState,
                studio = studioUi,
                sounds = com.studiotab.app.profiles.SongSounds.ui(
                    playerState.base,
                    profilesUi,
                    bassSilent = com.studiotab.app.profiles.SongSounds.silent(playerState.tracks, "basse"),
                    guitarSilent = com.studiotab.app.profiles.SongSounds.silent(playerState.tracks, "guitare"),
                ),
                soundActions = soundActions,
                snackbar = snackbar,
                studioActions = StudioActions(
                    onRecord = vm.studio::startRecording,
                    onStop = vm.studio::stopRecording,
                    onChannel = vm.studio::setChannelMode,
                    onNudge = vm.studio::nudgeCompensation,
                    onAmp = vm.studio::setAmp,
                    onDelete = vm.studio::delete,
                    onDismissMessage = vm.studio::dismissMessage,
                    onRefreshInput = vm.studio::refreshInput,
                ),
                actions = PlayerActions(
                    onBack = { screen = SONG },
                    onRetry = { selectedBase?.let { vm.player.unload(); vm.player.load(it) } },
                    onTogglePlay = vm.player::togglePlay,
                    onSeek = vm.player::seekToMs,
                    onSkip = vm.player::skipMs,
                    onSpeed = vm.player::setSpeed,
                    onLoopStart = vm.player::setLoopStart,
                    onLoopEnd = vm.player::setLoopEnd,
                    onLoopClear = vm.player::clearLoop,
                    onVolume = vm.player::setVolume,
                    onMute = vm.player::toggleMute,
                    onSolo = vm.player::toggleSolo,
                    onExport = vm.player::export,
                    onDismissExport = vm.player::dismissExport,
                    onClearMessage = vm.player::clearMessage,
                    onCountIn = vm.player::setCountIn,
                    onNudgeBpm = vm.player::nudgeBpm,
                    onScaleBpm = vm.player::scaleBpm,
                    onTapTempo = vm.player::tapTempo,
                    onDetectTempo = vm.player::detectTempo,
                ),
            )
            TAB -> TabScreen(
                tab = tabState,
                player = playerState,
                tv = TvUi(tvDisplays, tvOn, audioRoute.label, audioRoute.tvRisk),
                snackbar = snackbar,
                actions = TabActions(
                    onBack = { screen = SONG },
                    onTogglePlay = vm.player::togglePlay,
                    onLoadPlayer = { selectedBase?.let(vm.player::load) },
                    onSeekMs = vm.player::seekToMs,
                    onTrack = vm.tabs::setTrack,
                    onOffset = { vm.tabs.setSync(offsetMs = it) },
                    onNudgeOffset = vm.tabs::nudgeOffset,
                    onScale = { vm.tabs.setSync(scale = it) },
                    onResetSync = vm.tabs::resetSync,
                    onDetectTempo = vm.player::detectTempo,
                    onClearPlayerMessage = vm.player::clearMessage,
                    onToggleTv = vm::setTv,
                    onCastSettings = {
                        if (!openCastSettings(context)) {
                            vm.notify("Ouvrez le panneau rapide d'Android et touchez « Diffuser » (ou Cast, Smart View), puis choisissez la télé.")
                        }
                    },
                ),
            )
            PLUGPRO -> PlugProScreen(
                initialTab = plugProTab,
                profiles = profilesUi,
                songNames = songs.map { it.baseName }.toSet(),
                profileActions = ProfileActions(
                    importText = vm.profiles::importText,
                    importUri = vm.profiles::importUri,
                    exportText = vm.profiles::exportText,
                    exportDraftText = vm.profiles::exportDraftText,
                    exportToUri = vm.profiles::exportToUri,
                    saveDraftAs = vm.profiles::saveDraftAs,
                    delete = vm.profiles::delete,
                    load = vm.profiles::load,
                    clearReport = vm.profiles::clearReport,
                    clearMessage = vm.profiles::clearMessage,
                ),
                ui = plugProUi,
                found = plugProFound,
                lastAddress = current.plugProAddress,
                lastName = current.plugProName,
                snackbar = snackbar,
                actions = PlugProActions(
                    onBack = { vm.plugPro.stopTuner(); screen = LIBRARY },
                    scan = vm.plugPro::scan,
                    stopScan = vm.plugPro::stopScan,
                    connect = vm.plugPro::connect,
                    disconnect = vm.plugPro::disconnect,
                    reload = vm.plugPro::reloadPresets,
                    selectPreset = vm.plugPro::selectPreset,
                    setReservedSlot = vm.plugPro::setReservedSlot,
                    setParam = vm.plugPro::setParam,
                    setEffect = vm.plugPro::setEffect,
                    setEnabled = vm.plugPro::setEnabled,
                    setMaster = vm.plugPro::setMaster,
                    revert = vm.plugPro::revertDraft,
                    save = { vm.plugPro.saveDraft(confirmed = true) },
                    startTuner = vm.plugPro::startTuner,
                    stopTuner = vm.plugPro::stopTuner,
                    setTunerMode = vm.plugPro::setTunerMode,
                    setTunerReference = vm.plugPro::setTunerReference,
                    setTunerMuted = vm.plugPro::setTunerMuted,
                    clearMessage = vm.plugPro::clearMessage,
                    hasPermissions = vm.plugPro::hasPermissions,
                    isBluetoothOn = vm.plugPro::isBluetoothOn,
                    isSupported = vm.plugPro::isSupported,
                ),
            )
            INBOX -> InboxScreen(
                items = inbox,
                settings = current,
                hasAudioPermission = Permissions.hasAudio(context),
                busy = importing,
                snackbar = snackbar,
                onBack = { screen = LIBRARY },
                onReview = vm::reviewInboxItem,
                onIgnore = vm::ignoreInboxItem,
                onImportAll = vm::importAllInbox,
                onIncludeOld = vm::setIncludeOld,
                onSettings = { screen = SETTINGS },
            )
            SETTINGS -> SettingsScreen(
                settings = current,
                rootOk = rootOk,
                songCount = songs.size,
                snackbar = snackbar,
                onBack = { screen = LIBRARY },
                onPickRoot = vm::onRootPicked,
                onChooseInboxFolders = vm::loadFolderChoices,
                onAudioPermissionResult = vm::requestRefresh,
                onNotificationsChange = vm::setNotifications,
                onThreads = vm::setSeparationThreads,
                preparedUsedMb = preparedUsedMb,
                onPreparedLimit = vm::setPreparedLimit,
                onClearPrepared = vm::clearPrepared,
                audioRoute = audioRoute.label,
                onAudioOutput = vm::setAudioOutput,
                audioReport = vm::audioReport,
                onRefresh = vm::requestRefresh,
                updateState = updateState,
                onCheckUpdate = vm::checkUpdate,
                onInstallUpdate = vm::installUpdate,
                onCancelUpdate = vm::cancelUpdate,
                onDismissUpdate = vm::dismissUpdate,
            )
            else -> LibraryScreen(
                songs = songs,
                scanning = scanning,
                inboxCount = inbox.size,
                separationLabel = { base ->
                    val running = sepStatus as? SeparationManager.Status.Running
                    when {
                        running?.base == base -> "Séparation ${(running.fraction * 100).toInt()} %"
                        base in sepQueue -> "En attente"
                        else -> null
                    }
                },
                preparationLabel = { base ->
                    val running = prepStatus as? PreparationManager.Status.Running
                    when {
                        running?.base == base -> "Préparation ${(running.fraction * 100).toInt()} %"
                        base in prepQueue -> "Préparation en attente"
                        base in prepReady -> "Prête pour le lecteur"
                        else -> null
                    }
                },
                snackbar = snackbar,
                onSong = { selectedBase = it.baseName; screen = SONG },
                onInbox = { screen = INBOX },
                onSettings = { screen = SETTINGS },
                onPlugPro = { screen = PLUGPRO },
                onSimulator = { screen = SIM },
                onRefresh = vm::requestRefresh,
                onPickFiles = vm::addUris,
            )
        }
    }

    // ── Fenêtres ──
    queue.firstOrNull()?.let { candidate ->
        ImportDialog(
            candidate = candidate,
            position = 1,
            total = queue.size,
            existingBases = songs.map { it.baseName.lowercase() }.toSet(),
            busy = importing,
            onImport = vm::importCurrent,
            onSkip = vm::skipCurrent,
        )
    }

    folderChoices?.let { choices ->
        InboxFoldersDialog(choices = choices, onSave = vm::saveInboxFolders, onDismiss = vm::dismissFolderChoices)
    }

    folderFallback?.let { event ->
        FolderContentsDialog(event = event, onDismiss = { folderFallback = null })
    }

    ImportReportDialog(profilesUi.report, onDismiss = vm.profiles::clearReport)

    if (showRename) {
        val song = songs.firstOrNull { it.baseName == selectedBase }
        if (song != null) {
            RenameDialog(
                initialArtist = song.artist,
                initialTitle = song.title,
                onConfirm = { artist, title ->
                    showRename = false
                    vm.renameSong(song.baseName, artist, title) { newBase -> selectedBase = newBase }
                },
                onDismiss = { showRename = false },
            )
        } else {
            showRename = false
        }
    }
}

/** Ouvre les réglages de diffusion d'Android ; faux si ce téléphone n'a pas cet écran. */
private fun openCastSettings(context: android.content.Context): Boolean = try {
    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_CAST_SETTINGS))
    true
} catch (_: android.content.ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
