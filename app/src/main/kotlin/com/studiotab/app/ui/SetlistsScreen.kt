package com.studiotab.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.studiotab.app.domain.Song
import com.studiotab.app.setlists.SetlistsUi
import com.studiotab.engine.practice.Setlist

class SetlistActions(
    val create: (String) -> String?,
    val rename: (String, String) -> Unit,
    val delete: (String) -> Unit,
    val add: (listId: String, base: String) -> Unit,
    val remove: (listId: String, base: String) -> Unit,
    val move: (listId: String, index: Int, delta: Int) -> Unit,
    val setAutoAdvance: (Boolean) -> Unit,
    /** Ouvre la liste dans le lecteur, à partir de [from] (null : le début) ; [stage] : en mode scène. */
    val play: (listId: String, from: String?, stage: Boolean) -> Unit,
    val prepareAll: (List<String>) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetlistsScreen(
    ui: SetlistsUi,
    songs: List<Song>,
    openId: String?,
    preparationLabel: (String) -> String?,
    snackbar: SnackbarHostState,
    actions: SetlistActions,
    onOpen: (String?) -> Unit,
    onHome: (HomeTab) -> Unit,
) {
    val open = ui.lists.firstOrNull { it.id == openId }
    var naming by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(open?.name ?: "Listes de morceaux", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (open != null) {
                        IconButton(onClick = { onOpen(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                    }
                },
            )
        },
        bottomBar = { HomeBar(HomeTab.LISTS, onHome) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (open == null) {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Button(onClick = { naming = true }, modifier = Modifier.fillMaxWidth()) { Text("Nouvelle liste") }
                }
                if (ui.lists.isEmpty()) {
                    item {
                        Text(
                            "Une liste enchaîne les morceaux d'une répétition ou d'un concert : on passe de l'un à l'autre " +
                                "d'un bouton ou à la pédale, et le preset du Plug Pro suit le morceau.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(ui.lists, key = { _, l -> l.id }) { _, list ->
                    Card(Modifier.fillMaxWidth().clickable { onOpen(list.id) }) {
                        Column(Modifier.padding(16.dp)) {
                            Text(list.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (list.songs.size == 1) "1 morceau" else "${list.songs.size} morceaux",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        } else {
            SetlistDetail(open, ui.autoAdvance, songs, preparationLabel, actions, onOpen, Modifier.padding(padding))
        }
    }
    if (naming) {
        NameDialog("Nouvelle liste", "", "Créer", onDismiss = { naming = false }) { name ->
            naming = false
            actions.create(name)?.let(onOpen)
        }
    }
}

@Composable
private fun SetlistDetail(
    list: Setlist,
    autoAdvance: Boolean,
    songs: List<Song>,
    preparationLabel: (String) -> String?,
    actions: SetlistActions,
    onOpen: (String?) -> Unit,
    modifier: Modifier,
) {
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val byBase = remember(songs) { songs.associateBy { it.baseName } }
    val playable = list.songs.filter { byBase[it]?.hasStems == true }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { actions.play(list.id, null, false) }, enabled = playable.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        Text("Jouer la liste")
                    }
                    Button(onClick = { actions.play(list.id, null, true) }, enabled = playable.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        Text("Mode scène")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(checked = autoAdvance, onCheckedChange = actions.setAutoAdvance)
                    Text(
                        "À la fin d'un morceau, charger le suivant (il attend que vous lanciez la lecture)",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("Ajouter des morceaux") }
                if (playable.isNotEmpty()) {
                    OutlinedButton(onClick = { actions.prepareAll(playable) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Préparer tous les morceaux pour le lecteur")
                    }
                }
            }
        }
        itemsIndexed(list.songs, key = { _, base -> base }) { index, base ->
            val song = byBase[base]
            Card(Modifier.fillMaxWidth().clickable(enabled = song?.hasStems == true) { actions.play(list.id, base, false) }) {
                Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song?.title ?: base, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        val note = when {
                            song == null -> "Introuvable dans la bibliothèque"
                            !song.hasStems -> "Pistes non séparées : sauté à la lecture"
                            else -> listOfNotNull(song.artist, preparationLabel(base)).joinToString(" · ")
                        }
                        Text(note, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { actions.move(list.id, index, -1) }, enabled = index > 0) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Monter")
                    }
                    IconButton(onClick = { actions.move(list.id, index, 1) }, enabled = index < list.songs.lastIndex) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Descendre")
                    }
                    IconButton(onClick = { actions.remove(list.id, base) }) { Icon(Icons.Default.Close, contentDescription = "Retirer de la liste") }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { renaming = true }) { Text("Renommer la liste") }
                TextButton(onClick = { deleting = true }) { Text("Supprimer la liste") }
            }
        }
    }

    if (adding) {
        AddSongsDialog(songs.filter { it.baseName !in list.songs }, onDismiss = { adding = false }) { chosen ->
            adding = false
            chosen.forEach { actions.add(list.id, it) }
        }
    }
    if (renaming) {
        NameDialog("Renommer la liste", list.name, "Renommer", onDismiss = { renaming = false }) {
            renaming = false
            actions.rename(list.id, it)
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Supprimer « ${list.name} » ?") },
            text = { Text("Seule la liste est supprimée : vos morceaux restent dans la bibliothèque.") },
            confirmButton = { TextButton(onClick = { deleting = false; onOpen(null); actions.delete(list.id) }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Annuler") } },
        )
    }
}

@Composable
internal fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom") }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun AddSongsDialog(candidates: List<Song>, onDismiss: () -> Unit, onConfirm: (List<String>) -> Unit) {
    // L'ordre des coches est l'ordre d'ajout à la liste.
    var chosen by remember { mutableStateOf(emptyList<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter des morceaux") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                if (candidates.isEmpty()) Text("Tous vos morceaux sont déjà dans la liste.")
                for (song in candidates) {
                    val base = song.baseName
                    val toggle = { chosen = if (base in chosen) chosen - base else chosen + base }
                    Row(Modifier.fillMaxWidth().clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = base in chosen, onCheckedChange = { toggle() })
                        Column {
                            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (song.hasStems) song.artist else "${song.artist} · pistes non séparées",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(chosen) }, enabled = chosen.isNotEmpty()) { Text("Ajouter (${chosen.size})") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
