package com.studiotab.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Test de bout en bout avec le vrai modèle (ignoré s'il n'est pas téléchargé).
 * Signal synthétique : accords de « guitare » + basse + « batterie » (bruit pulsé), 20 s.
 */
class RealModelTest {

    private val modelPath = System.getProperty("stemModelPath") ?: ""

    private class MemSource(val l: FloatArray, val r: FloatArray) : PcmSource {
        override val frames = l.size.toLong()
        override fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
            for (i in 0 until count) {
                val p = (start + i).toInt()
                left[i] = if (p < l.size) l[p] else 0f
                right[i] = if (p < r.size) r[p] else 0f
            }
        }
    }

    private class MemSink : StemSink {
        var l = FloatArray(0)
        var r = FloatArray(0)
        override fun write(left: FloatArray, right: FloatArray, count: Int) {
            l += left.copyOf(count)
            r += right.copyOf(count)
        }
        override fun close() {}
    }

    private fun synth(seconds: Int): Pair<FloatArray, FloatArray> {
        val n = Htdemucs.SAMPLE_RATE * seconds
        val rnd = Random(1)
        val l = FloatArray(n)
        val r = FloatArray(n)
        val chord = doubleArrayOf(196.0, 246.94, 293.66)
        for (i in 0 until n) {
            val t = i.toDouble() / Htdemucs.SAMPLE_RATE
            var guitar = 0.0
            for (f in chord) guitar += sin(2 * PI * f * t) + 0.4 * sin(2 * PI * 2 * f * t)
            val bass = sin(2 * PI * 98.0 * t)
            val beat = (t * 2) % 1.0
            val drum = if (beat < 0.08) (rnd.nextDouble() * 2 - 1) * (1 - beat / 0.08) else 0.0
            val v = (0.12 * guitar + 0.3 * bass + 0.5 * drum).toFloat()
            l[i] = v
            r[i] = v * 0.9f
        }
        return l to r
    }

    @Test fun `separation complete avec le vrai modele`() {
        val file = File(modelPath)
        assumeTrue("modèle absent : $modelPath", file.exists())

        val (l, r) = synth(20)
        val sinks = List(Htdemucs.STEM_COUNT) { MemSink() }
        val t0 = System.nanoTime()
        OrtChunkRunner(file.absolutePath, threads = 4).use { runner ->
            val loaded = System.nanoTime()
            println("Chargement du modèle : ${(loaded - t0) / 1_000_000} ms")
            Separator(runner).separate(MemSource(l, r), sinks, { done, total ->
                println("segment $done/$total à ${(System.nanoTime() - loaded) / 1_000_000} ms")
            })
        }
        val total = (System.nanoTime() - t0) / 1e9
        println("Total : %.1f s pour %d s de musique".format(total, 20))

        for (s in sinks) assertEquals(l.size, s.l.size)

        // La somme des pistes doit ressembler au mélange d'origine (propriété de Demucs).
        var errEnergy = 0.0
        var refEnergy = 0.0
        for (n in l.indices) {
            var sum = 0.0
            for (s in sinks) sum += s.l[n]
            errEnergy += (sum - l[n]) * (sum - l[n])
            refEnergy += l[n].toDouble() * l[n]
        }
        val ratio = sqrt(errEnergy / refEnergy)
        println("Erreur relative somme des pistes vs mélange : %.3f".format(ratio))
        assertTrue("somme des pistes trop éloignée du mélange ($ratio)", ratio < 0.35)

        // Pas de valeur absurde (NaN, énormes).
        for ((i, s) in sinks.withIndex()) {
            var peak = 0f
            for (v in s.l) { assertTrue("NaN piste $i", !v.isNaN()); peak = maxOf(peak, abs(v)) }
            println("piste ${Htdemucs.FILE_NAMES[i]} : pic %.3f".format(peak))
            assertTrue("piste $i hors limites (pic $peak)", peak < 4f)
        }
        // Le motif de « batterie » doit se retrouver surtout dans la piste batterie, pas dans la piste voix.
        fun energy(a: FloatArray) = a.sumOf { it.toDouble() * it }
        assertTrue("la batterie doit capter plus d'énergie que la voix", energy(sinks[0].l) > energy(sinks[3].l))
    }
}
