package com.studiotab.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studiotab.app.player.PlayerPhase
import com.studiotab.app.player.PlayerState
import com.studiotab.app.tabs.InstrumentTab
import com.studiotab.app.tabs.TabManager
import com.studiotab.app.tabs.TabsUi
import com.studiotab.engine.AsciiTab
import com.studiotab.engine.Instrument
import com.studiotab.engine.Sensitivity
import com.studiotab.engine.TabScore
import com.studiotab.engine.Tunings
import java.util.Locale
import kotlin.math.floor

class TabsActions(
    val onBack: () -> Unit,
    val onTranscribe: (Instrument) -> Unit,
    val onCancel: () -> Unit,
    val onTuning: (Instrument, String) -> Unit,
    val onSensitivity: (Instrument, Sensitivity) -> Unit,
    val onScaleTempo: (Double) -> Unit,
    val onOctave: (Instrument, Int) -> Unit,
    val onSetTempo: (Double) -> Unit,
    val onRecomputeTempo: (Instrument) -> Unit,
    val onNudgeTempo: (Double) -> Unit,
    val onShiftDownbeat: (Int) -> Unit,
    val onLoadPlayer: () -> Unit,
    val onTogglePlay: () -> Unit,
    val onSeekMs: (Long) -> Unit,
)

/** Ce que fait la transcription en ce moment pour le morceau affiché. */
data class TabJobUi(
    val running: TabManager.Status.Running?,
    val queued: Set<Instrument>,
    val error: String?,
)

private fun bpmText(bpm: Double) = String.format(Locale.FRANCE, "%.1f", bpm)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabScreen(
    ui: TabsUi?,
    job: TabJobUi,
    player: PlayerState,
    snackbar: SnackbarHostState,
    actions: TabsActions,
) {
    var selected by rememberSaveable { mutableStateOf(Instrument.BASS.key) }
    val instrument = Instrument.entries.first { it.key == selected }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val shown = ui?.tabs?.firstOrNull { it.instrument == instrument }
    if (fullscreen && ui != null && shown?.score != null) {
        FullscreenTab(ui, shown, player, actions, onExit = { fullscreen = false })
        return
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tablatures", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    "Première version générée automatiquement : elle contient des erreurs, surtout pour la guitare. " +
                        "Ouvrez les fichiers .musicxml dans MuseScore ou TuxGuitar pour la corriger.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in Instrument.entries) {
                    FilterChip(selected = i == instrument, onClick = { selected = i.key }, label = { Text(i.label) })
                }
            }
            val tab = ui?.tabs?.firstOrNull { it.instrument == instrument }
            when {
                ui == null || ui.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Chargement…") }
                tab?.score == null -> NotTranscribed(instrument, job, actions)
                else -> TranscribedView(ui, tab, job, player, actions, onFullscreen = { fullscreen = true })
            }
        }
    }
}

@Composable
private fun NotTranscribed(instrument: Instrument, job: TabJobUi, actions: TabsActions) {
    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val running = job.running?.takeIf { it.instrument == instrument }
        when {
            running != null -> JobProgress(running, actions)
            instrument in job.queued -> Text("En attente…")
            else -> {
                Text(
                    "Cette piste n'a pas encore été transcrite. Le calcul se fait sur le téléphone et prend en général " +
                        "moins d'une minute, avec une notification de progression.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { actions.onTranscribe(instrument) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (instrument == Instrument.BASS) "Transcrire la basse" else "Transcrire la guitare")
                }
            }
        }
        job.error?.let { Text("Échec : $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun JobProgress(running: TabManager.Status.Running, actions: TabsActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${running.stage.label} — ${(running.fraction * 100).toInt()} %", style = MaterialTheme.typography.titleSmall)
            LinearProgressIndicator(progress = { running.fraction }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = actions.onCancel) { Text("Annuler") }
        }
    }
}

