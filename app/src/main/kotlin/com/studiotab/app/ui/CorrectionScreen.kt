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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.studiotab.app.correction.CorrectionPhase
import com.studiotab.app.correction.CorrectionTarget
import com.studiotab.app.correction.CorrectionUi
import com.studiotab.app.sim.LiveRig

class CorrectionActions(
    val onBack: () -> Unit,
    val setTarget: (CorrectionTarget) -> Unit,
    val inputs: () -> List<android.media.AudioDeviceInfo>,
    val selectInput: (Int) -> Unit,
    val setSeconds: (Int) -> Unit,
    val record: () -> Unit,
    val stop: () -> Unit,
    val apply: () -> Unit,
    val reset: () -> Unit,
    val openSimulator: () -> Unit,
    val openPlugPro: () -> Unit,
    val startSim: () -> Unit,
    val stopSim: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CorrectionScreen(
    ui: CorrectionUi,
    hasReference: Boolean,
    simRunning: Boolean,
    plugProReady: Boolean,
    snackbar: SnackbarHostState,
    actions: CorrectionActions,
) {
    val context = LocalContext.current
    var wantSim by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { if (wantSim) actions.startSim() else actions.record() }
    }
    // Le simulateur lancé depuis cet écran s'arrête en le quittant ou en passant l'appli en arrière-plan.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { actions.stopSim() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { actions.stopSim() } }
    var menu by remember { mutableStateOf(false) }
    val inputs = remember(ui.target) { actions.inputs() }
    val selected = inputs.firstOrNull { it.id == ui.selectedInput } ?: inputs.firstOrNull()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Boucle de correction") },
                navigationIcon = { IconButton(onClick = actions.onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Text(
                    "Jouez par-dessus le morceau à travers le preset ; l'appli enregistre votre prise, la mesure comme la piste d'origine " +
                        "et propose des corrections. Votre jeu n'est pas celui de l'enregistrement : seuls la saturation, le timbre, " +
                        "la réverbération et le delay sont comparés, et seulement en gros. Le résultat reste un son proche, pas identique.",
                    Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            if (!hasReference) {
                Text("Il faut d'abord analyser une piste (écran « Analyse du son », depuis la fiche du morceau).", color = MaterialTheme.colorScheme.error)
                return@Column
            }
            Text("Tour ${ui.round}", style = MaterialTheme.typography.titleMedium)
            Text("Son à corriger", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CorrectionTarget.entries.forEach { t ->
                    FilterChip(selected = ui.target == t, onClick = { actions.setTarget(t) }, label = { Text(if (t == CorrectionTarget.PLUG_PRO) "Plug Pro" else "Simulateur") })
                }
            }
            if (ui.target == CorrectionTarget.PLUG_PRO) {
                Text(
                    "1. Branchez le Plug Pro en USB-C et mettez-le en mode USB « Normal » (sortie avec effets). " +
                        "2. Appliquez le preset à tester dans l'éditeur du Plug Pro. 3. Choisissez l'entrée USB ci-dessous. " +
                        (if (plugProReady) "Le Plug Pro est connecté en Bluetooth." else "Le Plug Pro n'est pas connecté en Bluetooth : le preset ne pourra pas être corrigé à distance."),
                    style = MaterialTheme.typography.bodySmall,
                )
                androidx.compose.foundation.layout.Box {
                    OutlinedButton(onClick = { menu = true }, enabled = inputs.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                        Text(selected?.let { LiveRig.deviceName(it) } ?: "Aucune entrée trouvée", maxLines = 1)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        inputs.forEach { d -> DropdownMenuItem(text = { Text(LiveRig.deviceName(d)) }, onClick = { menu = false; actions.selectInput(d.id) }) }
                    }
                }
                OutlinedButton(onClick = actions.openPlugPro, modifier = Modifier.fillMaxWidth()) { Text("Ouvrir l'écran Plug Pro") }
            } else {
                Text(
                    if (simRunning) "Le simulateur tourne : l'enregistrement prend ce qui en sort. Mettez un casque."
                    else "Démarrez le simulateur : l'enregistrement prend ce qui en sort. Il utilise l'entrée choisie dans l'écran Simulateur.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (simRunning) {
                    OutlinedButton(onClick = actions.stopSim, modifier = Modifier.fillMaxWidth()) { Text("Arrêter le simulateur") }
                } else {
                    Button(onClick = {
                        wantSim = true
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) actions.startSim()
                        else permission.launch(Manifest.permission.RECORD_AUDIO)
                    }, modifier = Modifier.fillMaxWidth()) { Text("Démarrer le simulateur") }
                }
                OutlinedButton(onClick = actions.openSimulator, modifier = Modifier.fillMaxWidth()) { Text("Régler l'entrée et le preset (écran Simulateur)") }
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Durée de la prise : ${ui.seconds} s", Modifier.weight(1f))
                OutlinedButton(onClick = { actions.setSeconds(ui.seconds - 10) }, enabled = ui.seconds > 10) { Text("−10") }
                androidx.compose.foundation.layout.Spacer(Modifier.padding(horizontal = 4.dp))
                OutlinedButton(onClick = { actions.setSeconds(ui.seconds + 10) }, enabled = ui.seconds < 90) { Text("+10") }
            }

            when (val ph = ui.phase) {
                CorrectionPhase.Idle -> {
                    if (ui.applied) Text("Correction appliquée. Refaites une prise pour vérifier.", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Astuce : lancez d'abord la lecture du morceau dans le lecteur multipiste, sans la piste que vous allez jouer ; " +
                            "elle continue en arrière-plan.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = {
                        wantSim = false
                        if (ui.target == CorrectionTarget.SIMULATOR || ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) actions.record()
                        else permission.launch(Manifest.permission.RECORD_AUDIO)
                    }, modifier = Modifier.fillMaxWidth()) { Text("Enregistrer ma prise") }
                }
                is CorrectionPhase.Recording -> {
                    Text("Enregistrement : ${"%.0f".format(ph.elapsed)} s sur ${ph.total} s. Jouez maintenant.")
                    LinearProgressIndicator(progress = { (ph.elapsed / ph.total).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    LinearProgressIndicator(progress = { ph.peak.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = actions.stop, enabled = ph.elapsed >= 10, modifier = Modifier.fillMaxWidth()) { Text(if (ph.elapsed >= 10) "Terminer maintenant" else "Terminer (après 10 s)") }
                }
                CorrectionPhase.Analyzing -> {
                    Text("Mesure de votre prise…")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is CorrectionPhase.Failed -> {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(ph.message, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                    Button(onClick = actions.reset, modifier = Modifier.fillMaxWidth()) { Text("Recommencer") }
                }
                is CorrectionPhase.Done -> {
                    val c = ph.correction
                    Text("Écart avec le morceau : %.0f (0 = identique pour ce qui est mesuré)".format(c.distance), style = MaterialTheme.typography.titleSmall)
                    if (c.closeEnough) Text("Le son est déjà proche : vous pouvez vous arrêter là.", style = MaterialTheme.typography.bodySmall)
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            c.comparison.forEach { l ->
                                Column {
                                    Text("${l.name} : ${l.verdict}", style = MaterialTheme.typography.labelLarge)
                                    Text("morceau ${l.reference} · votre prise ${l.take}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    Text("Corrections proposées", style = MaterialTheme.typography.titleSmall)
                    c.items.forEach { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.title + " : " + item.detail, style = MaterialTheme.typography.titleSmall)
                                Text(item.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Button(onClick = actions.apply, modifier = Modifier.fillMaxWidth()) { Text("Appliquer la correction") }
                    Text(
                        "L'application est en direct, sans enregistrer dans le Plug Pro (l'enregistrement se fait dans son éditeur).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = actions.reset, modifier = Modifier.fillMaxWidth()) { Text("Refaire une prise sans corriger") }
                }
            }
        }
    }
}
