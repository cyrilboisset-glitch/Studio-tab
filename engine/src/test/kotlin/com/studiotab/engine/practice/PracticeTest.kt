package com.studiotab.engine.practice

import com.studiotab.engine.plugpro.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PracticeTest {

    @Test
    fun `les boucles sont triees et une de meme nom est remplacee`() {
        var l = Loops.put(emptyList(), "Solo", 60_000, 80_000)!!
        l = Loops.put(l, " Intro ", 0, 10_000)!!
        l = Loops.put(l, "solo", 62_000, 81_000)!!
        assertEquals(listOf("Intro", "solo"), l.map { it.name })
        assertEquals(62_000L, l[1].startMs)
        assertNull("nom vide", Loops.put(l, "  ", 0, 10))
        assertNull("B avant A", Loops.put(l, "x", 10, 10))
        assertEquals(listOf("solo"), Loops.remove(l, "Intro").map { it.name })
    }

    @Test
    fun `la boucle suivante tourne sur la liste`() {
        val l = listOf(NamedLoop("a", 0, 10), NamedLoop("b", 20, 30))
        assertEquals("a", Loops.next(l, null, null)!!.name)
        assertEquals("b", Loops.next(l, 0, 10)!!.name)
        assertEquals("a", Loops.next(l, 21, 30)!!.name)
        assertNull(Loops.next(emptyList(), null, null))
    }

    @Test
    fun `les boucles se relisent et un texte abime ne casse rien`() {
        val l = listOf(NamedLoop("Riff \"A\"", 1_000, 2_500), NamedLoop("Pont", 3_000, 4_000))
        assertEquals(l, Loops.decode(Loops.encode(l)))
        assertEquals(emptyList<NamedLoop>(), Loops.decode("{oups"))
        assertEquals(emptyList<NamedLoop>(), Loops.decode(null))
    }

    @Test
    fun `une liste garde l'ordre et chaque morceau une seule fois`() {
        var (all, list) = Setlists.create(emptyList(), "Répétition")!!
        val id = list.id
        for (s in listOf("A - a", "B - b", "C - c", "A - a")) all = Setlists.add(all, id, s)
        assertEquals(listOf("A - a", "B - b", "C - c"), all.single().songs)
        all = Setlists.move(all, id, 2, -1)
        assertEquals(listOf("A - a", "C - c", "B - b"), all.single().songs)
        assertEquals("hors limites", all, Setlists.move(all, id, 0, -1))
        all = Setlists.songRenamed(all, "C - c", "C - nouveau")
        all = Setlists.remove(all, id, "A - a")
        assertEquals(listOf("C - nouveau", "B - b"), all.single().songs)
        assertEquals(all, Setlists.decode(Setlists.encode(all)))
    }

    @Test
    fun `les identifiants de listes ne se repetent pas`() {
        val (a, first) = Setlists.create(emptyList(), "un")!!
        val (b, second) = Setlists.create(a, "deux")!!
        assertEquals(listOf("l1", "l2"), listOf(first.id, second.id))
        val (_, third) = Setlists.create(Setlists.delete(b, "l1"), "trois")!!
        assertEquals("l1", third.id)
        assertNull(Setlists.create(b, "   "))
    }

    @Test
    fun `un fichier de listes illisible est signale`() {
        assertThrows(MiniJson.ParseError::class.java) { Setlists.decode("[") }
    }

    @Test
    fun `le morceau voisin saute ceux qu'on ne peut pas jouer`() {
        val songs = listOf("a", "b", "c", "d")
        assertEquals("c", Setlists.neighbour(songs, "a", 1) { it != "b" })
        assertEquals("a", Setlists.neighbour(songs, "c", -1) { it != "b" })
        assertNull("fin de liste", Setlists.neighbour(songs, "d", 1) { true })
        assertNull("morceau hors liste", Setlists.neighbour(songs, "z", 1) { true })
    }

    @Test
    fun `la pedale a un reglage de depart et s'apprend`() {
        val d = PedalMap.decode(null)
        assertEquals(PedalAction.PLAY_PAUSE, d.action(PedalMap.KEY_PAGE_DOWN))
        assertEquals(PedalAction.RESTART, d.action(PedalMap.KEY_PAGE_UP))
        val learned = d.assign(PedalMap.KEY_PAGE_DOWN, PedalAction.NEXT_SONG)
        assertEquals(PedalAction.NEXT_SONG, learned.action(PedalMap.KEY_PAGE_DOWN))
        assertEquals("la touche retour reste au téléphone", learned, learned.assign(PedalMap.KEY_BACK, PedalAction.RESTART))
        assertEquals(learned, PedalMap.decode(learned.encode()))
        assertNull(learned.clear(PedalAction.NEXT_SONG).action(PedalMap.KEY_PAGE_DOWN))
        assertEquals("tout effacé reste effacé", emptyMap<Int, PedalAction>(), PedalMap.decode("").keys)
    }
}
