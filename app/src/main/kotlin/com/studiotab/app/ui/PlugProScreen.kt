package com.studiotab.app.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studiotab.app.plugpro.PlugProLink
import com.studiotab.app.plugpro.PlugProUi
import com.studiotab.engine.plugpro.ModuleState
import com.studiotab.engine.plugpro.ParamKind
import com.studiotab.engine.plugpro.PlugProPreset
import com.studiotab.engine.plugpro.PlugProValues
import com.studiotab.engine.plugpro.TUNER_NOTE_NAMES
import com.studiotab.engine.plugpro.TunerMode
import com.studiotab.engine.plugpro.summaryLine
import com.studiotab.engine.plugpro.tunerReferenceHz
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private const val TAB_EDITOR = 2
private const val TAB_PROFILES = 3
private const val TAB_TUNER = 4

class PlugProActions(
    val onBack: () -> Unit,
    val scan: () -> Unit,
    val stopScan: () -> Unit,
    val connect: (address: String, name: String) -> Unit,
    val disconnect: () -> Unit,
    val reload: () -> Unit,
    val selectPreset: (Int) -> Unit,
    val setReservedSlot: (Int) -> Unit,
    val setParam: (module: String, index: Int, value: Int) -> Unit,
    val setEffect: (module: String, pos: Int) -> Unit,
    val setEnabled: (module: String, on: Boolean) -> Unit,
    val setMaster: (Int) -> Unit,
    val revert: () -> Unit,
    val save: () -> Unit,
    val startTuner: () -> Unit,
    val stopTuner: () -> Unit,
    val setTunerMode: (TunerMode) -> Unit,
    val setTunerReference: (Int) -> Unit,
    val setTunerMuted: (Boolean) -> Unit,
    val clearMessage: () -> Unit,
    val hasPermissions: () -> Boolean,
    val isBluetoothOn: () -> Boolean,
    val isSupported: () -> Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlugProScreen(
    ui: PlugProUi,
    found: List<PlugProLink.Found>,
    lastAddress: String?,
    lastName: String?,
    snackbar: SnackbarHostState,
    actions: PlugProActions,
    profiles: com.studiotab.app.profiles.ProfilesUi,
    profileActions: ProfileActions,
    songNames: Set<String>,
    initialTab: Int = 0,
) {
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    var confirmSave by remember { mutableStateOf(false) }
    val ready = ui.link is PlugProLink.State.Ready

    LaunchedEffect(ui.message) {
        ui.message?.let {
            snackbar.showSnackbar(it)
            actions.clearMessage()
        }
    }
    LaunchedEffect(profiles.message) {
        profiles.message?.let {
            snackbar.showSnackbar(it)
            profileActions.clearMessage()
        }
    }
    // L'accordeur ne reste pas allumé quand on quitte son onglet ou l'écran.
    DisposableEffect(tab) {
        onDispose { if (tab == TAB_TUNER) actions.stopTuner() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Plug Pro") },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                listOf("Connexion", "Presets", "Éditeur", "Profils", "Accordeur").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1) })
                }
            }
            when (tab) {
                0 -> ConnectionTab(ui, found, lastAddress, lastName, actions)
                1 -> PresetsTab(ui, ready, actions)
                TAB_EDITOR -> EditorTab(ui, ready, actions, onSave = { confirmSave = true })
                TAB_PROFILES -> ProfilesTab(profiles, ui, snackbar, profileActions, songNames, onLoaded = { tab = TAB_EDITOR })
                else -> TunerTab(ui, ready, actions)
            }
        }
    }

    if (confirmSave) {
        val slot = ui.reservedSlot
        val old = ui.presets[slot]?.let { summary(it) } ?: "contenu inconnu"
        AlertDialog(
            onDismissRequest = { confirmSave = false },
            title = { Text("Écraser le preset ${slot + 1} ?") },
            text = {
                Text(
                    "Le preset ${slot + 1} de votre Plug Pro sera remplacé par les réglages de l'éditeur.\n\n" +
                        "Actuellement : $old\n\n" +
                        "Les 6 autres presets ne sont pas touchés.",
                )
            },
            confirmButton = {
                Button(onClick = { confirmSave = false; actions.save() }) { Text("Remplacer le preset ${slot + 1}") }
            },
            dismissButton = { TextButton(onClick = { confirmSave = false }) { Text("Annuler") } },
        )
    }
}

