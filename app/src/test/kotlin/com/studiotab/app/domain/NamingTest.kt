package com.studiotab.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NamingTest {
    @Test fun `retire les caracteres interdits et garde les accents`() {
        assertEquals("AC-DC - Highway to Hell", Naming.baseName("AC/DC", "Highway to Hell"))
        assertEquals("Été - Où est-il", Naming.baseName("Été", "Où est-il?"))
        assertEquals("Muse - Title - Sub", Naming.baseName("Muse", "Title: Sub"))
        assertEquals("A - B", Naming.baseName("A<>", "\"B\"|*"))
    }

    @Test fun `noms vides ou seulement interdits`() {
        assertEquals("${Naming.UNKNOWN_ARTIST} - ${Naming.UNKNOWN_TITLE}", Naming.baseName("", "???"))
    }

    @Test fun `un point final est retire`() {
        assertEquals("Artiste - Titre", Naming.baseName("Artiste...", "Titre."))
    }

    @Test fun `tous les formats audio sont reconnus`() {
        listOf("a.mp3", "a.FLAC", "a.m4a", "a.ogg", "a.opus", "a.wav", "a.aac").forEach { assertTrue(it, Naming.isAudio(it)) }
        assertFalse(Naming.isAudio("a.txt"))
        assertTrue(Naming.isAudio("sans-extension", "audio/flac"))
    }

    @Test fun `stem retire seulement les extensions audio`() {
        assertEquals("Artiste - Titre", Naming.stem("Artiste - Titre.flac"))
        assertEquals("Titre v1.2", Naming.stem("Titre v1.2"))
    }

    @Test fun `parse refuse les numeros de piste`() {
        assertEquals(Naming.Names("Queen", "Bohemian Rhapsody"), Naming.parse("Queen - Bohemian Rhapsody"))
        assertNull(Naming.parse("01 - Bohemian Rhapsody"))
        assertNull(Naming.parse("Sans separateur"))
    }

    @Test fun `resolve - tags prioritaires a l'import, nom prioritaire dans Sources`() {
        assertEquals(Naming.Names("Tag A", "Tag T"), Naming.resolve("01 - x", "Tag A", "Tag T", tagsFirst = true))
        assertEquals(Naming.Names("Nom A", "Nom T"), Naming.resolve("Nom A - Nom T", "Tag A", "Tag T", tagsFirst = false))
        assertEquals(Naming.Names("Tag A", "Tag T"), Naming.resolve("piste3", "Tag A", "Tag T", tagsFirst = false))
        assertEquals(Naming.Names(Naming.UNKNOWN_ARTIST, "piste3"), Naming.resolve("piste3", null, null, tagsFirst = false))
    }

    @Test fun `doublons recoivent un numero`() {
        assertEquals("X", Naming.uniqueBase("X", emptySet()))
        assertEquals("X (2)", Naming.uniqueBase("X", setOf("x")))
        assertEquals("X (3)", Naming.uniqueBase("X", setOf("x", "x (2)")))
    }
}
