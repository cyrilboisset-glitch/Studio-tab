package com.studiotab.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.studiotab.app.cast.TvDisplay
import com.studiotab.app.domain.TabSync
import com.studiotab.app.player.PlayerPhase
import com.studiotab.app.player.PlayerState
import com.studiotab.app.tabs.TabPhase
import com.studiotab.app.tabs.TabState
import com.studiotab.engine.gp.GpSong
import com.studiotab.engine.gp.GpTimeline
import com.studiotab.engine.gp.GpTrack
import com.studiotab.engine.gp.MeasureText
import com.studiotab.engine.gp.TabLayout
import java.util.Locale
import kotlin.math.roundToLong

class TabActions(
    val onBack: () -> Unit,
    val onTogglePlay: () -> Unit,
    val onLoadPlayer: () -> Unit,
    val onSeekMs: (Long) -> Unit,
    val onTrack: (Int) -> Unit,
    val onOffset: (Long) -> Unit,
    val onNudgeOffset: (Long) -> Unit,
    val onScale: (Double) -> Unit,
    val onResetSync: () -> Unit,
    val onDetectTempo: () -> Unit,
    val onClearPlayerMessage: () -> Unit,
    val onToggleTv: (Boolean) -> Unit,
    val onCastSettings: () -> Unit,
)

/** Ce que l'écran sait de la télé et de la sortie du son. */
data class TvUi(
    val displays: List<TvDisplay> = emptyList(),
    val enabled: Boolean = false,
    /** Sortie du son en clair, par exemple « Plug Pro (USB) ». */
    val audioRoute: String = "",
    /** Une télé est connectée et le son n'est pas verrouillé ailleurs : elle pourrait le recevoir. */
    val tvAudioRisk: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabScreen(tab: TabState, player: PlayerState, tv: TvUi, snackbar: SnackbarHostState, actions: TabActions) {
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    // Les erreurs du lecteur (par exemple : pistes pas encore séparées) s'affichent ici aussi.
    LaunchedEffect(player.message, player.base == tab.base) {
        val text = player.message
        if (text != null && player.base == tab.base) {
            snackbar.showSnackbar(text)
            actions.onClearPlayerMessage()
        }
    }
    val song = tab.song
    if (fullscreen && tab.phase == TabPhase.READY && song != null) {
        FullscreenTab(tab, song, player, actions, onExit = { fullscreen = false })
        return
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(song?.title?.takeIf { it.isNotBlank() } ?: "Tablature", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (tab.phase) {
                TabPhase.LOADING -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Lecture de la tablature…")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                TabPhase.NONE -> Text(
                    "Aucune tablature Guitar Pro pour ce morceau. Importez-en une depuis la fiche du morceau.",
                    modifier = Modifier.padding(16.dp),
                )
                TabPhase.ERROR -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tablature illisible", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                    Text(tab.error ?: "Erreur inconnue.", color = MaterialTheme.colorScheme.error)
                }
                TabPhase.READY -> if (song != null) Ready(tab, song, player, tv, actions, onFullscreen = { fullscreen = true })
            }
        }
    }
}

