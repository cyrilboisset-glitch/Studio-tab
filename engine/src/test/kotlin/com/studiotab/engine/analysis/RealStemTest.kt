package com.studiotab.engine.analysis

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Passe une vraie piste (float32 mono 44,1 kHz, produite par ffmpeg) dans l'analyseur et affiche le rapport.
 * Ignoré si la variable STUDIOTAB_STEM_F32 n'est pas définie : le fichier n'est pas dans le dépôt.
 */
class RealStemTest {
    @Test
    fun printsReportForARealStem() {
        val path = System.getenv("STUDIOTAB_STEM_F32")
        assumeTrue(path != null && File(path).exists())
        val inst = if (System.getenv("STUDIOTAB_STEM_KIND") == "guitar") Instrument.GUITAR else Instrument.BASS
        val bytes = File(path!!).readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val x = FloatArray(bb.remaining()); bb.get(x)
        val t0 = System.nanoTime()
        val r = ToneAnalyzer.analyze(x, 44100, inst)
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("RAPPORT ${inst.label} : ${"%.0f".format(r.seconds)} s analysés en $ms ms")
        println("  saturation %.0f (${r.driveClass.label}), pente ${r.sustainSlopeDbPerS?.let { "%.1f".format(it) }} dB/s sur ${r.isolatedNotes} notes (confiance ${r.driveConfidence.label}), crête %.1f dB".format(r.drive, r.crestDb))
        println("  bandes (dB / médiums) : " + r.bands.names.indices.joinToString { "${r.bands.names[it]} %.1f".format(r.bands.dbRelMid[it]) } + ", centroïde %.0f Hz".format(r.centroidHz))
        println("  réverb : détectée=${r.reverb.detected} durée=${r.reverb.decaySeconds} queue=${r.reverb.tailDb} offsets=${r.reverb.offsets} (${r.reverb.confidence.label})")
        for (item in PresetPlanner.plan(r).items) println("  → ${item.title} : ${item.detail}  [${item.why}]")
        println("  delay : détecté=${r.delay.detected} temps=${r.delay.timeSeconds} force=${"%.3f".format(r.delay.strength)} (${r.delay.confidence.label})")
    }
}
