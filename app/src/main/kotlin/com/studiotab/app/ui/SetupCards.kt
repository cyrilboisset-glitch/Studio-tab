package com.studiotab.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.studiotab.app.data.Permissions
import com.studiotab.app.data.settings.AppSettings
import com.studiotab.app.data.storage.StorageRepository

@Composable
private fun SetupCard(title: String, content: @Composable () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Les 3 réglages de départ, réutilisés par l'écran de première utilisation et par les réglages. */
@Composable
fun SetupCards(
    settings: AppSettings,
    rootOk: Boolean,
    onPickRoot: (Uri) -> Unit,
    onChooseInboxFolders: () -> Unit,
    onAudioPermissionResult: () -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var audioOk by remember { mutableStateOf(Permissions.hasAudio(context)) }
    var notifOk by remember { mutableStateOf(Permissions.hasNotifications(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        audioOk = Permissions.hasAudio(context)
        notifOk = Permissions.hasNotifications(context)
    }

    val rootLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onPickRoot(uri)
    }
    val audioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        audioOk = granted
        onAudioPermissionResult()
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifOk = granted
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SetupCard("1. Emplacement des backing tracks") {
            if (rootOk) {
                Text(StorageRepository.prettyPath(settings.rootTree), style = MaterialTheme.typography.bodyLarge)
                Hint("Contient : 1 Sources, 2 Pistes, 3 Backing tracks, 4 Tablatures.")
                OutlinedButton(onClick = { rootLauncher.launch(null) }) { Text("Changer d'emplacement") }
            } else {
                Hint(
                    "Choisissez le dossier où l'appli créera « Backing Tracks » (par exemple Documents ou Musique). " +
                        "Android interdit de choisir la racine du stockage ou « Téléchargements » lui-même : " +
                        "prenez un autre dossier, ou créez-en un.",
                )
                Button(onClick = { rootLauncher.launch(null) }) { Text("Choisir un dossier") }
            }
        }

        SetupCard("2. Dossier de récupération (facultatif)") {
            Hint(
                "L'appli repère les nouveaux fichiers audio (MP3, FLAC, M4A, WAV, OGG…) apparus dans les dossiers " +
                    "choisis, par exemple Téléchargements, et vous propose de les importer.",
            )
            if (!audioOk) {
                Button(onClick = { audioLauncher.launch(android.Manifest.permission.READ_MEDIA_AUDIO) }) {
                    Text("Autoriser l'accès aux fichiers audio")
                }
            } else {
                if (settings.inboxFolders.isEmpty()) {
                    Hint("Aucun dossier surveillé pour le moment.")
                } else {
                    Text(settings.inboxFolders.sorted().joinToString("\n"), style = MaterialTheme.typography.bodyLarge)
                }
                OutlinedButton(onClick = onChooseInboxFolders) { Text("Choisir les dossiers à surveiller") }
            }
        }

        SetupCard("3. Notifications") {
            if (!notifOk) {
                Hint("Pour être prévenu quand un nouveau fichier est détecté, même appli fermée.")
                Button(onClick = { notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text("Autoriser les notifications")
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Prévenir pour les nouveaux fichiers", modifier = Modifier.weight(1f))
                    Switch(checked = settings.notifications, onCheckedChange = onNotificationsChange)
                }
            }
        }
    }
}

/** Aide pour que la détection en arrière-plan survive aux économies de batterie de Xiaomi (HyperOS). */
@Composable
fun BackgroundHelpCard() {
    val context = LocalContext.current
    SetupCard("Détection en arrière-plan") {
        Hint(
            "Les notifications arrivent appli fermée, sous réserve que le téléphone ne la mette pas en sommeil. " +
                "Sur Xiaomi : Paramètres › Applications › Studio Tab › Économie d'énergie › « Aucune restriction », " +
                "et activez « Démarrage automatique ».",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }) { Text("Batterie") }
            OutlinedButton(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
                )
            }) { Text("Infos de l'appli") }
        }
    }
}
