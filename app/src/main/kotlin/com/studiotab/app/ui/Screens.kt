package com.studiotab.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.studiotab.app.data.inbox.InboxItem
import com.studiotab.app.data.settings.AppSettings
import com.studiotab.app.data.settings.SeparationRun
import com.studiotab.app.BuildConfig
import com.studiotab.app.separation.SeparationManager
import com.studiotab.app.update.UpdateInfo
import com.studiotab.app.update.UpdateState
import com.studiotab.app.work.formatDuration
import java.util.Locale
import com.studiotab.app.domain.FolderKind
import com.studiotab.app.domain.Song

// ───────────────────────── Premier lancement ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    settings: AppSettings,
    rootOk: Boolean,
    snackbar: SnackbarHostState,
    onPickRoot: (Uri) -> Unit,
    onChooseInboxFolders: () -> Unit,
    onAudioPermissionResult: () -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
    onFinish: () -> Unit,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Bienvenue dans Studio Tab") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Tout se passe sur votre téléphone : aucune donnée audio n'en sort. Internet ne sert qu'au bouton « Mise à jour » des Réglages.",
                style = MaterialTheme.typography.bodyMedium,
            )
            SetupCards(settings, rootOk, onPickRoot, onChooseInboxFolders, onAudioPermissionResult, onNotificationsChange)
            Button(onClick = onFinish, enabled = rootOk, modifier = Modifier.fillMaxWidth()) {
                Text("Terminer")
            }
            if (!rootOk) {
                Text(
                    "Choisissez d'abord l'emplacement des backing tracks.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ───────────────────────── Bibliothèque ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    songs: List<Song>,
    scanning: Boolean,
    inboxCount: Int,
    separationLabel: (String) -> String?,
    preparationLabel: (String) -> String?,
    snackbar: SnackbarHostState,
    onSong: (Song) -> Unit,
    onInbox: () -> Unit,
    onSettings: () -> Unit,
    onHome: (HomeTab) -> Unit,
    onSimulator: () -> Unit,
    onRefresh: () -> Unit,
    onPickFiles: (List<Uri>) -> Unit,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onPickFiles(uris)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Studio Tab") },
                actions = {
                    TextButton(onClick = onSimulator) { Text("Simulateur") }
                    IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, contentDescription = "Actualiser") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, contentDescription = "Réglages") }
                },
            )
        },
        bottomBar = { HomeBar(HomeTab.SONGS, onHome) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { picker.launch(arrayOf("audio/*", "application/ogg")) },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Ajouter un fichier") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (inboxCount > 0) {
                Card(
                    onClick = onInbox,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        if (inboxCount == 1) "1 nouveau fichier audio à importer" else "$inboxCount nouveaux fichiers audio à importer",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            if (songs.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Aucun morceau pour le moment", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Déposez un fichier audio dans « 1 Sources », utilisez le bouton « Ajouter un fichier », " +
                            "ou partagez un morceau vers Studio Tab depuis une autre appli.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(songs, key = { it.baseName }) { song -> SongRow(song, separationLabel(song.baseName), preparationLabel(song.baseName)) { onSong(song) } }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongRow(song: Song, separationLabel: String?, preparationLabel: String?, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(song.coverPath, Modifier.size(64.dp))
            Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Les pastilles passent à la ligne quand il y en a trop, au lieu d'être écrasées.
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val ready = song.hasStems || song.hasTabs
                    song.statusLabels.forEach { StatusPill(it, highlighted = ready) }
                    if (separationLabel != null) StatusPill(separationLabel, highlighted = true)
                    if (preparationLabel != null) StatusPill(preparationLabel, highlighted = true)
                }
            }
        }
    }
}

