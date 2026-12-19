package com.studiotab.engine

import com.studiotab.engine.plugpro.PlugProPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class StudioTest {
    private fun tmp(name: String) = File.createTempFile(name, ".bin").also { it.deleteOnExit() }

    /** Capture brute simulée : PCM 16 bits entrelacé. */
    private fun raw(channels: Int, rate: Int, seconds: Double, left: (Int) -> Float, right: (Int) -> Float = { 0f }): File {
        val f = tmp("raw")
        val n = (rate * seconds).toInt()
        f.outputStream().buffered().use { o ->
            for (i in 0 until n) {
                for (c in 0 until channels) {
                    val v = (if (c == 0) left(i) else right(i)) * 32767f
                    val s = v.toInt().coerceIn(-32768, 32767)
                    o.write(s and 0xFF)
                    o.write(s shr 8 and 0xFF)
                }
            }
        }
        return f
    }

    private fun tone(freq: Double, rate: Int, amp: Float = 0.5f): (Int) -> Float = { (amp * sin(2 * PI * freq * it / rate)).toFloat() }

    private fun readMono(f: File): FloatArray {
        Mono16File(f).use { m ->
            val l = FloatArray(m.frames.toInt())
            val r = FloatArray(l.size)
            m.read(0, l.size, l, r)
            return l
        }
    }

    private fun rms(a: FloatArray, from: Int = 0, to: Int = a.size): Double {
        var s = 0.0
        for (i in from until to) s += a[i] * a[i]
        return Math.sqrt(s / (to - from))
    }

    @Test fun mono16RoundTripAndSilenceOutsideTheFile() {
        val f = tmp("mono")
        Mono16Writer(f).use { w -> w.write(floatArrayOf(0.5f, -0.5f, 1.5f, -2f), 4) }
        Mono16File(f).use { m ->
            assertEquals(4L, m.frames)
            val l = FloatArray(8)
            val r = FloatArray(8)
            m.read(-2, 8, l, r)
            assertEquals(0f, l[0], 0f)
            assertEquals(0f, l[1], 0f)
            assertEquals(0.5f, l[2], 1e-3f)
            assertEquals(-0.5f, l[3], 1e-3f)
            assertEquals("écrêtage", 1f, l[4], 1e-3f)
            assertEquals(-1f, l[5], 1e-3f)
            assertEquals(0f, l[6], 0f)
            assertEquals("les deux canaux sont identiques", l.toList(), r.toList())
        }
    }

    @Test fun shiftedSourcePlacesTheTakeAtTheRightPlaceBothWays() {
        val f = tmp("shift")
        Mono16Writer(f).use { w -> w.write(FloatArray(100) { 0.5f }, 100) }
        Mono16File(f).use { m ->
            val s = ShiftedSource(m)
            val l = FloatArray(300)
            val r = FloatArray(300)
            s.shift = 50
            s.read(0, 300, l, r)
            assertEquals(0f, l[49], 0f)
            assertEquals(0.5f, l[50], 1e-3f)
            assertEquals(0.5f, l[149], 1e-3f)
            assertEquals(0f, l[150], 0f)
            // La prise commence avant le morceau : le début est perdu, la suite est bien placée.
            s.shift = -30
            s.read(0, 300, l, r)
            assertEquals(0.5f, l[0], 1e-3f)
            assertEquals(0.5f, l[69], 1e-3f)
            assertEquals(0f, l[70], 0f)
        }
    }

    @Test fun takeSlotNeverLengthensTheSongAndIsSilentWhenEmpty() {
        val slot = TakeSlot()
        assertEquals(0L, slot.frames)
        val l = FloatArray(16) { 1f }
        val r = FloatArray(16) { 1f }
        slot.read(0, 16, l, r)
        assertTrue(l.all { it == 0f } && r.all { it == 0f })
        val f = tmp("slot")
        Mono16Writer(f).use { w -> w.write(FloatArray(16) { 0.25f }, 16) }
        Mono16File(f).use { m ->
            slot.source = m
            slot.read(0, 16, l, r)
            assertEquals(0.25f, l[3], 1e-3f)
            assertEquals(0L, slot.frames)
        }
    }

    @Test fun aTakeInTheMixerIsHeardWithItsVolumeAndMute() {
        val f = tmp("mix")
        Mono16Writer(f).use { w -> w.write(FloatArray(1000) { 0.4f }, 1000) }
        Mono16File(f).use { m ->
            val slot = TakeSlot().also { it.source = ShiftedSource(m) }
            val songFile = tmp("song")
            Pcm16Writer(songFile).use { w -> w.write(FloatArray(2000) { 0.1f }, FloatArray(2000) { 0.1f }, 2000) }
            Pcm16File(songFile).use { song ->
                val mixer = Mixer(listOf(song, slot))
                assertEquals("la prise ne rallonge pas le morceau", 2000L, mixer.frames)
                mixer.snapGains()
                val l = FloatArray(10)
                val r = FloatArray(10)
                mixer.mix(0, 10, l, r)
                assertEquals(0.5f, l[0], 2e-3f)
                mixer.setVolume(1, 0.5f)
                mixer.snapGains()
                mixer.mix(0, 10, l, r)
                assertEquals(0.3f, l[0], 2e-3f)
                mixer.setMuted(1, true)
                mixer.snapGains()
                mixer.mix(0, 10, l, r)
                assertEquals(0.1f, l[0], 2e-3f)
            }
        }
    }

    @Test fun autoPicksTheChannelThatHasTheGuitar() {
        // Entrée 2 (droite) branchée, entrée 1 (micro) vide : bruit très faible à gauche.
        val f = raw(2, 48000, 1.0, left = { 0.001f * sin(it * 0.37f) }, right = tone(220.0, 48000, 0.4f))
        val out = tmp("out")
        val res = TakeBuilder.build(f, 2, 48000, ChannelMode.AUTO, out)
        assertEquals(ChannelMode.RIGHT, res.channels)
        val x = readMono(out)
        assertEquals("le niveau n'est pas divisé par deux", 0.4 / Math.sqrt(2.0), rms(x, 4000, x.size - 4000), 0.02)
        assertEquals(0.4f, res.peak, 0.02f)
    }

    @Test fun bothChannelsWithSimilarLevelsAreAveraged() {
        val f = raw(2, 44100, 0.5, left = tone(300.0, 44100, 0.3f), right = tone(300.0, 44100, 0.3f))
        val res = TakeBuilder.build(f, 2, 44100, ChannelMode.AUTO, tmp("out"))
        assertEquals(ChannelMode.BOTH, res.channels)
        assertEquals(0.3f, res.peak, 0.02f)
    }

    @Test fun explicitChannelChoiceWins() {
        val f = raw(2, 44100, 0.3, left = tone(300.0, 44100, 0.5f), right = tone(500.0, 44100, 0.1f))
        val res = TakeBuilder.build(f, 2, 44100, ChannelMode.RIGHT, tmp("out"))
        assertEquals(ChannelMode.RIGHT, res.channels)
        assertEquals(0.1f, res.peak, 0.02f)
    }

    @Test fun monoCaptureAt48kIsResampledKeepingDurationAndTiming() {
        // Un clic à 0,5 s : après conversion il doit rester à 0,5 s.
        val rate = 48000
        val f = raw(1, rate, 1.0, left = { if (it in rate / 2 until rate / 2 + 20) 0.8f else 0f })
        val out = tmp("out")
        val res = TakeBuilder.build(f, 1, rate, ChannelMode.AUTO, out)
        assertEquals(44100L, res.frames)
        val x = readMono(out)
        val at = x.indices.maxByOrNull { abs(x[it]) }!!
        assertTrue("clic à ${at / 44100.0} s", abs(at - 22050 - 10) < 40)
    }

    @Test fun startFrameIsTheMedianAndIgnoresJitterAndOutliers() {
        val rate = 48000
        // Vérité : la prise commence à l'échantillon 10 000 du morceau.
        val ends = LongArray(21) { 4800L * (it + 1) }
        val audible = LongArray(21) { 10_000L + TakeTiming.toSong(ends[it], rate) + (if (it % 2 == 0) 300 else -300) }
        audible[7] += 40_000 // une mesure aberrante
        val start = TakeTiming.startFrame(audible, ends, rate)!!
        assertTrue("début $start", abs(start - 10_000) <= 300)
        assertNull("trop peu de mesures", TakeTiming.startFrame(LongArray(3), LongArray(3), rate))
    }

    @Test fun latencyCompensationMovesTheTakeEarlier() {
        assertEquals(10_000L - 441 * 2, TakeTiming.shift(10_000, 20) )
        assertEquals(10_000L, TakeTiming.shift(10_000, 0))
    }

    @Test fun fullChainPutsRecordedClicksBackOnTheSongClicksOnceLatencyIsCompensated() {
        val rate = 48000
        val latencyMs = 70 // aller-retour de la carte son
        val latencySong = latencyMs * STUDIO_RATE / 1000
        val p0 = 44100L // la prise démarre alors que le morceau est à 1,0 s
        val clicksSong = (1..6).map { p0 + it * 22050L } // clics du morceau
        // Le musicien joue sur ce qu'il entend ; la capture le reçoit avec le retard du matériel.
        val total = rate * 4
        val samples = FloatArray(total)
        for (f in clicksSong) {
            val k = ((f + latencySong - p0) * rate / STUDIO_RATE).toInt()
            for (j in 0 until 30) if (k + j < total) samples[k + j] = 0.8f
        }
        val f = raw(1, rate, 4.0, left = { samples[it] })
        // Mesures aux blocs de 20 ms : position audible = p0 + écoulé, avec une gigue de ±300 échantillons.
        val rnd = java.util.Random(7)
        val ends = LongArray(200) { 960L * (it + 1) }
        val audible = LongArray(200) { p0 + TakeTiming.toSong(ends[it], rate) + (rnd.nextInt(601) - 300) }
        val start = TakeTiming.startFrame(audible, ends, rate)!!
        val out = tmp("out")
        TakeBuilder.build(f, 1, rate, ChannelMode.AUTO, out)
        val x = readMono(out)
        val shift = TakeTiming.shift(start, latencyMs)
        for (clickSong in clicksong(clicksSong)) {
            val inTake = (clickSong - shift).toInt() // où le clic doit se trouver dans la prise
            val window = (inTake - 200).coerceAtLeast(0)..(inTake + 200).coerceAtMost(x.size - 1)
            val at = window.maxByOrNull { abs(x[it]) }!!
            assertTrue("clic $clickSong : écart ${at - inTake} échantillons", abs(at - inTake) <= 150)
        }
        // Sans compensation, la prise serait en retard d'environ 70 ms.
        assertTrue(abs(TakeTiming.shift(start, 0) - shift - latencySong) < 2)
    }

    private fun clicksong(l: List<Long>) = l

    @Test fun ampRenderGivesAudibleStereoWithATail() {
        val f = tmp("dry")
        Mono16Writer(f).use { w -> w.write(FloatArray(STUDIO_RATE) { (0.2 * sin(2 * PI * 196.0 * it / STUDIO_RATE)).toFloat() }, STUDIO_RATE) }
        Mono16File(f).use { input ->
            val out = tmp("wetfile")
            val written = Pcm16Writer(out).use { w ->
                TakeAmp.render(input, PlugProPreset.defaults(), 0.0, w, tailFrames = STUDIO_RATE / 2)
            }
            assertEquals(input.frames + STUDIO_RATE / 2, written)
            Pcm16File(out).use { wet ->
                assertEquals(written, wet.frames)
                val l = FloatArray(wet.frames.toInt())
                val r = FloatArray(l.size)
                wet.read(0, l.size, l, r)
                assertTrue("sortie audible", rms(l, 8000, 30000) > 0.01)
                assertTrue("sortie finie", l.all { it.isFinite() && abs(it) <= 1f })
            }
        }
    }
}
