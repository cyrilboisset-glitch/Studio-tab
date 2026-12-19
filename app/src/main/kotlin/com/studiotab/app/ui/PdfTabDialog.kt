package com.studiotab.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.studiotab.app.tabs.PdfDraft
import com.studiotab.app.tabs.PdfPhase

/** Actions de la conversion d'un PDF de tablature. */
class PdfActions(
    val onPick: (android.net.Uri) -> Unit,
    val setSignature: (Int, Int) -> Unit,
    val setTempo: (Int) -> Unit,
    val onSave: () -> Unit,
    val onCancel: () -> Unit,
)

private val SIGNATURES = listOf(4 to 4, 3 to 4, 2 to 4, 6 to 8, 12 to 8, 5 to 4, 7 to 8)

/** Fenêtre qui suit la conversion : lecture, résultat (avec les réglages à corriger), échec. */
@Composable
fun PdfConversionDialog(draft: PdfDraft, replacesExisting: Boolean, actions: PdfActions) {
    AlertDialog(
        onDismissRequest = { if (draft.phase != PdfPhase.READING) actions.onCancel() },
        title = { Text("Convertir « ${draft.fileName} »") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (draft.phase) {
                    PdfPhase.READING -> {
                        Text("Lecture du PDF sur le téléphone…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    PdfPhase.FAILED -> Text(draft.error ?: "Ce PDF n'a pas pu être converti.")
                    PdfPhase.READY -> Ready(draft, replacesExisting, actions)
                }
            }
        },
        confirmButton = {
            if (draft.phase == PdfPhase.READY) TextButton(onClick = actions.onSave) { Text("Enregistrer et ouvrir") }
            else if (draft.phase == PdfPhase.FAILED) TextButton(onClick = actions.onCancel) { Text("Fermer") }
        },
        dismissButton = {
            if (draft.phase != PdfPhase.FAILED) TextButton(onClick = actions.onCancel) { Text("Annuler") }
        },
    )
}

@Composable
private fun Ready(draft: PdfDraft, replacesExisting: Boolean, actions: PdfActions) {
    val report = draft.report ?: return
    Text(
        "${report.measures} mesures, ${report.notes} notes. Pistes : ${report.tracks.joinToString(", ")}.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        "Le rythme est deviné d'après l'espacement des notes dans le PDF : c'est une première version à vérifier, " +
            "surtout pour les durées. Rien n'est inventé : une note absente du PDF reste absente.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Text(
        "Signature : ${report.signature}" + if (report.signatureFromPdf) " (lue dans le PDF)" else "",
        style = MaterialTheme.typography.titleSmall,
    )
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((n, d) in SIGNATURES) {
            FilterChip(
                selected = report.signature == "$n/$d",
                onClick = { actions.setSignature(n, d) },
                label = { Text("$n/$d") },
            )
        }
    }

    Text(
        "Tempo : ${report.tempo} BPM" + if (report.tempoFromPdf) " (lu dans le PDF)" else "",
        style = MaterialTheme.typography.titleSmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for (delta in listOf(-10, -1, 1, 10)) {
            OutlinedButton(onClick = { actions.setTempo(report.tempo + delta) }) { Text(if (delta > 0) "+$delta" else "$delta") }
        }
    }

    for (w in report.warnings) {
        Text("• $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (replacesExisting) {
        Text(
            "Enregistrer remplace la tablature actuelle de ce morceau.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