// ───────────────────────── Fiche chanson ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongScreen(
    song: Song?,
    separation: SeparationUi,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onOpenFolder: (FolderKind) -> Unit,
    onRename: () -> Unit,
    onSeparate: () -> Unit,
    onCancelSeparation: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenAnalysis: () -> Unit,
    preparation: PreparationUi,
    onPrepare: () -> Unit,
    onCancelPreparation: () -> Unit,
    onImportTab: (android.net.Uri) -> Unit,
    pdf: com.studiotab.app.tabs.PdfDraft?,
    pdfActions: PdfActions,
    onOpenTab: () -> Unit,
    onRemoveTab: () -> Unit,
    sounds: com.studiotab.app.profiles.SongSounds.Ui,
    soundActions: SoundActions,
    onStage: () -> Unit,
    setlists: List<com.studiotab.engine.practice.Setlist>,
    onAddToList: (listId: String) -> Unit,
    onNewList: (name: String) -> Unit,
    onAddFromCatalog: (com.studiotab.engine.plugpro.PresetFile, String) -> Unit,
    tab: Int,
    onTab: (Int) -> Unit,
) {
    var choosingList by remember { mutableStateOf(false) }
    var namingList by remember { mutableStateOf(false) }
    var confirmSeparate by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(song?.title ?: "Morceau", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (song == null) {
            Column(Modifier.padding(padding).padding(24.dp)) {
                Text("Ce morceau n'existe plus dans « 1 Sources ».")
                TextButton(onClick = onBack) { Text("Retour à la bibliothèque") }
            }
            return@Scaffold
        }
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(song.coverPath, Modifier.size(72.dp))
                Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(song.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val ready = song.hasStems || song.hasTabs
                        song.statusLabels.forEach { StatusPill(it, highlighted = ready) }
                    }
                }
            }
            val playable = song.hasStems && !separation.active
            TabRow(selectedTabIndex = tab) {
                SONG_TABS.forEachIndexed { i, label -> Tab(selected = tab == i, onClick = { onTab(i) }, text = { Text(label, maxLines = 1) }) }
            }
            // Une position de défilement par onglet.
            key(tab) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (tab) {
                        0 -> {
                            if (playable) {
                                Button(onClick = onOpenPlayer, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                                    Text("Ouvrir le lecteur (backing track)")
                                }
                                FilledTonalButton(onClick = onStage, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Mode scène") }
                                PreparationCard(preparation, onPrepare, onCancelPreparation)
                            } else {
                                SeparationCard(song, separation, onAsk = { confirmSeparate = true }, onCancel = onCancelSeparation)
                            }
                            OutlinedButton(onClick = { choosingList = true }, modifier = Modifier.fillMaxWidth()) { Text("Ajouter à une liste") }
                        }
                        1 -> TabCard(hasTabs = song.hasTabs, onImport = onImportTab, pdf = pdf, pdfActions = pdfActions, onOpen = onOpenTab, onRemove = onRemoveTab)
                        2 -> {
                            SongSoundsCard(sounds, soundActions, showTarget = false)
                            SongCatalogCard(song.baseName, sounds, onAddFromCatalog)
                            if (playable) {
                                OutlinedButton(onClick = onOpenAnalysis, modifier = Modifier.fillMaxWidth()) { Text("Analyser le son (guitare / basse)") }
                            }
                        }
                        else -> {
                            Text("Fichier : ${song.sourceName}", style = MaterialTheme.typography.bodyMedium)
                            Text("Ouvrir le dossier", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { onOpenFolder(FolderKind.SOURCES) }, modifier = Modifier.weight(1f)) { Text("Source") }
                                OutlinedButton(onClick = { onOpenFolder(FolderKind.STEMS) }, modifier = Modifier.weight(1f)) { Text("Pistes") }
                            }
                            if (playable) SeparationCard(song, separation, onAsk = { confirmSeparate = true }, onCancel = onCancelSeparation)
                            OutlinedButton(onClick = onRename, enabled = !separation.active, modifier = Modifier.fillMaxWidth()) {
                                Text("Renommer le morceau")
                            }
                        }
                    }
                }
            }
        }
        if (confirmSeparate) {
            AlertDialog(
                onDismissRequest = { confirmSeparate = false },
                title = { Text("Séparer les pistes ?") },
                text = {
                    Text(
                        "Le calcul se fait sur le téléphone et peut durer plusieurs minutes (plus que la durée du morceau). " +
                            "Il continue en arrière-plan avec une notification, et chauffe un peu le téléphone. " +
                            "Les 6 pistes seront enregistrées dans « 2 Pistes »."
                    )
                },
                confirmButton = {
                    TextButton(onClick = { confirmSeparate = false; onSeparate() }) { Text("Séparer") }
                },
                dismissButton = { TextButton(onClick = { confirmSeparate = false }) { Text("Annuler") } },
            )
        }
        if (choosingList) {
            AlertDialog(
                onDismissRequest = { choosingList = false },
                title = { Text("Ajouter à une liste") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        for (list in setlists) {
                            val already = song.baseName in list.songs
                            TextButton(
                                onClick = { choosingList = false; onAddToList(list.id) },
                                enabled = !already,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(if (already) "${list.name} (déjà dedans)" else list.name) }
                        }
                        TextButton(onClick = { choosingList = false; namingList = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Nouvelle liste…")
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { choosingList = false }) { Text("Fermer") } },
            )
        }
        if (namingList) {
            NameDialog("Nouvelle liste", "", "Créer", onDismiss = { namingList = false }) { name ->
                namingList = false
                onNewList(name)
            }
        }
    }
}

