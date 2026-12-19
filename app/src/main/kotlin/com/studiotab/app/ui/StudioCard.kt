package com.studiotab.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.studiotab.app.studio.StudioUi
import com.studiotab.engine.ChannelMode

class StudioActions(
    val onRecord: () -> Unit,
    val onStop: () -> Unit,
    val onChannel: (ChannelMode) -> Unit,
    val onNudge: (String, Int) -> Unit,
    val onAmp: (String, Boolean) -> Unit,
    val onDelete: (String) -> Unit,
    val onDismissMessage: () -> Unit,
    val onRefreshInput: () -> Unit,
)

/** Mini studio : enregistrer sa guitare ou sa basse sur le morceau, puis régler et réécouter la prise. */
@Composable
fun StudioCard(ui: StudioUi, actions: StudioActions) {
    val context = LocalContext.current
    val view = LocalView.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) actions.onRecord()
    }
    LaunchedEffect(Unit) { actions.onRefreshInput() }
    // L'enregistrement ne survit pas à l'écran éteint ou à l'appli en arrière-plan (Android coupe le micro) : on l'arrête proprement.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (ui.recording) actions.onStop() }
    DisposableEffect(ui.recording) {
        view.keepScreenOn = ui.recording
        onDispose { view.keepScreenOn = false }
    }
    var toDelete by remember { mutableStateOf<String?>(null) }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Studio : m'enregistrer sur le morceau", style = MaterialTheme.typography.titleMedium)
            Text("Entrée : ${ui.input.ifBlank { "…" }}", style = MaterialTheme.typography.bodyMedium)
            if (!ui.usbInput) {
                Text(
                    "Aucune interface USB détectée : le micro du téléphone captera aussi le son du casque. " +
                        "Branchez l'interface (Scarlett, Plug Pro…) puis revenez ici.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text("Canal à garder", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ChannelMode.AUTO to "Auto",
                    ChannelMode.LEFT to "Entrée 1",
                    ChannelMode.RIGHT to "Entrée 2",
                    ChannelMode.BOTH to "Les deux",
                ).forEach { (mode, label) ->
                    FilterChip(selected = ui.channelMode == mode, onClick = { actions.onChannel(mode) }, label = { Text(label) }, enabled = !ui.recording)
                }
            }
            Text(
                "Interface à deux entrées (Scarlett Solo : entrée 1 = micro XLR, entrée 2 = jack instrument) : « Auto » garde celle où il y a du signal.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (ui.recording) {
                Text("Enregistrement : ${formatClock(ui.elapsedMs)}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                LinearProgressIndicator(progress = { ui.peak.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                if (ui.clipped) {
                    Text(
                        "Ça sature : baissez le gain de l'interface, puis refaites la prise.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Button(
                    onClick = actions.onStop,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("■ Arrêter la prise") }
            } else {
                Button(
                    onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) actions.onRecord()
                        else permission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    enabled = ui.ready && ui.busy == null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("● Enregistrer une prise") }
            }
            ui.busy?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            ui.message?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = actions.onDismissMessage) { Text("OK") }
            }
            Text(
                "La prise démarre avec le morceau (après le compte à rebours s'il est activé) et s'arrête à la pause ou à la fin. " +
                    "Vitesse 100 % et pas de boucle A-B. Pour vous entendre sans retard pendant que vous jouez, utilisez le « Direct Monitor » " +
                    "de l'interface (ou l'ampli du Plug Pro) : l'enregistrement, lui, est le son brut de l'instrument.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            ui.takes.forEach { t ->
                Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${t.name} · ${formatClock(t.seconds * 1000L)}", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { toDelete = t.id }, enabled = !ui.recording) { Text("Supprimer") }
                    }
                    Text("Décalage : ${t.compensationMs} ms (avance la prise)", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(-10, -1, 1, 10).forEach { d ->
                            OutlinedButton(onClick = { actions.onNudge(t.id, d) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
                                Text(if (d > 0) "+$d" else "$d")
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Switch(checked = t.amp, onCheckedChange = { actions.onAmp(t.id, it) }, enabled = !t.rendering)
                        Text(if (t.rendering) "Calcul de l'ampli…" else "Passer par l'ampli de l'appli", modifier = Modifier.weight(1f))
                    }
                }
            }
            if (ui.takes.isNotEmpty()) {
                Text(
                    "Chaque prise a son curseur, M et S dans « Pistes » ci-dessous. Si elle sonne en retard sur la musique, augmentez le décalage " +
                        "(le réglage est repris pour les prochaines prises). « Ampli de l'appli » utilise le preset du simulateur ; la prise d'origine " +
                        "reste intacte. L'export du mix inclut les prises audibles.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    toDelete?.let { id ->
        val name = ui.takes.firstOrNull { it.id == id }?.name ?: "cette prise"
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Supprimer $name ?") },
            text = { Text("La prise est effacée du téléphone. Cette action est définitive.") },
            confirmButton = { TextButton(onClick = { actions.onDelete(id); toDelete = null }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Annuler") } },
        )
    }
}