/** Résumé d'une ligne : ampli + baffle, puis les effets allumés. */
private fun summary(p: PlugProPreset): String = p.summaryLine()

// ───────────────────────────────────────────────────────────── Connexion

@Composable
private fun ConnectionTab(
    ui: PlugProUi,
    found: List<PlugProLink.Found>,
    lastAddress: String?,
    lastName: String?,
    actions: PlugProActions,
) {
    val context = LocalContext.current
    var permsOk by remember { mutableStateOf(actions.hasPermissions()) }
    var btOn by remember { mutableStateOf(actions.isBluetoothOn()) }

    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        btOn = actions.isBluetoothOn()
        if (btOn && permsOk) actions.scan()
    }
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permsOk = actions.hasPermissions()
        btOn = actions.isBluetoothOn()
        if (permsOk && btOn) actions.scan()
    }

    fun startSearch() {
        permsOk = actions.hasPermissions()
        btOn = actions.isBluetoothOn()
        when {
            !permsOk -> askPerms.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
            !btOn -> enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            else -> actions.scan()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Fermez l'appli MightyAmp", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Le Plug Pro n'accepte qu'une seule connexion Bluetooth à la fois. Fermez complètement l'appli " +
                        "MightyAmp (et toute autre appli qui l'utilise) avant de vous connecter ici. " +
                        "Ne l'appairez pas dans les réglages Bluetooth d'Android : Studio Tab se connecte directement.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        if (!actions.isSupported()) {
            Text("Ce téléphone n'a pas de Bluetooth.", color = MaterialTheme.colorScheme.error)
            return@Column
        }

        when (val s = ui.link) {
            is PlugProLink.State.Ready -> {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Connecté : ${s.name}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            ui.firmware?.let { "Firmware : $it" } ?: "Firmware : en attente…",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            if (ui.loadingPresets) "Lecture des presets…" else "Presets lus : ${ui.presets.size} sur 7",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (ui.loadingPresets) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Batterie : non transmise par le Plug Pro.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = actions.reload) { Text("Relire les presets") }
                            OutlinedButton(onClick = actions.disconnect) { Text("Déconnecter") }
                        }
                    }
                }
            }
            is PlugProLink.State.Connecting -> {
                Text("Connexion à ${s.name}…")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is PlugProLink.State.Scanning -> {
                Text("Recherche en cours… Allumez le Plug Pro et approchez-le du téléphone.")
                LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = actions.stopScan) { Text("Arrêter la recherche") }
            }
            is PlugProLink.State.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
            PlugProLink.State.Disconnected -> Unit
        }

        if (ui.link !is PlugProLink.State.Ready && ui.link !is PlugProLink.State.Connecting) {
            if (!permsOk) {
                Text(
                    "Android demande l'autorisation « Appareils à proximité » pour parler au Plug Pro. " +
                        "Elle ne sert pas à vous localiser.",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (!btOn) {
                Text("Le Bluetooth du téléphone est éteint.", style = MaterialTheme.typography.bodySmall)
            }
            if (lastAddress != null && permsOk && btOn) {
                Button(onClick = { actions.connect(lastAddress, lastName ?: "Plug Pro") }, modifier = Modifier.fillMaxWidth()) {
                    Text("Se reconnecter à ${lastName ?: "mon Plug Pro"}")
                }
            }
            OutlinedButton(onClick = ::startSearch, modifier = Modifier.fillMaxWidth()) { Text("Rechercher mon Plug Pro") }

            if (found.isNotEmpty()) {
                Text("Appareils trouvés", style = MaterialTheme.typography.titleSmall)
                found.forEach { d ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (d.likelyPlugPro) Text("Ressemble à un Plug Pro", style = MaterialTheme.typography.bodySmall)
                            }
                            Button(onClick = { actions.connect(d.address, d.name) }) { Text("Connecter") }
                        }
                    }
                }
            }
        }

        Text(
            "Pont inspiré de Mightier Amp (licence MIT). Première version : si une étape échoue, " +
                "le message d'erreur affiché ici aide à comprendre pourquoi.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

// ───────────────────────────────────────────────────────────── Presets

@Composable
private fun PresetsTab(ui: PlugProUi, ready: Boolean, actions: PlugProActions) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Emplacement réservé à Studio Tab", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Studio Tab n'enregistre que dans ce preset, après votre confirmation. Les 6 autres ne sont " +
                            "jamais écrasés.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in 0 until 7) {
                            FilterChip(
                                selected = ui.reservedSlot == i,
                                onClick = { actions.setReservedSlot(i) },
                                label = { Text("${i + 1}") },
                            )
                        }
                    }
                }
            }
        }
        if (!ready) item { Text("Connectez le Plug Pro (onglet Connexion) pour voir ses presets.") }
        items((0 until 7).toList()) { i ->
            val p = ui.presets[i]
            val active = ui.current == i
            ElevatedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Preset ${i + 1}", style = MaterialTheme.typography.titleMedium)
                            if (i == ui.reservedSlot) StatusPill("Réservé", true)
                            if (active) StatusPill("Actif", true)
                        }
                        Text(
                            p?.let { summary(it) } ?: if (ready) "Lecture…" else "—",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(onClick = { actions.selectPreset(i) }, enabled = ready && !active) { Text("Choisir") }
                }
            }
        }
    }
}