private val SONG_TABS = listOf("Jouer", "Tablature", "Son", "Fichiers")

/** Les presets du catalogue hors ligne qui correspondent à ce morceau. */
@Composable
private fun SongCatalogCard(
    base: String,
    sounds: com.studiotab.app.profiles.SongSounds.Ui,
    onAdd: (com.studiotab.engine.plugpro.PresetFile, String) -> Unit,
) {
    val entries = remember(base) { com.studiotab.engine.practice.PresetCatalog.forSong(base) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Catalogue", style = MaterialTheme.typography.titleSmall)
            if (entries.isEmpty()) {
                Text(
                    "Ce morceau n'est pas dans le catalogue (ou son nom est écrit autrement). Voyez l'onglet Catalogue de l'accueil.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "Points de départ non vérifiés à l'oreille : ajustez-les avec votre instrument.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                for (preset in entries.flatMap { it.presets }) {
                    val slot = com.studiotab.engine.plugpro.SongMatch.slotOf(preset.instrument)
                    val chosen = sounds.picks[slot]?.item?.let { com.studiotab.app.profiles.SongSounds.sameName(it.name, preset.name) } == true
                    CatalogPreset(
                        preset,
                        button = if (chosen) "Choisi pour ce morceau" else "Utiliser pour ce morceau",
                        enabled = !chosen,
                        onClick = { onAdd(preset, base) },
                    )
                }
            }
        }
    }
}

/** Ce que l'écran d'un morceau doit savoir de la séparation. */
data class SeparationUi(
    val running: SeparationManager.Status.Running? = null,
    val queued: Boolean = false,
    val error: String? = null,
    val run: SeparationRun? = null,
) {
    val active: Boolean get() = running != null || queued
}

