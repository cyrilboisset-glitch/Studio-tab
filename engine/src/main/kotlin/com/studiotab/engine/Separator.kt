package com.studiotab.engine

/**
 * Exécute le modèle sur un segment.
 * @param input  [2][segment] à plat : canal gauche puis canal droit.
 * @param output [6][2][segment] à plat, dans l'ordre de [Htdemucs.SOURCES].
 */
interface ChunkRunner {
    fun run(input: FloatArray, output: FloatArray)
}

class SeparationCancelled : RuntimeException("Séparation annulée")

/**
 * Sépare un morceau entier : découpe en segments de 7,8 s qui se recouvrent de 25 %, passe chacun dans le modèle,
 * puis raccorde les segments par fondu enchaîné linéaire. La somme des deux fenêtres vaut 1 sur toute la zone de
 * recouvrement : aucune normalisation n'est nécessaire. Les pistes terminées sont écrites au fur et à mesure,
 * la mémoire ne dépend donc pas de la durée du morceau.
 */
class Separator(
    private val runner: ChunkRunner,
    private val segment: Int = Htdemucs.SEGMENT,
    private val stems: Int = Htdemucs.STEM_COUNT,
) {
    private val overlap = segment / 4
    private val stride = segment - overlap

    /** Nombre de segments nécessaires pour [frames] échantillons. */
    fun chunkCount(frames: Long): Int =
        if (frames <= segment) 1 else (((frames - segment) + stride - 1) / stride).toInt() + 1

    /**
     * @param sinks une destination par piste, dans l'ordre du modèle.
     * @param onChunk appelé après chaque segment : (segments terminés, total).
     * @param isCancelled interrogé avant chaque segment.
     */
    fun separate(
        source: PcmSource,
        sinks: List<StemSink>,
        onChunk: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ) {
        require(sinks.size == stems) { "Il faut $stems destinations, reçu ${sinks.size}" }
        val total = source.frames
        val chunks = chunkCount(total)

        val left = FloatArray(segment)
        val right = FloatArray(segment)
        val input = FloatArray(2 * segment)
        val output = FloatArray(stems * 2 * segment)
        // Cumul des segments : positions 0..segment du segment courant.
        val acc = FloatArray(stems * 2 * segment)
        val outL = FloatArray(segment)
        val outR = FloatArray(segment)

        for (i in 0 until chunks) {
            if (isCancelled()) throw SeparationCancelled()
            val start = i.toLong() * stride
            val first = i == 0
            val last = i == chunks - 1

            source.read(start, segment, left, right)
            System.arraycopy(left, 0, input, 0, segment)
            System.arraycopy(right, 0, input, segment, segment)
            runner.run(input, output)

            // Fenêtre : montée sur les `overlap` premiers échantillons (sauf 1er segment), descente sur les derniers (sauf dernier).
            for (j in 0 until stems * 2) {
                val base = j * segment
                for (n in 0 until segment) {
                    var w = 1f
                    if (!first && n < overlap) w = n.toFloat() / overlap
                    if (!last && n >= segment - overlap) w = minOf(w, (segment - n).toFloat() / overlap)
                    acc[base + n] += output[base + n] * w
                }
            }

            val finalCount = if (last) (total - start).toInt() else stride
            for (s in 0 until stems) {
                System.arraycopy(acc, (s * 2) * segment, outL, 0, finalCount)
                System.arraycopy(acc, (s * 2 + 1) * segment, outR, 0, finalCount)
                sinks[s].write(outL, outR, finalCount)
            }

            if (!last) {
                // La fin du segment (zone de recouvrement) devient le début du suivant.
                for (j in 0 until stems * 2) {
                    val base = j * segment
                    System.arraycopy(acc, base + stride, acc, base, overlap)
                    java.util.Arrays.fill(acc, base + overlap, base + segment, 0f)
                }
            }
            onChunk(i + 1, chunks)
        }
    }
}
