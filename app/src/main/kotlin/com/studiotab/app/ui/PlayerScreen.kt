package com.studiotab.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.studiotab.app.player.ExportState
import com.studiotab.app.player.PlayerPhase
import com.studiotab.app.player.PlayerState
import com.studiotab.app.studio.StudioUi
import java.util.Locale

/** Actions du lecteur, regroupées pour ne pas allonger les signatures. */
class PlayerActions(
    val onBack: () -> Unit,
    val onRetry: () -> Unit,
    val onTogglePlay: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onSkip: (Long) -> Unit,
    val onSpeed: (Float) -> Unit,
    val onLoopStart: () -> Unit,
    val onLoopEnd: () -> Unit,
    val onLoopClear: () -> Unit,
    val onVolume: (Int, Float) -> Unit,
    val onMute: (Int) -> Unit,
    val onSolo: (Int) -> Unit,
    val onExport: () -> Unit,
    val onDismissExport: () -> Unit,
    val onClearMessage: () -> Unit,
    val onCountIn: (Boolean) -> Unit,
    val onNudgeBpm: (Double) -> Unit,
    val onScaleBpm: (Double) -> Unit,
    val onTapTempo: () -> Unit,
    val onDetectTempo: () -> Unit,
)

fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: PlayerState,
    studio: StudioUi,
    sounds: com.studiotab.app.profiles.SongSounds.Ui,
    snackbar: SnackbarHostState,
    actions: PlayerActions,
    studioActions: StudioActions,
    soundActions: SoundActions,
) {
    LaunchedEffect(state.message) {
        val text = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        actions.onClearMessage()
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.title.ifBlank { "Lecteur" }, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (state.phase) {
                PlayerPhase.IDLE, PlayerPhase.PREPARING -> {
                    Text(state.waitNote ?: "Préparation des pistes…", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Les 6 pistes sont décodées une seule fois et gardées sur le téléphone : les ouvertures suivantes sont immédiates. " +
                            "La préparation continue en arrière-plan : vous pouvez revenir en arrière et utiliser d'autres morceaux.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PlayerPhase.ERROR -> {
                    Text("Lecture impossible", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                    Text(state.message ?: "Erreur inconnue.", color = MaterialTheme.colorScheme.error)
                    Button(onClick = actions.onRetry, modifier = Modifier.fillMaxWidth()) { Text("Réessayer") }
                }
                PlayerPhase.READY -> Ready(state, studio, sounds, actions, studioActions, soundActions)
            }
        }
    }
}

@Composable
private fun Ready(
    state: PlayerState,
    studio: StudioUi,
    sounds: com.studiotab.app.profiles.SongSounds.Ui,
    actions: PlayerActions,
    studioActions: StudioActions,
    soundActions: SoundActions,
) {
    // Position pendant que le doigt déplace le curseur : on n'envoie le saut qu'au relâchement.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val shown = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Slider(
                value = shown,
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { actions.onSeek((it * duration).toLong()) }
                    dragging = null
                },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatClock((shown * duration).toLong()), style = MaterialTheme.typography.bodyMedium)
                Text(formatClock(state.durationMs), style = MaterialTheme.typography.bodyMedium)
            }
            if (state.countBeat > 0) {
                Text(
                    "Compte à rebours : ${state.countBeat}",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { actions.onSkip(-10_000) }, modifier = Modifier.weight(1f)) { Text("−10 s") }
                Button(onClick = actions.onTogglePlay, modifier = Modifier.weight(2f)) {
                    Text(if (state.playing) "Pause" else "Lecture")
                }
                OutlinedButton(onClick = { actions.onSkip(10_000) }, modifier = Modifier.weight(1f)) { Text("+10 s") }
            }
        }
    }

    CountInCard(state, actions)

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Vitesse : ${(state.speed * 100).toInt()} %", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = state.speed,
                onValueChange = { actions.onSpeed((Math.round(it * 20f) / 20f)) },
                valueRange = 0.5f..1.25f,
                steps = 14,
            )
            Text(
                "La hauteur des notes ne change pas. En dessous de 100 %, le son est un peu moins net, surtout sur la batterie.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.speed != 1f) TextButton(onClick = { actions.onSpeed(1f) }) { Text("Revenir à 100 %") }
        }
    }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Boucle A-B", style = MaterialTheme.typography.titleMedium)
            val a = state.loopStartMs
            val b = state.loopEndMs
            Text(
                when {
                    a != null && b != null -> "En boucle : ${formatClock(a)} → ${formatClock(b)}"
                    a != null -> "Point A : ${formatClock(a)}. Appuyez sur B à la fin du passage."
                    else -> "Appuyez sur A au début du passage à répéter, puis sur B à la fin."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = actions.onLoopStart, modifier = Modifier.weight(1f)) { Text("A ici") }
                OutlinedButton(onClick = actions.onLoopEnd, modifier = Modifier.weight(1f)) { Text("B ici") }
                OutlinedButton(onClick = actions.onLoopClear, enabled = a != null || b != null, modifier = Modifier.weight(1f)) {
                    Text("Effacer")
                }
            }
        }
    }

    SongSoundsCard(sounds, soundActions, showTarget = true)

    StudioCard(studio, studioActions)

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Pistes", style = MaterialTheme.typography.titleMedium)
            Text(
                "M coupe une piste (pour un backing track, coupez celle que vous jouez). S isole une piste.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.tracks.forEachIndexed { i, t ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.name.replaceFirstChar { it.uppercase() }, modifier = Modifier.width(76.dp), style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = t.volume,
                        onValueChange = { actions.onVolume(i, it) },
                        valueRange = 0f..1.5f,
                        modifier = Modifier.weight(1f),
                    )
                    FilterChip(selected = t.muted, onClick = { actions.onMute(i) }, label = { Text("M") })
                    Text(" ")
                    FilterChip(selected = t.solo, onClick = { actions.onSolo(i) }, label = { Text("S") })
                }
            }
        }
    }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Exporter le mix", style = MaterialTheme.typography.titleMedium)
            when (val e = state.export) {
                ExportState.Idle -> Unit
                is ExportState.Running -> {
                    LinearProgressIndicator(progress = { e.fraction }, modifier = Modifier.fillMaxWidth())
                    Text("Export en cours… ${(e.fraction * 100).toInt()} %")
                }
                is ExportState.Done -> {
                    Text("Enregistré dans « 3 Backing tracks » : ${e.fileName}")
                    TextButton(onClick = actions.onDismissExport) { Text("OK") }
                }
                is ExportState.Failed -> {
                    Text("Export impossible : ${e.message}", color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = actions.onDismissExport) { Text("OK") }
                }
            }
            Button(
                onClick = actions.onExport,
                enabled = state.export !is ExportState.Running,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Exporter le mix actuel") }
            Text(
                "Le fichier reprend les volumes, pistes coupées et solos actuels, à vitesse normale, et s'appelle par exemple " +
                    "« Artiste - Titre - sans basse.m4a ». Format M4A (AAC 256 kb/s) : Android n'a pas d'encodeur MP3.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CountInCard(state: PlayerState, actions: PlayerActions) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { actions.onCountIn(!state.countInEnabled) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = state.countInEnabled, onCheckedChange = actions.onCountIn)
                Column(Modifier.weight(1f)) {
                    Text("Compte à rebours de 4 temps", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "À cocher si le morceau commence par l'instrument que vous avez retiré : 4 clics au tempo du morceau, " +
                            "puis la musique démarre. Joué seulement quand on lance la lecture depuis le début.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.countInEnabled) {
                val bpm = state.bpm
                Text(
                    when {
                        state.tempoBusy -> "Détection du tempo…"
                        bpm == null -> "Tempo inconnu."
                        else -> "Tempo : ${formatBpm(bpm)} battements par minute" +
                            if (state.speed != 1f) " (joué à ${formatBpm(bpm * state.speed)} à ${(state.speed * 100).toInt()} %)" else ""
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (bpm != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { actions.onNudgeBpm(-1.0) }, modifier = Modifier.weight(1f)) { Text("−1") }
                        OutlinedButton(onClick = { actions.onNudgeBpm(1.0) }, modifier = Modifier.weight(1f)) { Text("+1") }
                        OutlinedButton(onClick = { actions.onScaleBpm(0.5) }, modifier = Modifier.weight(1f)) { Text("÷ 2") }
                        OutlinedButton(onClick = { actions.onScaleBpm(2.0) }, modifier = Modifier.weight(1f)) { Text("× 2") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = actions.onTapTempo, modifier = Modifier.weight(1f)) { Text("Taper le tempo") }
                    OutlinedButton(onClick = actions.onDetectTempo, enabled = !state.tempoBusy, modifier = Modifier.weight(1f)) {
                        Text("Détecter à nouveau")
                    }
                }
                Text(
                    "Le tempo est estimé sur la batterie et la basse ; il se trompe parfois d'un facteur 2 (utilisez ÷ 2 ou × 2). " +
                        "Pour le saisir à la main, tapez au moins 3 fois en suivant la musique. Il est mémorisé pour ce morceau.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatBpm(bpm: Double): String = String.format(Locale.FRANCE, "%.1f", bpm).removeSuffix(",0")