@Composable
private fun SeparationCard(song: Song, ui: SeparationUi, onAsk: () -> Unit, onCancel: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Séparation des pistes", style = MaterialTheme.typography.titleMedium)
            when {
                ui.running != null -> {
                    val r = ui.running
                    LinearProgressIndicator(progress = { r.fraction }, modifier = Modifier.fillMaxWidth())
                    val eta = r.etaMs?.let { " · reste environ ${formatDuration(it)}" } ?: ""
                    Text("${r.stage.label} — ${(r.fraction * 100).toInt()} %$eta")
                    Text(
                        "Vous pouvez quitter l'appli : le calcul continue en arrière-plan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onCancel) { Text("Annuler") }
                }
                ui.queued -> {
                    Text("En attente : un autre morceau est en cours de traitement.")
                    OutlinedButton(onClick = onCancel) { Text("Retirer de la file") }
                }
                song.hasStems -> {
                    Text("Pistes déjà séparées (batterie, basse, guitare, piano, voix, autres).")
                    ui.run?.let { run ->
                        val ratio = run.processingMs.toDouble() / run.audioMs.coerceAtLeast(1)
                        Text(
                            "Temps de traitement : ${formatDuration(run.processingMs)} pour ${formatDuration(run.audioMs)} de musique " +
                                "(${"%.1f".format(Locale.FRANCE, ratio)} × la durée du morceau, ${run.chunks} segments, ${run.threads} threads).",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text(
                        "La séparation ne se fait qu'une fois par morceau.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    ui.error?.let {
                        Text("La dernière tentative a échoué — $it", color = MaterialTheme.colorScheme.error)
                    }
                    Button(onClick = onAsk, modifier = Modifier.fillMaxWidth()) {
                        Text(if (ui.error != null) "Réessayer" else "Séparer les pistes")
                    }
                    Text(
                        "Isole batterie, basse, guitare, piano, voix et le reste. Tout se calcule sur le téléphone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ───────────────────────── Fichiers à importer ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    items: List<InboxItem>,
    settings: AppSettings,
    hasAudioPermission: Boolean,
    busy: Boolean,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onReview: (InboxItem) -> Unit,
    onIgnore: (InboxItem) -> Unit,
    onImportAll: () -> Unit,
    onIncludeOld: (Boolean) -> Unit,
    onSettings: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Fichiers à importer") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                !hasAudioPermission || settings.inboxFolders.isEmpty() -> {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Aucun dossier de récupération n'est configuré.")
                        Button(onClick = onSettings) { Text("Ouvrir les réglages") }
                    }
                }
                else -> {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Inclure les fichiers plus anciens", modifier = Modifier.weight(1f))
                        Switch(checked = settings.includeOld, onCheckedChange = onIncludeOld)
                    }
                    if (items.isNotEmpty()) {
                        Button(
                            onClick = onImportAll,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        ) { Text("Tout importer (noms automatiques)") }
                    }
                    if (items.isEmpty()) {
                        Text(
                            "Rien de nouveau dans : ${settings.inboxFolders.sorted().joinToString(", ")}",
                            modifier = Modifier.padding(24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(items, key = { it.mediaId }) { item ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(item.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${item.folder} · ${formatSize(item.size)} · ${formatDate(item.dateAdded)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = { onReview(item) }, enabled = !busy) { Text("Importer…") }
                                            TextButton(onClick = { onIgnore(item) }, enabled = !busy) { Text("Ignorer") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ───────────────────────── Réglages ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    rootOk: Boolean,
    songCount: Int,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onPickRoot: (Uri) -> Unit,
    onChooseInboxFolders: () -> Unit,
    onAudioPermissionResult: () -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
    onThreads: (Int) -> Unit,
    preparedUsedMb: Long,
    onPreparedLimit: (Int) -> Unit,
    onClearPrepared: () -> Unit,
    audioRoute: String,
    onAudioOutput: (String) -> Unit,
    audioReport: () -> String,
    onRefresh: () -> Unit,
    updateState: UpdateState,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: (UpdateInfo) -> Unit,
    onCancelUpdate: () -> Unit,
    onDismissUpdate: () -> Unit,
    onPedal: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Réglages") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            UpdateCard(updateState, onCheckUpdate, onInstallUpdate, onCancelUpdate, onDismissUpdate)
            OutlinedButton(onClick = onPedal, modifier = Modifier.fillMaxWidth()) { Text("Pédale Bluetooth") }
            SetupCards(settings, rootOk, onPickRoot, onChooseInboxFolders, onAudioPermissionResult, onNotificationsChange)
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Séparation des pistes", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Nombre de cœurs du processeur utilisés par l'IA. 4 correspond aux 4 cœurs rapides du téléphone ; " +
                            "plus n'est pas forcément plus rapide. Comparez les temps affichés sur la fiche d'un morceau.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 3, 4, 6, 8).forEach { n ->
                            FilterChip(
                                selected = settings.separationThreads == n,
                                onClick = { onThreads(n) },
                                label = { Text("$n") },
                            )
                        }
                    }
                }
            }
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pistes préparées pour le lecteur", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Chaque morceau préparé occupe environ 40 Mo par minute de musique. Au-delà de la limite, les morceaux " +
                            "utilisés le moins récemment sont supprimés ; ils sont refaits en arrière-plan quand on en a besoin.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Occupé : ${"%.1f".format(java.util.Locale.FRANCE, preparedUsedMb / 1000.0)} Go sur ${"%.0f".format(java.util.Locale.FRANCE, settings.preparedLimitMb / 1000.0)} Go maximum")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2000, 4000, 8000, 16000).forEach { mb ->
                            FilterChip(selected = settings.preparedLimitMb == mb, onClick = { onPreparedLimit(mb) }, label = { Text("${mb / 1000} Go") })
                        }
                    }
                    OutlinedButton(onClick = onClearPrepared, modifier = Modifier.fillMaxWidth()) { Text("Supprimer les pistes préparées") }
                }
            }
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sortie du son", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Le son du lecteur peut être verrouillé sur le Plug Pro (USB, ou Bluetooth audio), même si une télé est " +
                            "branchée ou diffusée. L'appli n'envoie à la télé que l'image de la tablature.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = settings.audioOutput != "system", onClick = { onAudioOutput("plug") }, label = { Text("Plug Pro d'abord") })
                        FilterChip(selected = settings.audioOutput == "system", onClick = { onAudioOutput("system") }, label = { Text("Choix d'Android") })
                    }
                    Text("Sortie actuelle : $audioRoute")
                    var report by remember { mutableStateOf<String?>(null) }
                    OutlinedButton(onClick = { report = if (report == null) audioReport() else null }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (report == null) "Que voit Android ? (diagnostic)" else "Masquer le diagnostic")
                    }
                    report?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
                }
            }
            BackgroundHelpCard()
            OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) { Text("Rechercher maintenant") }
            Text(
                "$songCount morceau(x) dans la bibliothèque. Internet ne sert qu'au bouton « Mise à jour » : " +
                    "vos fichiers audio restent sur ce téléphone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


// ───────────────────────── Mise à jour de l'appli ─────────────────────────

@Composable
private fun UpdateCard(
    state: UpdateState,
    onCheck: () -> Unit,
    onInstall: (UpdateInfo) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Mise à jour de Studio Tab", style = MaterialTheme.typography.titleMedium)
            Text(
                "Version installée : ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}).",
                style = MaterialTheme.typography.bodyMedium,
            )
            when (state) {
                UpdateState.Idle -> {
                    Button(onClick = onCheck, modifier = Modifier.fillMaxWidth()) { Text("Mise à jour") }
                    Text(
                        "Cherche la dernière version sur GitHub. Seul ce bouton utilise Internet ; aucune donnée n'est envoyée.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                UpdateState.Checking -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Recherche de la dernière version…", style = MaterialTheme.typography.bodyMedium)
                }
                is UpdateState.UpToDate -> {
                    Text("Vous avez déjà la dernière version.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("OK") }
                }
                is UpdateState.Available -> {
                    val mo = state.info.sizeBytes / 1_000_000
                    Text(
                        "Nouvelle version disponible (build ${state.info.build}, $mo Mo). Utilisez le Wi-Fi si possible " +
                            "et restez dans l'appli pendant le téléchargement.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = {
                            if (!context.packageManager.canRequestPackageInstalls()) {
                                // Android demande d'autoriser Studio Tab à installer des applis : une seule fois.
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
                                )
                            } else {
                                onInstall(state.info)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (context.packageManager.canRequestPackageInstalls()) "Télécharger et installer"
                            else "Autoriser l'installation, puis revenir ici",
                        )
                    }
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Plus tard") }
                }
                is UpdateState.Downloading -> {
                    LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Téléchargement… ${(state.fraction * 100).toInt()} %",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Annuler") }
                }
                UpdateState.Installing -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        "Installation… Android va demander de confirmer. L'appli redémarrera ensuite.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                is UpdateState.Failed -> {
                    Text(
                        "Échec : ${state.message}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(onClick = onCheck, modifier = Modifier.fillMaxWidth()) { Text("Réessayer") }
                }
            }
        }
    }
}


