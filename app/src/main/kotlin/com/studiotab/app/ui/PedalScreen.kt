package com.studiotab.app.ui

import android.view.KeyEvent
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
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.studiotab.app.pedal.PedalUi
import com.studiotab.engine.practice.PedalAction
import com.studiotab.engine.practice.PedalMap

private fun keyName(code: Int): String = when (code) {
    PedalMap.KEY_PAGE_DOWN -> "Page suivante"
    PedalMap.KEY_PAGE_UP -> "Page précédente"
    PedalMap.KEY_UP -> "Flèche haut"
    PedalMap.KEY_DOWN -> "Flèche bas"
    PedalMap.KEY_LEFT -> "Flèche gauche"
    PedalMap.KEY_RIGHT -> "Flèche droite"
    PedalMap.KEY_SPACE -> "Espace"
    PedalMap.KEY_ENTER -> "Entrée"
    PedalMap.KEY_MEDIA_PLAY_PAUSE -> "Média lecture/pause"
    PedalMap.KEY_MEDIA_PLAY -> "Média lecture"
    PedalMap.KEY_MEDIA_PAUSE -> "Média pause"
    PedalMap.KEY_MEDIA_NEXT -> "Média suivant"
    PedalMap.KEY_MEDIA_PREVIOUS -> "Média précédent"
    else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").replace('_', ' ')
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PedalScreen(
    ui: PedalUi,
    onBack: () -> Unit,
    onConfiguring: (Boolean) -> Unit,
    onLearn: (PedalAction?) -> Unit,
    onClear: (PedalAction) -> Unit,
    onReset: () -> Unit,
) {
    DisposableEffect(Unit) {
        onConfiguring(true)
        onDispose { onConfiguring(false) }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pédale Bluetooth") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Appairez d'abord la pédale dans les réglages Bluetooth d'Android, en mode « clavier » ou « tourne-pages » : " +
                    "elle envoie alors des touches. Les pédales qui n'envoient que du MIDI ne sont pas reconnues. " +
                    "Elle agit dans le lecteur, le mode scène et la tablature, avec l'appli à l'écran.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                ui.lastKey?.let { "Dernière touche reçue : ${keyName(it)} (${ui.map.action(it)?.label ?: "aucune action"})" }
                    ?: "Appuyez sur la pédale : la touche reçue s'affiche ici.",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            for (action in PedalAction.entries) {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(action.label, style = MaterialTheme.typography.titleMedium)
                        Text(action.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val keys = ui.map.keysOf(action)
                        Text(
                            if (keys.isEmpty()) "Aucune touche." else keys.joinToString(", ") { keyName(it) },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (ui.learning == action) {
                                Button(onClick = { onLearn(null) }) { Text("Appuyez sur la pédale… (annuler)") }
                            } else {
                                OutlinedButton(onClick = { onLearn(action) }) { Text("Apprendre une touche") }
                                if (keys.isNotEmpty()) TextButton(onClick = { onClear(action) }) { Text("Effacer") }
                            }
                        }
                    }
                }
            }
            OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) { Text("Revenir au réglage de départ") }
        }
    }
}
