package com.studiotab.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.studiotab.app.UiEvent
import com.studiotab.app.data.importing.ImportCandidate
import com.studiotab.app.data.inbox.FolderChoice
import com.studiotab.app.domain.ConflictMode
import com.studiotab.app.domain.Naming
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StatusPill(text: String, highlighted: Boolean) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

fun formatSize(bytes: Long): String = when {
    bytes < 0 -> ""
    bytes >= 1_000_000 -> String.format(Locale.FRANCE, "%.1f Mo", bytes / 1_000_000.0)
    else -> String.format(Locale.FRANCE, "%d Ko", bytes / 1_000)
}

fun formatDate(epochSeconds: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.FRANCE).format(Date(epochSeconds * 1000))

/**
 * Tente d'ouvrir un dossier dans un gestionnaire de fichiers (3 méthodes successives).
 * Retourne false si aucune ne fonctionne : l'appli affiche alors le contenu elle-même.
 */
fun tryOpenFolder(context: Context, event: UiEvent.OpenFolder): Boolean {
    val attempts = listOf(
        Intent("android.provider.action.BROWSE", event.documentUri),
        Intent(Intent.ACTION_VIEW).setDataAndType(event.documentUri, DocumentsContract.Document.MIME_TYPE_DIR),
        Intent(Intent.ACTION_VIEW).setDataAndType(event.treeDocumentUri, DocumentsContract.Document.MIME_TYPE_DIR),
    )
    for (intent in attempts) {
        try {
            context.startActivity(intent)
            return true
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    return false
}

/** Secours quand aucun gestionnaire de fichiers ne sait ouvrir le dossier : on liste son contenu. */
@Composable
fun FolderContentsDialog(event: UiEvent.OpenFolder, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(event.label) },
        text = {
            if (event.names.isEmpty()) {
                Text("Ce dossier est vide pour le moment.")
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(event.names) { Text(it, modifier = Modifier.padding(vertical = 4.dp)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

/** Fenêtre d'import : artiste et titre modifiables, avec gestion des doublons. */
@Composable
fun ImportDialog(
    candidate: ImportCandidate,
    position: Int,
    total: Int,
    existingBases: Set<String>,
    busy: Boolean,
    onImport: (artist: String, title: String, mode: ConflictMode) -> Unit,
    onSkip: () -> Unit,
) {
    var artist by remember(candidate.key) { mutableStateOf(candidate.artist) }
    var title by remember(candidate.key) { mutableStateOf(candidate.title) }
    val base = Naming.baseName(artist, title)
    val clash = base.lowercase() in existingBases

    AlertDialog(
        onDismissRequest = { if (!busy) onSkip() },
        title = { Text(if (total > 1) "Importer ($position/$total)" else "Importer un morceau") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(candidate.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(artist, { artist = it }, label = { Text("Artiste") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(title, { title = it }, label = { Text("Titre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Sera enregistré : $base.${candidate.ext}", style = MaterialTheme.typography.bodyMedium)
                if (clash) {
                    Text(
                        "Un morceau portant ce nom existe déjà dans « 1 Sources ».",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            if (clash) {
                Row {
                    TextButton(enabled = !busy, onClick = { onImport(artist, title, ConflictMode.REPLACE) }) { Text("Remplacer") }
                    TextButton(enabled = !busy, onClick = { onImport(artist, title, ConflictMode.KEEP_BOTH) }) { Text("Garder les deux") }
                }
            } else {
                TextButton(enabled = !busy, onClick = { onImport(artist, title, ConflictMode.SKIP) }) {
                    Text(if (busy) "Copie…" else "Importer")
                }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onSkip) { Text("Annuler") } },
    )
}

@Composable
fun RenameDialog(
    initialArtist: String,
    initialTitle: String,
    onConfirm: (artist: String, title: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var artist by remember { mutableStateOf(initialArtist) }
    var title by remember { mutableStateOf(initialTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renommer le morceau") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(artist, { artist = it }, label = { Text("Artiste") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(title, { title = it }, label = { Text("Titre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Nouveau nom : ${Naming.baseName(artist, title)}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Le fichier source et les dossiers de pistes et de tablatures de ce morceau sont renommés.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(artist, title) }) { Text("Renommer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
fun InboxFoldersDialog(
    choices: List<FolderChoice>,
    onSave: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember { mutableStateOf(choices.filter { it.selected }.map { it.path }.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dossiers à surveiller") },
        text = {
            if (choices.isEmpty()) {
                Text("Aucun fichier audio trouvé sur le téléphone. Vérifiez l'autorisation d'accès aux fichiers audio.")
            } else {
                Column {
                    Text(
                        "Dossiers contenant de l'audio, les plus récents en premier. Les sous-dossiers sont inclus.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        items(choices, key = { it.path }) { choice ->
                            val checked = choice.path in selected
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selected = if (checked) selected - choice.path else selected + choice.path },
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
                                Column {
                                    Text(choice.path)
                                    if (choice.count > 0) {
                                        Text(
                                            "${choice.count} fichier(s) audio",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(selected) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

