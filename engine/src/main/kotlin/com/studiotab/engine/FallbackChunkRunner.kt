package com.studiotab.engine

import java.io.Closeable
import java.io.IOException
import kotlin.math.abs

/**
 * Passe les segments dans le modèle et vérifie ce qu'il rend. Si le résultat est inutilisable (valeurs non numériques,
 * ou silence alors que le morceau n'est pas silencieux), on recharge le modèle avec le réglage suivant de la liste.
 * Si plus aucun réglage ne marche, on s'arrête avec une erreur claire plutôt que d'écrire des pistes muettes.
 */
class FallbackChunkRunner(
    private val candidates: List<Candidate>,
    private val segment: Int = Htdemucs.SEGMENT,
    private val log: (String) -> Unit = {},
) : ChunkRunner, Closeable {

    class Candidate(val name: String, val create: () -> ChunkRunner)

    private var index = 0
    private var current: ChunkRunner? = null
    private var validated = false
    private val problems = mutableListOf<String>()

    /** Nom du réglage qui fonctionne (utile pour les journaux). */
    val selected: String get() = candidates[index].name

    override fun run(input: FloatArray, output: FloatArray) {
        while (true) {
            val runner = current ?: candidates[index].create().also { current = it }
            val problem = try {
                runner.run(input, output)
                check(input, output)
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            if (problem == null) return

            val line = "${candidates[index].name} : $problem [${describe(input)}]"
            problems += line
            log("Réglage du modèle rejeté — $line")
            runCatching { (current as? Closeable)?.close() }
            current = null
            if (validated || index + 1 >= candidates.size) {
                throw IOException("le modèle d'IA ne produit pas de son valable sur ce téléphone (${problems.joinToString(" ; ")})")
            }
            index++
        }
    }

    private fun check(input: FloatArray, output: FloatArray): String? {
        var peak = 0f
        val n = Htdemucs.STEM_COUNT * 2 * segment
        for (i in 0 until n) {
            val v = output[i]
            if (!v.isFinite()) return "valeurs non numériques en sortie"
            val a = abs(v)
            if (a > peak) peak = a
        }
        if (!validated) {
            var inPeak = 0f
            for (i in 0 until 2 * segment) {
                val a = abs(input[i])
                if (a > inPeak) inPeak = a
            }
            // Un segment vraiment silencieux ne prouve rien : on attend un segment avec du son.
            if (inPeak > INPUT_AUDIBLE) {
                if (peak <= OUTPUT_SILENT) return "sortie silencieuse alors que l'entrée ne l'est pas (entrée $inPeak)"
                validated = true
            }
        }
        return null
    }

    /** Résumé de l'entrée, pour savoir si le défaut vient de l'audio décodé ou du modèle. */
    private fun describe(input: FloatArray): String {
        var bad = 0
        var peak = 0f
        for (i in 0 until 2 * segment) {
            val v = input[i]
            if (!v.isFinite()) bad++ else if (abs(v) > peak) peak = abs(v)
        }
        return "entrée : crête ${"%.3f".format(java.util.Locale.ROOT, peak)}, $bad valeur(s) invalide(s)"
    }

    override fun close() {
        runCatching { (current as? Closeable)?.close() }
        current = null
    }

    private companion object {
        const val INPUT_AUDIBLE = 1e-3f
        const val OUTPUT_SILENT = 1e-6f
    }
}