@Composable
private fun TranscribedView(
    ui: TabsUi, tab: InstrumentTab, job: TabJobUi, player: PlayerState, actions: TabsActions, onFullscreen: () -> Unit,
) {
    val score = tab.score!!
    val synced = player.base == ui.base && player.phase == PlayerPhase.READY
    val seconds = player.positionMs / 1000.0
    val position = if (synced) positionIn(score, seconds) else null

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Settings(ui, tab, actions)
            PlayerRow(ui.base, player, synced, actions)
            OutlinedButton(onClick = onFullscreen, modifier = Modifier.fillMaxWidth()) { Text("Plein écran") }
            job.running?.takeIf { it.instrument == tab.instrument }?.let { JobProgress(it, actions) }
            job.error?.let { Text("Échec : $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            ui.saveMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Measures(score, position, synced, actions)
    }
}

@Composable
private fun Settings(ui: TabsUi, tab: InstrumentTab, actions: TabsActions) {
    var menu by remember { mutableStateOf(false) }
    val tuning = tab.tuning
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Accordage", style = MaterialTheme.typography.labelLarge)
            Box {
                OutlinedButton(onClick = { menu = true }) { Text(tuning.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    for (t in Tunings.forInstrument(tab.instrument)) {
                        DropdownMenuItem(text = { Text(t.label) }, onClick = { menu = false; actions.onTuning(tab.instrument, t.id) })
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Notes", style = MaterialTheme.typography.labelLarge)
            for (s in Sensitivity.entries) {
                FilterChip(
                    selected = tab.sensitivity == s,
                    onClick = { actions.onSensitivity(tab.instrument, s) },
                    label = { Text(s.label, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Octave", style = MaterialTheme.typography.labelLarge)
            OutlinedButton(onClick = { actions.onOctave(tab.instrument, -1) }, enabled = tab.octave > -1) { Text("Plus grave") }
            OutlinedButton(onClick = { actions.onOctave(tab.instrument, 1) }, enabled = tab.octave < 1) { Text("Plus aiguë") }
            if (tab.octave != 0) Text(if (tab.octave > 0) "+1" else "−1", style = MaterialTheme.typography.labelLarge)
        }
        var askTempo by remember { mutableStateOf(false) }
        ui.tempo?.let { tempo ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("♩ = ${bpmText(tempo.bpm)}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 4.dp))
                TextButton(onClick = { actions.onScaleTempo(0.5) }) { Text("÷2") }
                TextButton(onClick = { actions.onNudgeTempo(-0.5) }) { Text("−0,5") }
                TextButton(onClick = { actions.onNudgeTempo(0.5) }) { Text("+0,5") }
                TextButton(onClick = { actions.onScaleTempo(2.0) }) { Text("×2") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { actions.onShiftDownbeat(1) }) { Text("Décaler le « 1 »") }
                TextButton(onClick = { askTempo = true }) { Text("Saisir le tempo") }
                TextButton(onClick = { actions.onRecomputeTempo(tab.instrument) }) { Text("Recalculer") }
            }
            Text(
                "Tempo : ${tempo.source}. Mesures en 4/4, tempo constant : si les barres tombent mal, ajustez ci-dessus.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (askTempo) {
            var text by remember { mutableStateOf("") }
            val value = text.replace(',', '.').toDoubleOrNull()
            AlertDialog(
                onDismissRequest = { askTempo = false },
                title = { Text("Tempo (BPM)") },
                text = {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, singleLine = true,
                        label = { Text("Par exemple 93") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                },
                confirmButton = {
                    TextButton(enabled = value != null && value in 40.0..300.0, onClick = { askTempo = false; actions.onSetTempo(value!!) }) { Text("OK") }
                },
                dismissButton = { TextButton(onClick = { askTempo = false }) { Text("Annuler") } },
            )
        }
        if (tab.score != null && tab.score.adjustedCount > 0) {
            Text(
                "${tab.score.adjustedCount} note(s) jouées hors de la tessiture de l'instrument ont été transposées d'une octave.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlayerRow(base: String, player: PlayerState, synced: Boolean, actions: TabsActions) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            synced -> {
                Button(onClick = actions.onTogglePlay) { Text(if (player.playing) "Pause" else "Lecture") }
                Text("Le défilement suit le lecteur. Touchez une mesure pour y aller.", style = MaterialTheme.typography.bodySmall)
            }
            player.base == base && player.phase == PlayerPhase.PREPARING ->
                Text("Préparation du lecteur… ${(player.progress * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
            else -> {
                OutlinedButton(onClick = actions.onLoadPlayer) { Text("Charger dans le lecteur") }
                Text("pour suivre la tablature en musique", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Mesure en cours (0 = première) et temps (0..15) dans cette mesure. */
private data class Playhead(val bar: Int, val step: Int)

private fun positionIn(score: TabScore, seconds: Double): Playhead? {
    val s = floor((seconds - score.originSeconds) / score.stepSeconds).toInt()
    if (s < 0) return null
    return Playhead(s / TabScore.STEPS_PER_BAR, s % TabScore.STEPS_PER_BAR)
}

@Composable
private fun Measures(score: TabScore, playhead: Playhead?, synced: Boolean, actions: TabsActions, maxFontSp: Float = 14f) {
    val names = remember(score) { score.tuning.stringNames() }
    val labelWidth = remember(names) { names.maxOf { it.length } }
    val lines = remember(score) { List(score.barCount) { AsciiTab.measureLines(score, it) } }
    val listState = rememberLazyListState()

    // Le défilement suit la mesure jouée : elle reste en haut de l'écran, avec la précédente au-dessus.
    val currentBar = playhead?.bar
    LaunchedEffect(currentBar, synced) {
        if (synced && currentBar != null && currentBar in lines.indices) listState.animateScrollToItem((currentBar - 1).coerceAtLeast(0))
    }

    // La taille de la police s'adapte à la largeur : une mesure entière (48 caractères + nom de corde + 2 barres) par ligne.
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val usable = with(density) { (maxWidth - 36.dp).toPx() }
    val chars = labelWidth + 2 + AsciiTab.CELL * TabScore.STEPS_PER_BAR
    val fontSp = with(density) { (usable / (chars * 0.62f)).toSp() }.value.coerceIn(8f, maxFontSp).sp
    val lineSp = (fontSp.value * 1.3f).sp
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(lines) { bar, rows ->
            val current = bar == currentBar
            val shape = RoundedCornerShape(8.dp)
            val background = if (current) Modifier.background(MaterialTheme.colorScheme.primaryContainer, shape) else Modifier
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(background)
                    .then(if (synced) Modifier.clickable { actions.onSeekMs((score.barStartSeconds(bar) * 1000).toLong().coerceAtLeast(0)) } else Modifier)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                Text("Mesure ${bar + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                playhead?.takeIf { it.bar == bar }?.let { head ->
                    // Repère « ▼ » au-dessus de la case jouée : nom de la corde + « | » + 3 caractères par double-croche.
                    Text(
                        " ".repeat(labelWidth + 1 + head.step * AsciiTab.CELL) + "▼",
                        fontFamily = FontFamily.Monospace, fontSize = fontSp, lineHeight = lineSp, softWrap = false,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                val text = buildString {
                    for (row in rows.indices) {
                        if (row > 0) append('\n')
                        append(names[names.size - 1 - row].padEnd(labelWidth)).append('|').append(rows[row]).append('|')
                    }
                }
                Text(text, fontFamily = FontFamily.Monospace, fontSize = fontSp, lineHeight = lineSp, softWrap = false)
            }
        }
    }
    }
}

/** Plein écran : barres du système masquées, écran maintenu allumé, tablature en grand avec les commandes essentielles. */
@Composable
private fun FullscreenTab(ui: TabsUi, tab: InstrumentTab, player: PlayerState, actions: TabsActions, onExit: () -> Unit) {
    val score = tab.score!!
    val synced = player.base == ui.base && player.phase == PlayerPhase.READY
    val position = if (synced) positionIn(score, player.positionMs / 1000.0) else null

    BackHandler(onBack = onExit)
    ImmersiveEffect()

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                synced -> Button(onClick = actions.onTogglePlay) { Text(if (player.playing) "Pause" else "Lecture") }
                player.base == ui.base && player.phase == PlayerPhase.PREPARING ->
                    Text("Préparation… ${(player.progress * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
                else -> OutlinedButton(onClick = actions.onLoadPlayer) { Text("Charger dans le lecteur") }
            }
            Text(
                "${tab.instrument.label} · ♩ = ${ui.tempo?.let { bpmText(it.bpm) } ?: "?"}",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedButton(onClick = onExit) { Text("Quitter") }
        }
        Measures(score, position, synced, actions, maxFontSp = 26f)
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Masque les barres du système (un balayage depuis le bord les fait réapparaître) et garde l'écran allumé. */
@Composable
private fun ImmersiveEffect() {
    val view = LocalView.current
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            view.keepScreenOn = false
        }
    }
}
