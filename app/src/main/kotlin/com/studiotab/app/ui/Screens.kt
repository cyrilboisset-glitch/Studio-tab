package com.studiotab.app.ui

import android.net.Uri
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.studiotab.app.data.inbox.InboxItem
import com.studiotab.app.data.settings.AppSettings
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
                "Tout se passe sur votre téléphone : aucune donnée audio n'en sort, et l'appli n'a pas accès à Internet.",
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
    snackbar: SnackbarHostState,
    onSong: (Song) -> Unit,
    onInbox: () -> Unit,
    onSettings: () -> Unit,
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
                    IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, contentDescription = "Actualiser") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, contentDescription = "Réglages") }
                },
            )
        },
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
                    items(songs, key = { it.baseName }) { song -> SongRow(song) { onSong(song) } }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongRow(song: Song, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(song.coverPath, Modifier.size(64.dp))
            Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val ready = song.hasStems || song.hasTabs
                    song.statusLabels.forEach { StatusPill(it, highlighted = ready) }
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
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onOpenFolder: (FolderKind) -> Unit,
    onRename: () -> Unit,
) {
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
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(song.coverPath, Modifier.size(120.dp))
                Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(song.title, style = MaterialTheme.typography.titleLarge)
                    Text(song.artist, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(song.sourceName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val ready = song.hasStems || song.hasTabs
                song.statusLabels.forEach { StatusPill(it, highlighted = ready) }
            }

            Text("Ouvrir le dossier", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { onOpenFolder(FolderKind.SOURCES) }, modifier = Modifier.weight(1f)) { Text("Source") }
                OutlinedButton(onClick = { onOpenFolder(FolderKind.STEMS) }, modifier = Modifier.weight(1f)) { Text("Pistes") }
                OutlinedButton(onClick = { onOpenFolder(FolderKind.TABS) }, modifier = Modifier.weight(1f)) { Text("Tablatures") }
            }

            Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
                Text("Séparer les pistes")
            }
            Text(
                "La séparation des pistes arrive à la phase 2.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onRename, modifier = Modifier.fillMaxWidth()) { Text("Renommer le morceau") }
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
    onRefresh: () -> Unit,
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
            SetupCards(settings, rootOk, onPickRoot, onChooseInboxFolders, onAudioPermissionResult, onNotificationsChange)
            BackgroundHelpCard()
            OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) { Text("Rechercher maintenant") }
            Text(
                "$songCount morceau(x) dans la bibliothèque. Studio Tab n'a aucune permission Internet : " +
                    "vos fichiers audio restent sur ce téléphone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

