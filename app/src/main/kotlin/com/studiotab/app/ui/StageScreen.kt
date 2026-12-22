package com.studiotab.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studiotab.app.player.PlayerPhase
import com.studiotab.app.player.PlayerState
import com.studiotab.app.profiles.SongSounds
import com.studiotab.engine.practice.Loops

class StageActions(
    val onExit: () -> Unit,
    val onTogglePlay: () -> Unit,
    val onRestart: () -> Unit,
    val onUseLoop: (com.studiotab.engine.practice.NamedLoop) -> Unit,
    val onClearLoop: () -> Unit,
    val onPreviousSong: () -> Unit,
    val onNextSong: () -> Unit,
    val onTab: () -> Unit,
    val onClearMessage: () -> Unit,
    val onReload: () -> Unit,
)

/** Mode scène : de très gros boutons, le strict nécessaire, et l'écran qui reste allumé. */
@Composable
fun StageScreen(
    state: PlayerState,
    sounds: SongSounds.Ui,
    list: NowPlayingList?,
    plugProReady: Boolean,
    hasTab: Boolean,
    snackbar: SnackbarHostState,
    actions: StageActions,
) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(state.message) {
        val text = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        actions.onClearMessage()
    }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = actions.onExit) { Text("Quitter la scène") }
                if (hasTab) TextButton(onClick = actions.onTab) { Text("Tablature") }
            }
            if (list != null) {
                Text("${list.name} · ${list.position} / ${list.size}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(state.title, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(state.artist, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            val slot = sounds.target
            Text(
                when {
                    slot != null -> "Preset $slot : ${sounds.picks[slot]?.item?.name.orEmpty()}" +
                        when {
                            !plugProReady -> " (Plug Pro non connecté)"
                            !sounds.autoSend -> " (envoi automatique coupé)"
                            else -> ""
                        }
                    plugProReady -> "Pas de preset pour ce morceau : le Plug Pro garde son son actuel."
                    else -> "Pas de preset pour ce morceau."
                },
                style = MaterialTheme.typography.titleMedium,
            )

            if (state.phase == PlayerPhase.IDLE) {
                Text("Le lecteur a été fermé (arrêt ou longue pause).", style = MaterialTheme.typography.titleLarge)
                Button(onClick = actions.onReload, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp)) { Text("Recharger le morceau", fontSize = 22.sp) }
            } else if (state.phase != PlayerPhase.READY) {
                if (state.phase == PlayerPhase.ERROR) {
                    Text("Lecture impossible : ${state.message.orEmpty()}", color = MaterialTheme.colorScheme.error)
                } else {
                    Text(state.waitNote ?: "Préparation des pistes…", style = MaterialTheme.typography.titleLarge)
                    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                }
            } else {
                LinearProgressIndicator(
                    progress = { (state.positionMs.toFloat() / state.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatClock(state.positionMs), style = MaterialTheme.typography.titleLarge)
                    Text(formatClock(state.durationMs), style = MaterialTheme.typography.titleLarge)
                }
                if (state.countBeat > 0) {
                    Text("${state.countBeat}", fontSize = 96.sp, color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                Button(onClick = actions.onTogglePlay, modifier = Modifier.fillMaxWidth().height(140.dp)) {
                    Text(if (state.playing) "PAUSE" else "LECTURE", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                }
                FilledTonalButton(onClick = actions.onRestart, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)) {
                    Text(if (state.loopEndMs != null) "Début de la boucle" else "Début du morceau", fontSize = 22.sp)
                }
                val current = Loops.indexOf(state.loops, state.loopStartMs, state.loopEndMs)
                if (state.loops.isNotEmpty() || state.loopEndMs != null) {
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        state.loops.forEachIndexed { i, loop ->
                            if (i == current) {
                                Button(onClick = { actions.onUseLoop(loop) }, modifier = Modifier.heightIn(min = 64.dp)) { Text(loop.name, fontSize = 20.sp) }
                            } else {
                                OutlinedButton(onClick = { actions.onUseLoop(loop) }, modifier = Modifier.heightIn(min = 64.dp)) { Text(loop.name, fontSize = 20.sp) }
                            }
                        }
                        if (state.loopEndMs != null) {
                            OutlinedButton(onClick = actions.onClearLoop, modifier = Modifier.heightIn(min = 64.dp)) { Text("Sans boucle", fontSize = 20.sp) }
                        }
                    }
                }
            }
            if (list != null) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick = actions.onPreviousSong, enabled = list.hasPrevious, modifier = Modifier.weight(1f).heightIn(min = 80.dp)) {
                        Text("◀ Précédent", fontSize = 20.sp)
                    }
                    FilledTonalButton(onClick = actions.onNextSong, enabled = list.hasNext, modifier = Modifier.weight(1f).heightIn(min = 80.dp)) {
                        Text("Suivant ▶", fontSize = 20.sp)
                    }
                }
            }
        }
    }
}
