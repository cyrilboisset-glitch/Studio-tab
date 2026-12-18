package com.studiotab.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.studiotab.app.sim.RigUi
import com.studiotab.app.sim.SimUi
import com.studiotab.engine.plugpro.PlugProPreset
import kotlin.math.log10

class SimActions(
    val onBack: () -> Unit,
    val start: () -> Unit,
    val stop: () -> Unit,
    val refreshInputs: () -> Unit,
    val selectInput: (Int) -> Unit,
    val setInputGain: (Int) -> Unit,
    val edit: ModuleEdit,
    val setMaster: (Int) -> Unit,
    val copyFromPlugPro: () -> Unit,
    val sendToPlugPro: () -> Unit,
    val reset: () -> Unit,
    val clearMessage: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimScreen(
    ui: SimUi,
    rig: RigUi,
    plugProReady: Boolean,
    plugProHasDraft: Boolean,
    snackbar: SnackbarHostState,
    actions: SimActions,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) actions.start()
    }
    // Le simulateur n'écoute que pendant que l'appli est visible : on l'arrête en la quittant.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { actions.stop() }
    DisposableEffect(Unit) {
        actions.refreshInputs()
        onDispose { actions.stop() }
    }
    DisposableEffect(rig.running) {
        view.keepScreenOn = rig.running
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Simulateur d'ampli") },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(
                        "Branchez la guitare ou la basse (interface USB, ou Plug Pro en mode USB « Dry Out » pour un son sans effet), " +
                            "mettez un casque, puis démarrez. Les amplis et effets sont des simulations approximatives, " +
                            "pas des copies de ceux du Plug Pro. Lancez le lecteur multipiste en même temps pour jouer par-dessus le morceau.",
                        Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            item { RigCard(ui, rig, actions, onStart = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) actions.start()
                else permission.launch(Manifest.permission.RECORD_AUDIO)
            }) }
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Preset du simulateur", style = MaterialTheme.typography.titleSmall)
                        SliderRow("Volume", "%+.1f dB".format(java.util.Locale.FRANCE, (ui.preset.master - 50) / 50.0 * 12.0), ui.preset.master, 0, 100) { actions.setMaster(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = actions.copyFromPlugPro, enabled = plugProReady && plugProHasDraft, modifier = Modifier.weight(1f)) {
                                Text("Copier du Plug Pro", maxLines = 2)
                            }
                            OutlinedButton(onClick = actions.sendToPlugPro, enabled = plugProReady, modifier = Modifier.weight(1f)) {
                                Text("Envoyer au Plug Pro", maxLines = 2)
                            }
                        }
                        Text(
                            if (plugProReady) "L'envoi au Plug Pro applique le preset en direct, sans l'enregistrer (confirmation dans l'éditeur)."
                            else "Connectez le Plug Pro (écran Plug Pro) pour copier ou envoyer un preset.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(onClick = actions.reset, modifier = Modifier.fillMaxWidth()) { Text("Remettre le preset de départ") }
                    }
                }
            }
            // La version force le redessin : le preset est remplacé à chaque modification.
            items(ui.preset.order.mapNotNull { head -> ui.preset.modules.firstOrNull { it.def.head == head } }, key = { "${it.def.key}-${ui.version}" }) { m ->
                ModuleCard(m, actions.edit)
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.height(24.dp)) }
        }
    }

    ui.message?.let {
        androidx.compose.runtime.LaunchedEffect(it) { snackbar.showSnackbar(it); actions.clearMessage() }
    }
}

@Composable
private fun RigCard(ui: SimUi, rig: RigUi, actions: SimActions, onStart: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Entrée audio", style = MaterialTheme.typography.titleSmall)
            val selected = ui.inputs.firstOrNull { it.id == ui.selectedInput }
            androidx.compose.foundation.layout.Box {
                OutlinedButton(onClick = { menu = true }, enabled = !rig.running && ui.inputs.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text(selected?.label ?: "Aucune entrée trouvée", maxLines = 1)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    ui.inputs.forEach { c ->
                        DropdownMenuItem(text = { Text(c.label) }, onClick = { menu = false; actions.selectInput(c.id) })
                    }
                }
            }
            if (selected?.builtInMic == true) {
                Text(
                    "Micro du téléphone : risque de larsen si le son sort par le haut-parleur. Utilisez un casque.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
            SliderRow("Gain d'entrée", "${ui.inputGainDb} dB", ui.inputGainDb, -12, 36) { actions.setInputGain(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (rig.running) {
                    Button(onClick = actions.stop, modifier = Modifier.weight(1f)) { Text("Arrêter") }
                } else {
                    Button(onClick = onStart, enabled = ui.inputs.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("Démarrer") }
                }
                OutlinedButton(onClick = actions.refreshInputs, enabled = !rig.running) { Text("Actualiser") }
            }
            if (rig.running) {
                Meter("Entrée", rig.inPeak)
                Meter("Sortie", rig.outPeak)
                Text(
                    "${rig.sampleRate} Hz, blocs de ${rig.blockFrames} échantillons. Tampons : ≈ %.0f ms (la latence réelle est plus grande, " +
                        "et dépend du téléphone et de la sortie). À-coups : ${rig.underruns}.".format(rig.bufferMs),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "Reste actif tant que l'appli est affichée (l'écran reste allumé). Si le son est trop bas, montez le gain d'entrée ; " +
                        "si le voyant d'entrée sature, baissez-le.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            rig.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun Meter(label: String, peak: Float) {
    val db = if (peak <= 1e-4f) -80f else 20f * log10(peak)
    val frac = ((db + 60f) / 60f).coerceIn(0f, 1f)
    Column {
        Text("$label : %.0f dB".format(db), style = MaterialTheme.typography.labelMedium)
        LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
    }
}

internal fun presetOrDefault(p: PlugProPreset?) = p ?: PlugProPreset.defaults()
