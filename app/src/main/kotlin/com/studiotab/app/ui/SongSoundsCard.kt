package com.studiotab.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.studiotab.app.profiles.ProfileItem
import com.studiotab.app.profiles.ProfileStore
import com.studiotab.app.profiles.SongSounds
import com.studiotab.engine.plugpro.SongMatch

class SoundActions(
    /** Charge le profil dans l'éditeur du Plug Pro (on l'entend tout de suite, rien n'est enregistré dans l'appareil). */
    val load: (profileId: String) -> Unit,
    /** Choisit le profil du morceau pour « guitare » ou « basse » ; id null : choix automatique, [ProfileStore.NONE] : aucun. */
    val choose: (base: String, slot: String, id: String?) -> Unit,
    val openEditor: () -> Unit,
)

private fun slotTitle(slot: String) = if (slot == SongMatch.BASS) "Basse" else "Guitare"

/** Les presets Plug Pro de ce morceau : un pour la guitare, un pour la basse. */
@Composable
internal fun SongSoundsCard(sounds: SongSounds.Ui, actions: SoundActions) {
    val base = sounds.base ?: return
    var choosing by remember { mutableStateOf<String?>(null) }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Sons du Plug Pro pour ce morceau", style = MaterialTheme.typography.titleSmall)
            for (slot in SongMatch.SLOTS) {
                val pick = sounds.picks[slot]
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(slotTitle(slot), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    if (pick == null) {
                        Text("Aucun preset choisi.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text(pick.item.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            pick.item.summary + if (pick.pinned) " · choisi à la main" else " · trouvé par le nom du morceau",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        pick.item.notes?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (pick != null) {
                            Button(onClick = { actions.load(pick.item.id) }, modifier = Modifier.weight(1f)) { Text("Charger", maxLines = 1) }
                        }
                        OutlinedButton(onClick = { choosing = slot }, modifier = Modifier.weight(1f)) {
                            Text(if (pick == null) "Choisir…" else "Changer…", maxLines = 1)
                        }
                    }
                }
            }
            Text(
                "Charger envoie le son au Plug Pro tout de suite, sans rien enregistrer dedans. " +
                    "Pour le garder, ouvrez l'éditeur et enregistrez dans le preset réservé.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = actions.openEditor) { Text("Ouvrir l'éditeur du Plug Pro") }
        }
    }

    choosing?.let { slot ->
        val current = sounds.picks[slot]
        // D'abord les profils de cet instrument, puis les autres.
        val sorted = sounds.items.sortedWith(
            compareByDescending<ProfileItem> { SongMatch.slotOf(it.instrument) == slot }.thenBy { it.name.lowercase() },
        )
        AlertDialog(
            onDismissRequest = { choosing = null },
            title = { Text("${slotTitle(slot)} : quel preset ?") },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    if (sorted.isEmpty()) {
                        Text("Aucun profil. Importez-en dans l'écran Plug Pro, onglet Profils.", style = MaterialTheme.typography.bodyMedium)
                    }
                    for (p in sorted) {
                        TextButton(
                            onClick = { actions.choose(base, slot, p.id); choosing = null },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(p.name + if (current?.item?.id == p.id) "  ✓" else "", maxLines = 1)
                                Text(
                                    listOfNotNull(p.instrument, p.song).joinToString(" · ").ifEmpty { p.summary },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    TextButton(onClick = { actions.choose(base, slot, ProfileStore.NONE); choosing = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("Aucun preset pour ce morceau")
                    }
                    if (current?.pinned == true) {
                        TextButton(onClick = { actions.choose(base, slot, null); choosing = null }, modifier = Modifier.fillMaxWidth()) {
                            Text("Revenir au choix automatique (par le nom du morceau)")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosing = null }) { Text("Fermer") } },
        )
    }
}
