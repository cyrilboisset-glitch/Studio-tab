package com.studiotab.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.studiotab.app.analysis.AnalysisPhase
import com.studiotab.app.analysis.AnalysisUi
import com.studiotab.engine.analysis.Instrument
import com.studiotab.engine.analysis.ToneReport
import kotlin.math.roundToInt

class AnalysisActions(
    val onBack: () -> Unit,
    val setInstrument: (Instrument) -> Unit,
    val analyze: () -> Unit,
    val reset: () -> Unit,
    val sendToPlugPro: () -> Unit,
    val tryInSimulator: () -> Unit,
    val openCorrection: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalysisScreen(
    title: String,
    ui: AnalysisUi,
    plugProReady: Boolean,
    snackbar: SnackbarHostState,
    actions: AnalysisActions,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Analyse du son") },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                "L'appli mesure le son de la guitare ou de la basse séparée (saturation, timbre, réverbération, " +
                    "delay) et propose un preset pour votre Plug Pro. Tout se passe sur le téléphone.",
                style = MaterialTheme.typography.bodyMedium,
            )
            NoticeCard()

            val busy = ui.phase is AnalysisPhase.Working
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Instrument.entries.forEach { inst ->
                    FilterChip(
                        selected = ui.instrument == inst,
                        onClick = { actions.setInstrument(inst) },
                        enabled = !busy,
                        label = { Text(inst.label) },
                    )
                }
            }

            when (val phase = ui.phase) {
                AnalysisPhase.Idle -> Button(onClick = actions.analyze, modifier = Modifier.fillMaxWidth()) {
                    Text("Analyser la piste ${ui.instrument.label.lowercase()}")
                }
                is AnalysisPhase.Working -> {
                    Text(phase.label)
                    LinearProgressIndicator(progress = { phase.progress }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = actions.reset, modifier = Modifier.fillMaxWidth()) { Text("Annuler") }
                }
                is AnalysisPhase.Failed -> {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(phase.message, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                    Button(onClick = actions.analyze, modifier = Modifier.fillMaxWidth()) { Text("Réessayer") }
                }
                is AnalysisPhase.Done -> {
                    Text("Mesuré en ${"%.1f".format(phase.processingMs / 1000.0)} s", style = MaterialTheme.typography.bodySmall)
                    Section("Ce que l'appli a mesuré")
                    MeasureCard(phase.report)
                    Section("Preset proposé")
                    phase.plan.items.forEach { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall)
                                Text(item.detail, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    item.why,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Text(
                        if (plugProReady) {
                            "« Envoyer » applique ces réglages en direct sur le preset réservé de votre Plug Pro. " +
                                "Rien n'est enregistré dans l'appareil : vous confirmerez l'enregistrement dans l'éditeur."
                        } else {
                            "Le Plug Pro n'est pas connecté : le bouton ouvre l'écran de connexion."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = actions.sendToPlugPro, modifier = Modifier.fillMaxWidth()) { Text("Envoyer au Plug Pro") }
                    OutlinedButton(onClick = actions.tryInSimulator, modifier = Modifier.fillMaxWidth()) { Text("Essayer dans le simulateur") }
                    OutlinedButton(onClick = actions.openCorrection, modifier = Modifier.fillMaxWidth()) { Text("Corriger avec ma prise (enregistrer et comparer)") }
                    OutlinedButton(onClick = actions.analyze, modifier = Modifier.fillMaxWidth()) { Text("Refaire l'analyse") }
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
private fun NoticeCard() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Text(
            "Le résultat est un son proche, pas identique : le mixage du studio, la guitare et les micros de " +
                "l'artiste comptent aussi. La séparation laisse des traces, et les réglages proposés sont des " +
                "estimations à ajuster à l'oreille. La modulation (chorus, flanger, phaser) n'est pas détectée.",
            Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun MeasureCard(r: ToneReport) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Line(
                "Saturation",
                "${r.drive.roundToInt()} % — ${r.driveClass.label} (confiance ${r.driveConfidence.label}, " +
                    "${r.isolatedNotes} notes isolées)",
            )
            Line("Son de la piste", "${r.seconds.roundToInt()} s analysées, ${(r.activeRatio * 100).roundToInt()} % de présence")
            Line(
                "Timbre (écart au médium)",
                r.bands.names.indices.joinToString(" · ") { i ->
                    val v = r.bands.dbRelMid[i].roundToInt()
                    "${r.bands.names[i]} ${if (v > 0) "+$v" else if (v < 0) "−${-v}" else "0"} dB"
                },
            )
            Line(
                "Réverbération",
                if (r.reverb.detected) {
                    "≈ ${"%.1f".format(r.reverb.decaySeconds ?: 0.0)} s (confiance ${r.reverb.confidence.label})"
                } else {
                    r.reverb.note ?: "non détectée"
                },
            )
            Line(
                "Delay",
                if (r.delay.detected) {
                    "≈ ${((r.delay.timeSeconds ?: 0.0) * 1000).roundToInt()} ms (confiance ${r.delay.confidence.label})"
                } else {
                    r.delay.note ?: "non détecté"
                },
            )
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
