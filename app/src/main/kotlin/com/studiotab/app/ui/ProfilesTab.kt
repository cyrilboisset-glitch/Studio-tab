package com.studiotab.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.studiotab.app.plugpro.PlugProUi
import com.studiotab.app.profiles.ProfileItem
import com.studiotab.app.profiles.ProfilesUi
import com.studiotab.engine.plugpro.SongMatch
import kotlinx.coroutines.launch

class ProfileActions(
    val importText: (String) -> Unit,
    val importUri: (Uri) -> Unit,
    val exportText: (Set<String>?) -> String?,
    val exportDraftText: (String) -> String?,
    val exportToUri: (Uri, String) -> Unit,
    val saveDraftAs: (String) -> Unit,
    val delete: (String) -> Unit,
    val load: (String) -> Boolean,
    val clearReport: () -> Unit,
    val clearMessage: () -> Unit,
)

internal fun clipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Presets Studio Tab", text))
}

/** Onglet « Profils » : importer des presets en JSON, les garder, les exporter, les charger dans l'éditeur. */
@Composable
internal fun ProfilesTab(
    ui: ProfilesUi,
    plug: PlugProUi,
    snackbar: SnackbarHostState,
    actions: ProfileActions,
    songNames: Set<String>,
    onLoaded: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pasteOpen by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var saveOpen by remember { mutableStateOf(false) }
    var saveName by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<ProfileItem?>(null) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    var pendingName by remember { mutableStateOf("presets.json") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) actions.importUri(uri)
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = pendingExport
        if (uri != null && text != null) actions.exportToUri(uri, text)
        pendingExport = null
    }

    fun copy(text: String?, what: String) {
        if (text == null) { scope.launch { snackbar.showSnackbar("Rien à exporter.") }; return }
        copyToClipboard(context, text)
        scope.launch { snackbar.showSnackbar("$what copié dans le presse-papiers.") }
    }

    fun toFile(text: String?, fileName: String) {
        if (text == null) { scope.launch { snackbar.showSnackbar("Rien à exporter.") }; return }
        pendingExport = text
        pendingName = fileName
        saver.launch(fileName)
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Profils de presets", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Un profil est un preset du Plug Pro gardé dans l'appli, en fichier JSON lisible. " +
                            "Vous pouvez en importer (fichier ou texte collé), en exporter, et en charger un dans l'éditeur. " +
                            "Charger un profil ne touche pas à vos presets : seul le preset réservé change, et seulement si vous confirmez l'enregistrement.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Un profil écrit d'après un artiste donne un son proche, jamais identique : jouez avec l'éditeur pour l'ajuster.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("Importer un fichier", maxLines = 1) }
                OutlinedButton(onClick = { pasteText = ""; pasteOpen = true }, modifier = Modifier.weight(1f)) { Text("Coller du texte", maxLines = 1) }
            }
        }
        item {
            val hasDraft = plug.draft != null
            OutlinedButton(
                onClick = { saveName = ""; saveOpen = true },
                enabled = hasDraft,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (hasDraft) "Garder le preset de l'éditeur comme profil" else "Garder l'éditeur comme profil (connectez le Plug Pro)") }
        }
        if (ui.items.isEmpty()) {
            item {
                Text(
                    "Aucun profil pour l'instant. Importez un fichier JSON ou collez-en le texte.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        } else {
            item { Text("${ui.items.size} profil(s)", style = MaterialTheme.typography.titleSmall) }
            items(ui.items, key = { it.id }) { p ->
                ProfileCard(
                    p,
                    inLibrary = p.song?.let { s -> songNames.any { SongMatch.key(it) == SongMatch.key(s) } },
                    onLoad = { if (actions.load(p.id)) onLoaded() },
                    onCopy = { copy(actions.exportText(setOf(p.id)), "« ${p.name} »") },
                    onFile = { toFile(actions.exportText(setOf(p.id)), "${p.id}.json") },
                    onDelete = { deleting = p },
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { copy(actions.exportText(null), "Les ${ui.items.size} profils") }, modifier = Modifier.weight(1f)) {
                        Text("Tout copier", maxLines = 1)
                    }
                    OutlinedButton(onClick = { toFile(actions.exportText(null), "mes-presets.json") }, modifier = Modifier.weight(1f)) {
                        Text("Tout exporter", maxLines = 1)
                    }
                }
            }
        }
        if (plug.draft != null) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { copy(actions.exportDraftText("Mon preset"), "Le preset de l'éditeur") }) { Text("Copier le preset de l'éditeur") }
                }
            }
        }
    }

    if (pasteOpen) {
        AlertDialog(
            onDismissRequest = { pasteOpen = false },
            title = { Text("Coller des presets (JSON)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        minLines = 6,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Texte JSON") },
                    )
                    TextButton(onClick = { clipboardText(context)?.let { pasteText = it } }) { Text("Coller le presse-papiers") }
                }
            },
            confirmButton = {
                Button(enabled = pasteText.isNotBlank(), onClick = { pasteOpen = false; actions.importText(pasteText) }) { Text("Importer") }
            },
            dismissButton = { TextButton(onClick = { pasteOpen = false }) { Text("Annuler") } },
        )
    }

    if (saveOpen) {
        AlertDialog(
            onDismissRequest = { saveOpen = false },
            title = { Text("Nom du profil") },
            text = {
                OutlinedTextField(
                    value = saveName,
                    onValueChange = { saveName = it.take(80) },
                    singleLine = true,
                    label = { Text("Par exemple : Muse – Hysteria") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(enabled = saveName.isNotBlank(), onClick = { saveOpen = false; actions.saveDraftAs(saveName) }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { saveOpen = false }) { Text("Annuler") } },
        )
    }

    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Supprimer « ${p.name} » ?") },
            text = { Text("Le profil est effacé de l'appli. Votre Plug Pro n'est pas touché. Si vous l'avez exporté, le fichier reste.") },
            confirmButton = { Button(onClick = { deleting = null; actions.delete(p.id) }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } },
        )
    }
}