@Composable
private fun ColumnScope.Ready(tab: TabState, song: GpSong, player: PlayerState, tv: TvUi, actions: TabActions, onFullscreen: () -> Unit) {
    val synced = player.base == tab.base && player.phase == PlayerPhase.READY
    var showSync by rememberSaveable { mutableStateOf(false) }
    var showTv by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            PlayControl(tab, player, synced, actions, Modifier.weight(1f))
            OutlinedButton(onClick = onFullscreen) { Text("Plein écran") }
        }
        TrackChips(song, tab, actions)
        Text(
            "${song.artist.ifBlank { "?" }} · ♩ = ${song.tempo} · fichier ${tab.fileName ?: ""}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { showSync = !showSync }) { Text(if (showSync) "Masquer le calage" else "Caler sur la musique…") }
            TextButton(onClick = { showTv = !showTv }) {
                Text(if (showTv) "Masquer la télé" else if (tv.enabled) "Télé : activée" else "Afficher sur la télé…")
            }
        }
        if (showSync) SyncPanel(tab, song, player, synced, actions)
        if (showTv) TvPanel(tv, actions)
    }
    Measures(tab, song, player, synced, actions.onSeekMs, maxFontSp = 18f, targetChars = TARGET_CHARS, modifier = Modifier.weight(1f))
    Text(
        "Tablature importée d'un fichier Guitar Pro : elle suit la partition, pas forcément l'enregistrement. " +
            "Calez-la avec « Caler sur la musique ».",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun PlayControl(tab: TabState, player: PlayerState, synced: Boolean, actions: TabActions, modifier: Modifier) {
    val sameSong = player.base == tab.base
    when {
        synced -> Button(onClick = actions.onTogglePlay, modifier = modifier) { Text(if (player.playing) "Pause" else "Lecture") }
        sameSong && player.phase == PlayerPhase.PREPARING ->
            Text("Préparation des pistes… ${(player.progress * 100).toInt()} %", modifier = modifier, style = MaterialTheme.typography.bodyMedium)
        else -> OutlinedButton(onClick = actions.onLoadPlayer, modifier = modifier) { Text("Charger dans le lecteur") }
    }
}

@Composable
private fun TrackChips(song: GpSong, tab: TabState, actions: TabActions) {
    val playable = song.tracks.indices.filter { !song.tracks[it].percussion }
    if (playable.size <= 1) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in playable) {
            FilterChip(
                selected = tab.trackIndex == i,
                onClick = { actions.onTrack(i) },
                label = { Text(song.tracks[i].name.ifBlank { "Piste ${i + 1}" }, maxLines = 1) },
            )
        }
    }
}

// ───────────────────────── Calage ─────────────────────────

private fun seconds(ms: Long): String = String.format(Locale.FRANCE, "%+.2f s", ms / 1000.0)

@Composable
private fun SyncPanel(tab: TabState, song: GpSong, player: PlayerState, synced: Boolean, actions: TabActions) {
    val timeline = remember(song) { GpTimeline(song) }
    var measureNumber by rememberSaveable { mutableIntStateOf(1) }
    val sync = tab.sync
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Décalage : ${seconds(sync.offsetMs)}", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                for ((label, delta) in listOf("−1 s" to -1000L, "−0,1 s" to -100L, "+0,1 s" to 100L, "+1 s" to 1000L)) {
                    OutlinedButton(onClick = { actions.onNudgeOffset(delta) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(label, maxLines = 1) }
                }
            }
            Text("Caler sur un passage : lancez la musique, mettez en pause pile au début d'une mesure, puis appuyez.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { if (measureNumber > 1) measureNumber-- }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("−") }
                Text("Mesure $measureNumber", modifier = Modifier.padding(horizontal = 4.dp))
                OutlinedButton(onClick = { if (measureNumber < song.headers.size) measureNumber++ }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("+") }
                Button(
                    onClick = {
                        val start = timeline.startMsOfMeasure(measureNumber - 1)
                        if (start != null) actions.onOffset(player.positionMs - (start / sync.scale).roundToLong())
                    },
                    enabled = synced,
                    modifier = Modifier.weight(1f),
                ) { Text("Elle commence ici", maxLines = 1) }
            }

            Text("Vitesse de la partition : ${String.format(Locale.FRANCE, "%.1f", sync.scale * 100)} %", style = MaterialTheme.typography.titleSmall)
            Text(
                "Si la tablature prend de l'avance ou du retard peu à peu, le tempo écrit dans le fichier diffère de celui du morceau.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                for ((label, factor) in listOf("−1 %" to 0.99, "−0,1 %" to 0.999, "+0,1 %" to 1.001, "+1 %" to 1.01)) {
                    OutlinedButton(onClick = { actions.onScale(sync.scale * factor) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(label, maxLines = 1) }
                }
            }
            val songBpm = player.bpm.takeIf { player.base == tab.base }
            if (songBpm != null) {
                Button(
                    onClick = { actions.onScale(songBpm / song.tempo) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Utiliser le tempo du morceau (${formatBpmShort(songBpm)} au lieu de ${song.tempo})", maxLines = 2) }
            } else {
                OutlinedButton(onClick = actions.onDetectTempo, enabled = synced && !player.tempoBusy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (player.tempoBusy) "Détection du tempo…" else "Détecter le tempo du morceau")
                }
            }
            TextButton(onClick = actions.onResetSync) { Text("Réinitialiser le calage") }
        }
    }
}

