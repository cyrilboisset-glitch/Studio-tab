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
import com.studiotab.app.UiEvent
import com.studiotab.app.data.Permissions
import com.studiotab.app.data.storage.StorageRepository
import com.studiotab.app.domain.FolderKind
import com.studiotab.app.separation.SeparationManager
import com.studiotab.app.tabs.TabManager

private const val LIBRARY = "library"
private const val SONG = "song"
private const val INBOX = "inbox"
private const val SETTINGS = "settings"
private const val PLAYER = "player"
private const val TABS = "tabs"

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
    val updateState by vm.updateState.collectAsState()
    val playerState by vm.player.state.collectAsState()
    val tabsUi by vm.tabs.open.collectAsState()
    val tabStatus by vm.tabStatus.collectAsState()
    val tabQueue by vm.tabQueue.collectAsState()
    val tabFailures by vm.tabFailures.collectAsState()

    // Tempo calculé par une ancienne version (parfois à moitié du bon) : on le recalcule une fois, sans refaire les notes.
    val outdatedBase = tabsUi?.takeIf { it.tempoOutdated }?.base
    LaunchedEffect(outdatedBase) {
        val ui = tabsUi
        val first = ui?.tabs?.firstOrNull { it.score != null }?.instrument
        if (ui != null && outdatedBase != null && first != null) vm.recomputeTempo(outdatedBase, first)
    }

    val snackbar = remember { SnackbarHostState() }
    var screen by rememberSaveable { mutableStateOf(LIBRARY) }
    var selectedBase by rememberSaveable { mutableStateOf<String?>(null) }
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

    BackHandler(enabled = !setupNeeded && screen != LIBRARY) {
        screen = if (screen == PLAYER || screen == TABS) SONG else LIBRARY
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
                onOpenTabs = {
                    selectedBase?.let(vm.tabs::open)
                    screen = TABS
                },
            )
            TABS -> TabScreen(
                ui = tabsUi,
                job = TabJobUi(
                    running = (tabStatus as? TabManager.Status.Running)?.takeIf { it.base == selectedBase },
                    queued = tabQueue.filter { it.first == selectedBase }.map { it.second }.toSet(),
                    error = tabFailures[selectedBase],
                ),
                player = playerState,
                snackbar = snackbar,
                actions = TabsActions(
                    onBack = { screen = SONG },
                    onTranscribe = { instrument -> selectedBase?.let { vm.transcribe(it, instrument) } },
                    onCancel = vm::cancelTabs,
                    onTuning = vm.tabs::setTuning,
                    onSensitivity = vm.tabs::setSensitivity,
                    onScaleTempo = vm.tabs::scaleTempo,
                    onOctave = vm.tabs::shiftOctave,
                    onSetTempo = vm.tabs::setTempo,
                    onRecomputeTempo = { instrument -> selectedBase?.let { vm.recomputeTempo(it, instrument) } },
                    onNudgeTempo = vm.tabs::nudgeTempo,
                    onShiftDownbeat = vm.tabs::shiftDownbeat,
                    onLoadPlayer = { selectedBase?.let(vm.player::load) },
                    onTogglePlay = vm.player::togglePlay,
                    onSeekMs = vm.player::seekToMs,
                ),
            )
            PLAYER -> PlayerScreen(
                state = playerState,
                snackbar = snackbar,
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
                snackbar = snackbar,
                onSong = { selectedBase = it.baseName; screen = SONG },
                onInbox = { screen = INBOX },
                onSettings = { screen = SETTINGS },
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