/** Compte rendu d'un import : ce qui est entré, ou chaque problème avec son chemin. Affiché quel que soit l'écran. */
@Composable
internal fun ImportReportDialog(report: com.studiotab.app.profiles.ImportReport?, onDismiss: () -> Unit) {
    val r = report ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(r.title) },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!r.ok) Text("Corrigez le JSON (ou renvoyez ce message à qui l'a écrit), puis réessayez :", style = MaterialTheme.typography.bodySmall)
                r.lines.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("OK") } },
    )
}

@Composable
private fun ProfileCard(p: ProfileItem, inLibrary: Boolean?, onLoad: () -> Unit, onCopy: () -> Unit, onFile: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(p.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                (p.instrument?.let { "$it · " } ?: "") + p.summary,
                style = MaterialTheme.typography.bodySmall,
            )
            p.song?.let {
                val slot = SongMatch.slotOf(p.instrument)
                Text(
                    "Morceau : $it" + when {
                        slot == null -> " (sans instrument « guitare » ou « basse » : pas rattaché tout seul)"
                        inLibrary == true -> " · dans la bibliothèque, rattaché à la ${slot}"
                        else -> " · pas encore dans la bibliothèque (rattaché dès qu'il y sera, sous ce nom exact)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            p.notes?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 5, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onLoad, modifier = Modifier.weight(1f)) { Text("Charger", maxLines = 1) }
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) { Text("Exporter", maxLines = 1) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Copier le JSON") }, onClick = { menu = false; onCopy() })
                        DropdownMenuItem(text = { Text("Enregistrer en fichier") }, onClick = { menu = false; onFile() })
                    }
                }
                TextButton(onClick = onDelete) { Text("Supprimer", maxLines = 1) }
            }
        }
    }
}