// ───────────────────────────────────────────────────────────── Éditeur

@Composable
private fun EditorTab(ui: PlugProUi, ready: Boolean, actions: PlugProActions, onSave: () -> Unit) {
    val draft = ui.draft
    if (!ready || draft == null) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                if (!ready) "Connectez le Plug Pro (onglet Connexion) pour régler l'ampli et les effets."
                else "Lecture du preset réservé…",
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    // Lecture de la version : force la mise à jour de l'écran quand le brouillon change.
    @Suppress("UNUSED_VARIABLE") val version = ui.draftVersion

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Éditeur du preset ${ui.reservedSlot + 1} (réservé)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Vos réglages sont envoyés en direct au Plug Pro : vous entendez les changements tout de suite. " +
                            "Ils ne sont gardés dans l'appareil que si vous appuyez sur « Enregistrer ».",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (ui.dirty) Text("Modifications non enregistrées", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Volume du preset", style = MaterialTheme.typography.titleSmall)
                    val master = masterLabel(draft.master)
                    SliderRow("Niveau", master, draft.master, 0, 100) { actions.setMaster(it) }
                }
            }
        }
        items(draft.order.mapNotNull { head -> draft.modules.firstOrNull { it.def.head == head } }, key = { it.def.key }) { m ->
            ModuleCard(m, ModuleEdit(actions.setParam, actions.setEffect, actions.setEnabled))
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = actions.revert, enabled = ui.dirty && !ui.saving, modifier = Modifier.weight(1f)) {
                    Text("Annuler les modifications", maxLines = 1)
                }
                Button(onClick = onSave, enabled = !ui.saving, modifier = Modifier.weight(1f)) {
                    Text(if (ui.saving) "Enregistrement…" else "Enregistrer dans le preset ${ui.reservedSlot + 1}", maxLines = 2, textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Libellé en dB du niveau général (même conversion que les réglages de gain en dB du Plug Pro). */
private fun masterLabel(wire: Int): String = "%+.1f dB".format(java.util.Locale.FRANCE, wire / 100.0 * 24 - 12)

/** Les trois façons de modifier un module, communes à l'éditeur du Plug Pro et à celui du simulateur. */
class ModuleEdit(
    val setParam: (module: String, index: Int, value: Int) -> Unit,
    val setEffect: (module: String, pos: Int) -> Unit,
    val setEnabled: (module: String, on: Boolean) -> Unit,
)

@Composable
internal fun ModuleCard(m: ModuleState, edit: ModuleEdit) {
    var menu by remember { mutableStateOf(false) }
    val key = m.def.key
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.def.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(checked = m.enabled, onCheckedChange = { edit.setEnabled(key, it) })
            }
            if (m.def.effects.size > 1) {
                Box {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(m.effect.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        m.def.effects.forEachIndexed { pos, e ->
                            DropdownMenuItem(
                                text = { Text(e.name + (e.category?.let { "  ·  $it" } ?: "")) },
                                onClick = { menu = false; if (pos != m.effectPos) edit.setEffect(key, pos) },
                            )
                        }
                    }
                }
            } else {
                Text(m.effect.name, style = MaterialTheme.typography.bodyMedium)
            }
            m.effect.params.forEachIndexed { i, p ->
                val v = m.values[i]
                if (p.kind == ParamKind.SWITCH) {
                    Text(p.name, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        p.switchLabels.forEachIndexed { idx, label ->
                            FilterChip(selected = v == idx, onClick = { edit.setParam(key, i, idx) }, label = { Text(label) })
                        }
                    }
                } else {
                    SliderRow(p.name, PlugProValues.label(p, v), v, 0, PlugProValues.max(p)) { edit.setParam(key, i, it) }
                }
            }
        }
    }
}

