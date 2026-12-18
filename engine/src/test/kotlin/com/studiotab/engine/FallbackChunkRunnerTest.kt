package com.studiotab.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class FallbackChunkRunnerTest {
    private val seg = 100

    /** Rend [value] partout en sortie. */
    private class Fixed(val value: Float, val onClose: () -> Unit = {}) : ChunkRunner, java.io.Closeable {
        override fun run(input: FloatArray, output: FloatArray) = output.fill(value)
        override fun close() = onClose()
    }

    private fun loud() = FloatArray(2 * seg) { 0.5f }
    private fun out() = FloatArray(Htdemucs.STEM_COUNT * 2 * seg)

    @Test fun `un reglage correct est garde`() {
        val r = FallbackChunkRunner(listOf(FallbackChunkRunner.Candidate("A") { Fixed(0.1f) }), seg)
        r.run(loud(), out())
        assertEquals("A", r.selected)
    }

    @Test fun `passe au reglage suivant si la sortie est non numerique`() {
        var closed = 0
        val r = FallbackChunkRunner(
            listOf(
                FallbackChunkRunner.Candidate("A") { Fixed(Float.NaN) { closed++ } },
                FallbackChunkRunner.Candidate("B") { Fixed(0.1f) },
            ),
            seg,
        )
        val o = out()
        r.run(loud(), o)
        assertEquals("B", r.selected)
        assertEquals(1, closed)
        assertEquals(0.1f, o[0], 0f)
    }

    @Test fun `passe au reglage suivant si la sortie est muette alors que l entree sonne`() {
        val r = FallbackChunkRunner(
            listOf(FallbackChunkRunner.Candidate("A") { Fixed(0f) }, FallbackChunkRunner.Candidate("B") { Fixed(0.2f) }),
            seg,
        )
        r.run(loud(), out())
        assertEquals("B", r.selected)
    }

    @Test fun `un segment silencieux ne declenche rien`() {
        val r = FallbackChunkRunner(listOf(FallbackChunkRunner.Candidate("A") { Fixed(0f) }), seg)
        r.run(FloatArray(2 * seg), out())
        assertEquals("A", r.selected)
    }

    @Test fun `erreur claire si aucun reglage ne marche`() {
        val r = FallbackChunkRunner(
            listOf(FallbackChunkRunner.Candidate("A") { Fixed(Float.NaN) }, FallbackChunkRunner.Candidate("B") { Fixed(0f) }),
            seg,
        )
        try {
            r.run(loud(), out())
            fail("devait échouer")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("A :") && e.message!!.contains("B :"))
        }
    }

    @Test fun `une fois valide, une sortie non numerique ulterieure est une erreur`() {
        var calls = 0
        val flaky = object : ChunkRunner {
            override fun run(input: FloatArray, output: FloatArray) {
                output.fill(if (++calls == 1) 0.1f else Float.NaN)
            }
        }
        val r = FallbackChunkRunner(listOf(FallbackChunkRunner.Candidate("A") { flaky }, FallbackChunkRunner.Candidate("B") { Fixed(0.3f) }), seg)
        r.run(loud(), out())
        try {
            r.run(loud(), out())
            fail("devait échouer")
        } catch (e: IOException) {
        }
    }
}