private fun formatBpmShort(bpm: Double): String = String.format(Locale.FRANCE, "%.1f", bpm).removeSuffix(",0")

// ───────────────────────── Affichage de la tablature ─────────────────────────

private class RowLayout(val measures: List<Int>, val texts: List<MeasureText>)

private const val TARGET_CHARS = 52

@Composable
private fun Measures(
    tab: TabState,
    song: GpSong,
    player: PlayerState,
    synced: Boolean,
    onSeekMs: ((Long) -> Unit)?,
    maxFontSp: Float,
    targetChars: Int,
    modifier: Modifier = Modifier,
) {
    val track: GpTrack = song.tracks.getOrNull(tab.trackIndex) ?: return
    val timeline = remember(song) { GpTimeline(song) }
    val labels = remember(track) { TabLayout.stringLabels(track) }
    val labelWidth = labels.maxOf { it.length }
    val sync = tab.sync

    val rows = remember(track, targetChars) {
        val room = targetChars - labelWidth - 2
        val texts = (0 until track.measureCount).map { TabLayout.measure(track, it, room) }
        val out = ArrayList<RowLayout>()
        var current = ArrayList<Int>()
        var used = 0
        for (m in texts.indices) {
            val w = texts[m].width + 1
            if (current.isNotEmpty() && used + w > room) {
                out += RowLayout(current, current.map { texts[it] })
                current = ArrayList()
                used = 0
            }
            current += m
            used += w
        }
        if (current.isNotEmpty()) out += RowLayout(current, current.map { texts[it] })
        out
    }
    val rowOf = remember(rows) { HashMap<Int, Int>().also { map -> rows.forEachIndexed { r, row -> row.measures.forEach { map[it] = r } } } }

    val located = if (synced) timeline.locate((player.positionMs - sync.offsetMs) * sync.scale) else null
    val currentMeasure = located?.measure
    val currentBeat = located?.let { timeline.beatIndex(track, it.measure, it.tick) }
    val currentRow = currentMeasure?.let { rowOf[it] }

    val listState = rememberLazyListState()
    LaunchedEffect(currentRow, synced) {
        if (synced && currentRow != null) listState.animateScrollToItem(currentRow)
    }

    val density = LocalDensity.current
    val primary = MaterialTheme.colorScheme.primaryContainer
    val strong = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val usable = with(density) { (maxWidth - 36.dp).toPx() }
        val baseSp = with(density) { (usable / (targetChars * 0.62f)).toSp() }.value.coerceIn(8f, maxFontSp)
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(rows) { r, row ->
                // Une ligne plus large que prévu (temps très serrés) est réduite pour tenir à l'écran.
                val chars = labelWidth + 1 + row.texts.sumOf { it.width + 1 }
                val fontSp = minOf(baseSp, with(density) { (usable / (chars * 0.62f)).toSp() }.value).coerceAtLeast(6f)
                val text = rowText(track, labels, labelWidth, row, currentMeasure, currentBeat, primary, strong)
                Column(
                    Modifier.fillMaxWidth().then(
                        if (synced && onSeekMs != null) Modifier.clickable {
                            val first = row.measures.first()
                            timeline.startMsOfMeasure(first)?.let { start -> onSeekMs((start / sync.scale).roundToLong() + sync.offsetMs) }
                        } else Modifier,
                    ),
                ) {
                    Text(
                        text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSp.sp,
                        lineHeight = (fontSp * 1.3f).sp,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** Texte d'une rangée de mesures : numéros de mesure, puis une ligne par corde ; la mesure et le temps joués sont surlignés. */
private fun rowText(
    track: GpTrack,
    labels: List<String>,
    labelWidth: Int,
    row: RowLayout,
    currentMeasure: Int?,
    currentBeat: Int?,
    measureColor: Color,
    beatColor: Color,
) = buildAnnotatedString {
    val prefix = labelWidth + 1
    // numéros de mesure
    val header = StringBuilder(" ".repeat(prefix))
    for ((k, m) in row.measures.withIndex()) {
        val label = (m + 1).toString()
        header.append(label.padEnd(row.texts[k].width + 1))
    }
    append(header.toString().trimEnd())
    for (s in 0 until track.stringCount) {
        append('\n')
        val lineStart = length
        append(labels[s].padEnd(labelWidth))
        append('|')
        var x = lineStart + prefix
        for ((k, m) in row.measures.withIndex()) {
            val mt = row.texts[k]
            append(mt.lines[s])
            append('|')
            if (m == currentMeasure) {
                addStyle(SpanStyle(background = measureColor), x, x + mt.width)
                if (currentBeat != null && currentBeat in mt.beatStart.indices) {
                    addStyle(SpanStyle(background = beatColor), x + mt.beatStart[currentBeat], x + mt.beatEnd[currentBeat])
                }
            }
            x += mt.width + 1
        }
    }
}

// ───────────────────────── Télé ─────────────────────────

@Composable
private fun TvPanel(tv: TvUi, actions: TabActions) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tablature sur la télé", style = MaterialTheme.typography.titleSmall)
            val first = tv.displays.firstOrNull()
            if (first == null) {
                Text("Aucun second écran détecté. Branchez la télé ou lancez la diffusion d'écran d'Android, puis revenez ici.")
                Button(onClick = actions.onCastSettings, modifier = Modifier.fillMaxWidth()) { Text("Connecter une télé (réglages Android)") }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(checked = tv.enabled, onCheckedChange = actions.onToggleTv)
                    Text("Afficher la tablature sur « ${first.name} »", modifier = Modifier.weight(1f))
                }
            }
            Text(
                "Seule l'image de la tablature va à la télé, en grand, et elle suit le lecteur. Le téléphone garde son écran : " +
                    "vous pouvez changer les pistes ou la vitesse pendant ce temps. Aucun son n'est envoyé à la télé par l'appli.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Son : ${tv.audioRoute}", style = MaterialTheme.typography.bodyMedium)
            if (tv.tvAudioRisk) {
                Text(
                    "Attention : le son n'est pas verrouillé sur le Plug Pro, donc Android peut l'envoyer à la télé. " +
                        "Réglages › Sortie du son › « Plug Pro d'abord », avec le Plug Pro branché en USB ou connecté en Bluetooth audio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** Ce que voit la télé : titre, piste, et la tablature en grand qui suit le lecteur. Aucune commande, aucun toucher. */
@Composable
fun TvTabContent(tab: TabState, player: PlayerState) {
    val song = tab.song ?: return
    val synced = player.base == tab.base && player.phase == PlayerPhase.READY
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 32.dp, vertical = 20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOf(song.title, song.artist).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Tablature" },
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${song.tracks.getOrNull(tab.trackIndex)?.name.orEmpty()} · ♩ = ${song.tempo}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Measures(tab, song, player, synced, onSeekMs = null, maxFontSp = 56f, targetChars = TV_TARGET_CHARS, modifier = Modifier.weight(1f))
    }
}

private const val TV_TARGET_CHARS = 60

// ───────────────────────── Plein écran ─────────────────────────

@Composable
private fun FullscreenTab(tab: TabState, song: GpSong, player: PlayerState, actions: TabActions, onExit: () -> Unit) {
    val synced = player.base == tab.base && player.phase == PlayerPhase.READY
    BackHandler(onBack = onExit)
    ImmersiveEffect()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlayControl(tab, player, synced, actions, Modifier)
            Text(
                "${song.tracks.getOrNull(tab.trackIndex)?.name.orEmpty()} · ♩ = ${song.tempo}",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedButton(onClick = onExit) { Text("Quitter") }
        }
        Measures(tab, song, player, synced, actions.onSeekMs, maxFontSp = 26f, targetChars = TARGET_CHARS, modifier = Modifier.weight(1f))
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
