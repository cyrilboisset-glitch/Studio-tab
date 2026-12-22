package com.studiotab.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.studiotab.app.domain.Song
import com.studiotab.app.profiles.ProfileItem
import com.studiotab.app.profiles.SongSounds
import com.studiotab.engine.plugpro.PresetFile
import com.studiotab.engine.plugpro.SongMatch
import com.studiotab.engine.plugpro.summaryLine
import com.studiotab.engine.practice.CatalogSong
import com.studiotab.engine.practice.PresetCatalog

private const val CATALOG_WARNING =
    "Ces réglages sont des points de départ composés d'après la connaissance du matériel des artistes. " +
        "Ils n'ont pas été vérifiés à l'oreille : ajustez-les avec votre instrument."

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    songs: List<Song>,
    profiles: List<ProfileItem>,
    snackbar: SnackbarHostState,
    onAdd: (preset: PresetFile, base: String?) -> Unit,
    onHome: (HomeTab) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    // Pour chaque entrée du catalogue, le morceau de la bibliothèque qui lui correspond.
    val inLibrary = remember(songs) {
        songs.flatMap { s -> PresetCatalog.forSong(s.baseName).map { it.base to s.baseName } }.toMap()
    }
    // Les morceaux que vous avez d'abord.
    val results = remember(query, inLibrary) { PresetCatalog.search(query).sortedBy { if (it.base in inLibrary) 0 else 1 } }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Catalogue de sons") }) },
        bottomBar = { HomeBar(HomeTab.CATALOG, onHome) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Groupe ou morceau") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(CATALOG_WARNING, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (results.isEmpty()) {
                    item { Text("Rien à ce nom dans le catalogue. Vous pouvez toujours coller un preset sur la fiche du morceau.") }
                }
                items(results, key = { it.base }) { entry -> CatalogCard(entry, inLibrary[entry.base], profiles, onAdd) }
            }
        }
    }
}

@Composable
private fun CatalogCard(entry: CatalogSong, base: String?, profiles: List<ProfileItem>, onAdd: (PresetFile, String?) -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleMedium)
            Text(entry.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (base != null) StatusPill("Dans votre bibliothèque", highlighted = true)
            for (preset in entry.presets) {
                val added = profiles.any { SongSounds.sameName(it.name, preset.name) && it.song == (base ?: preset.song) }
                CatalogPreset(
                    preset,
                    button = when {
                        added -> "Ajouté à vos profils"
                        base != null -> "Utiliser pour ce morceau"
                        else -> "Ajouter à mes profils"
                    },
                    enabled = !added,
                    onClick = { onAdd(preset, base) },
                )
            }
        }
    }
}

/** Un preset du catalogue : l'instrument, la chaîne d'effets, la note (à la demande) et un bouton. */
@Composable
internal fun CatalogPreset(preset: PresetFile, button: String, enabled: Boolean, onClick: () -> Unit) {
    var details by rememberSaveable(preset.name, preset.song) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            if (SongMatch.slotOf(preset.instrument) == SongMatch.BASS) "Basse" else "Guitare",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(preset.preset.summaryLine(), style = MaterialTheme.typography.bodySmall)
        if (details) preset.notes?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onClick, enabled = enabled) { Text(button) }
            TextButton(onClick = { details = !details }) { Text(if (details) "Masquer la note" else "Voir la note") }
        }
    }
}