@Composable
internal fun SliderRow(name: String, valueLabel: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Column {
        Row {
            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(valueLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { f ->
                val v = f.roundToInt()
                if (v != value) onChange(v)
            },
            valueRange = min.toFloat()..max.toFloat(),
        )
    }
}

// ───────────────────────────────────────────────────────────── Accordeur

@Composable
private fun TunerTab(ui: PlugProUi, ready: Boolean, actions: PlugProActions) {
    val t = ui.tuner
    // Redessine régulièrement pour éteindre l'affichage quand plus aucune note n'arrive.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(300)
        }
    }
    val fresh = t.on && now - t.lastReadingAt < 1_500 && !(t.note == 0 && t.string == 0 && t.cents == 50 && t.mode != TunerMode.CHROMATIC)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!ready) {
            Text("Connectez le Plug Pro (onglet Connexion) pour utiliser son accordeur.")
            return@Column
        }
        Button(onClick = { if (t.on) actions.stopTuner() else actions.startTuner() }, modifier = Modifier.fillMaxWidth()) {
            Text(if (t.on) "Arrêter l'accordeur" else "Démarrer l'accordeur")
        }
        Text(
            if (fresh) TUNER_NOTE_NAMES[t.note] else "—",
            fontSize = 96.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (fresh && t.string > 0) Text("Corde ${t.string}", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        CentsBar(if (fresh) t.cents - 50 else null)
        Text(
            if (!t.on) "Accordeur éteint"
            else if (!fresh) "Jouez une corde à vide"
            else (t.cents - 50).let { c -> if (abs(c) <= 2) "Juste" else if (c < 0) "Trop bas (${c})" else "Trop haut (+$c)" },
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Text("Mode", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (mode in listOf(TunerMode.GUITAR_STANDARD, TunerMode.BASS, TunerMode.CHROMATIC)) {
                FilterChip(selected = t.mode == mode, onClick = { actions.setTunerMode(mode) }, label = { Text(mode.label, maxLines = 1) })
            }
        }
        FilterChip(
            selected = t.mode == TunerMode.GUITAR_COMPENSATED,
            onClick = { actions.setTunerMode(TunerMode.GUITAR_COMPENSATED) },
            label = { Text(TunerMode.GUITAR_COMPENSATED.label) },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Diapason : ${tunerReferenceHz(t.referencePitch)} Hz", modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { actions.setTunerReference(t.referencePitch - 1) }, enabled = t.referencePitch > 0) { Text("−") }
            Spacer(Modifier.padding(horizontal = 4.dp))
            OutlinedButton(onClick = { actions.setTunerReference(t.referencePitch + 1) }, enabled = t.referencePitch < 20) { Text("+") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Couper le son pendant l'accord", modifier = Modifier.weight(1f))
            Switch(checked = t.muted, onCheckedChange = actions.setTunerMuted)
        }
    }
}

/** Barre de justesse : le repère se place entre −50 et +50 cents ; [cents] null = pas de note. */
@Composable
private fun CentsBar(cents: Int?) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val centre = MaterialTheme.colorScheme.primary
    val good = androidx.compose.ui.graphics.Color(0xFF3FA34D)
    val warn = MaterialTheme.colorScheme.error
    Canvas(Modifier.fillMaxWidth().height(56.dp)) {
        val w = size.width
        val h = size.height
        drawRect(track, Offset(0f, h / 2 - 3f), Size(w, 6f))
        drawRect(centre, Offset(w / 2 - 2f, 4f), Size(4f, h - 8f))
        if (cents != null) {
            val x = w / 2 + (cents.coerceIn(-50, 50) / 50f) * (w / 2)
            drawCircle(if (abs(cents) <= 5) good else warn, radius = 16f, center = Offset(x, h / 2))
        }
    }
}