/** État de la préparation des pistes d'un morceau pour le lecteur (décodage gardé sur le téléphone). */
data class PreparationUi(
    val ready: Boolean = false,
    /** Avancement 0..1 si la préparation de ce morceau est en cours. */
    val running: Float? = null,
    val queuePosition: Int? = null,
    val error: String? = null,
)

@Composable
private fun PreparationCard(p: PreparationUi, onPrepare: () -> Unit, onCancel: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Préparation pour le lecteur", style = MaterialTheme.typography.titleSmall)
            when {
                p.running != null -> {
                    Text("Préparation en cours : ${(p.running * 100).toInt()} %")
                    LinearProgressIndicator(progress = { p.running }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Elle continue en arrière-plan : vous pouvez quitter cet écran et utiliser d'autres morceaux.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Annuler") }
                }
                p.queuePosition != null -> {
                    Text("En attente (n° ${p.queuePosition}) : elle démarrera toute seule.")
                    OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Annuler") }
                }
                p.ready -> Text(
                    "Pistes prêtes : le lecteur s'ouvre tout de suite sur ce morceau, sans attente.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                else -> {
                    p.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Text(
                        "Les 6 pistes ne sont pas encore décodées pour le lecteur. Préparez-les maintenant en arrière-plan : " +
                            "elles sont gardées sur le téléphone, et le lecteur s'ouvrira ensuite instantanément.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = onPrepare, modifier = Modifier.fillMaxWidth()) { Text("Préparer maintenant") }
                }
            }
        }
    }
}


