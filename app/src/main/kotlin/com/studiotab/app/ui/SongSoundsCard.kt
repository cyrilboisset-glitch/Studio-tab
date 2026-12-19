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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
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
    /** Colle un JSON pour ce morceau et cet instrument : gardé pour le morceau, même sans Plug Pro. */
    val paste: (base: String, slot: String, text: String) -> Unit,
    /** Instrument que l'on joue sur ce morceau : « guitare », « basse », ou null pour automatique. */
    val setPlayed: (base: String, slot: String?) -> Unit,
    val setAutoSend: (Boolean) -> Unit,
)

private fun slotTitle(slot: String) = if (slot == SongMatch.BASS) "Basse" else "Guitare"

/** Les presets Plug Pro de ce morceau : un pour la guitare, un pour la basse. */
@Composable
internal fun SongSoundsCard(sounds: SongSounds.Ui, actions: SoundActions, showTarget: Boolean) {
    val base = sounds.base ?: return
    var choosing by remember { mutableStateOf<String?>(null) }
    var pasting by remember { mutableStateOf<String?>(null) }
    var pasteText by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Sons du Plug Pro pour ce morceau", style = MaterialTheme.typography.titleSmall)
            Text(
                "Collez le JSON d'un preset pour la guitare et un pour la basse : ils sont gardés pour ce morceau, " +
                    "même sans Plug Pro branché, et envoyés au Plug Pro quand vous ouvrez le lecteur.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                        Button(onClick = { pasteText = ""; pasting = slot }, modifier = Modifier.weight(1f)) {
                            Text(if (pick == null) "Coller le JSON" else "Remplacer (JSON)", maxLines = 1)
                        }
                        OutlinedButton(onClick = { choosing = slot }, modifier = Modifier.weight(1f)) {
                            Text("Mes profils…", maxLines = 1)
                        }
                    }
                    if (pick != null) {
                        TextButton(onClick = { actions.load(pick.item.id) }) { Text("Charger dans le Plug Pro maintenant") }
                    }
                }
            }
            Text("Je joue sur ce morceau", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = sounds.played == null, onClick = { actions.setPlayed(base, null) }, label = { Text("Automatique") })
                FilterChip(selected = sounds.played == SongMatch.GUITAR, onClick = { actions.setPlayed(base, SongMatch.GUITAR) }, label = { Text("Guitare") })
                FilterChip(selected = sounds.played == SongMatch.BASS, onClick = { actions.setPlayed(base, SongMatch.BASS) }, label = { Text("Basse") })
            }
            if (sounds.played == null) {
                Text(
                    "Automatique : si vous coupez la basse dans le mix, c'est le preset basse qui part ; si vous coupez la guitare, le preset guitare ; sinon la guitare.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = sounds.autoSend, onCheckedChange = actions.setAutoSend)
                Text("Envoyer le preset au Plug Pro quand j'ouvre le lecteur", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
            if (showTarget) {
                val t = sounds.target
                Text(
                    when {
                        t == null -> "Aucun preset à envoyer pour ce morceau."
                        !sounds.autoSend -> "Envoi automatique coupé : touchez « Charger » pour envoyer le preset ${t}."
                        else -> "Envoyé au Plug Pro à l'ouverture : preset ${t} « ${sounds.picks[t]?.item?.name} »."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                "L'envoi se fait en direct, sans rien enregistrer dans le Plug Pro. " +
                    "Pour garder un son dans l'appareil, ouvrez l'éditeur et enregistrez dans le preset réservé.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = actions.openEditor) { Text("Ouvrir l'éditeur du Plug Pro") }
        }
    }

    pasting?.let { slot ->
        AlertDialog(
            onDismissRequest = { pasting = null },
            title = { Text("Preset ${slotTitle(slot).lowercase()} : coller le JSON") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        minLines = 6,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Texte JSON") },
                    )
                    TextButton(onClick = { clipboardText(context)?.let { pasteText = it } }) { Text("Coller le presse-papiers") }
                    if (sounds.picks[slot] != null) {
                        Text("Le preset actuel reste dans vos profils : il n'est pas effacé.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(enabled = pasteText.isNotBlank(), onClick = { pasting = null; actions.paste(base, slot, pasteText) }) {
                    Text("Enregistrer pour ce morceau")
                }
            },
            dismissButton = { TextButton(onClick = { pasting = null }) { Text("Annuler") } },
        )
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