/** Import, conversion depuis un PDF et ouverture de la tablature Guitar Pro du morceau. */
@Composable
private fun TabCard(
    hasTabs: Boolean,
    onImport: (android.net.Uri) -> Unit,
    pdf: com.studiotab.app.tabs.PdfDraft?,
    pdfActions: PdfActions,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(onImport) }
    val pdfPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(pdfActions.onPick) }
    var confirmRemove by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Tablature Guitar Pro", style = MaterialTheme.typography.titleSmall)
            Text(
                "Importez un fichier Guitar Pro (.gp3, .gp4, .gp5, .gp de Guitar Pro 7 ou 8) que vous avez : la tablature défile en suivant le lecteur. " +
                    "Vous pouvez aussi convertir un PDF de tablature exporté par un logiciel (pas un scan ni une photo) : " +
                    "l'appli en fait une partition Guitar Pro à vérifier. Les fichiers .gpx (Guitar Pro 6) ne sont pas pris en charge.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasTabs) Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text("Ouvrir la tablature") }
            OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (hasTabs) "Remplacer par un autre fichier Guitar Pro" else "Importer un fichier Guitar Pro")
            }
            OutlinedButton(onClick = { pdfPicker.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                Text("Convertir un PDF de tablature")
            }
            if (hasTabs) TextButton(onClick = { confirmRemove = true }) { Text("Supprimer la tablature") }
        }
    }
    if (pdf != null) PdfConversionDialog(pdf, replacesExisting = hasTabs, actions = pdfActions)
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Supprimer la tablature ?") },
            text = { Text("Le fichier Guitar Pro sera supprimé du dossier « 4 Tablatures ». Votre fichier d'origine n'est pas touché.") },
            confirmButton = { TextButton(onClick = { confirmRemove = false; onRemove() }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Annuler") } },
        )
    }
}
