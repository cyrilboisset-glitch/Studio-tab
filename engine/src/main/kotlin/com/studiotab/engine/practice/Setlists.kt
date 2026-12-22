package com.studiotab.engine.practice

import com.studiotab.engine.plugpro.MiniJson

/** Une liste de morceaux (une répétition, un concert) : les morceaux sont désignés par leur nom de bibliothèque. */
data class Setlist(val id: String, val name: String, val songs: List<String>)

/** Toutes les opérations sur les listes : chacune retourne une nouvelle liste, rien n'est modifié en place. */
object Setlists {
    const val MAX_LISTS = 50
    const val MAX_SONGS = 100
    const val MAX_NAME = 40

    /** Crée une liste vide ; son identifiant est le plus petit « l<n> » libre. Null si le nom est vide ou s'il y en a trop. */
    fun create(all: List<Setlist>, name: String): Pair<List<Setlist>, Setlist>? {
        val clean = name.trim().take(MAX_NAME)
        if (clean.isEmpty() || all.size >= MAX_LISTS) return null
        val used = all.map { it.id }.toSet()
        val id = generateSequence(1) { it + 1 }.map { "l$it" }.first { it !in used }
        val created = Setlist(id, clean, emptyList())
        return (all + created) to created
    }

    fun rename(all: List<Setlist>, id: String, name: String): List<Setlist> {
        val clean = name.trim().take(MAX_NAME)
        return if (clean.isEmpty()) all else change(all, id) { it.copy(name = clean) }
    }

    fun delete(all: List<Setlist>, id: String): List<Setlist> = all.filterNot { it.id == id }

    /** Ajoute un morceau à la fin ; il n'apparaît qu'une fois par liste. */
    fun add(all: List<Setlist>, id: String, base: String): List<Setlist> = change(all, id) {
        if (base in it.songs || it.songs.size >= MAX_SONGS) it else it.copy(songs = it.songs + base)
    }

    fun remove(all: List<Setlist>, id: String, base: String): List<Setlist> = change(all, id) { it.copy(songs = it.songs - base) }

    /** Déplace le morceau de rang [index] de [delta] places (-1 : vers le haut). Hors limites : rien ne change. */
    fun move(all: List<Setlist>, id: String, index: Int, delta: Int): List<Setlist> = change(all, id) {
        val to = index + delta
        if (index !in it.songs.indices || to !in it.songs.indices) it
        else it.copy(songs = it.songs.toMutableList().apply { add(to, removeAt(index)) })
    }

    /** Un morceau a changé de nom : toutes les listes le suivent. */
    fun songRenamed(all: List<Setlist>, oldBase: String, newBase: String): List<Setlist> =
        all.map { list -> list.copy(songs = list.songs.map { if (it == oldBase) newBase else it }.distinct()) }

    /**
     * Le morceau jouable suivant (ou précédent si [step] vaut -1) après [from] dans [songs]. Les morceaux pour lesquels
     * [playable] est faux sont sautés. On ne revient pas au début : null en bout de liste.
     */
    fun neighbour(songs: List<String>, from: String?, step: Int, playable: (String) -> Boolean): String? {
        val start = songs.indexOf(from)
        if (start < 0 || step == 0) return null
        var i = start + step
        while (i in songs.indices) {
            if (playable(songs[i])) return songs[i]
            i += step
        }
        return null
    }

    private fun change(all: List<Setlist>, id: String, f: (Setlist) -> Setlist) = all.map { if (it.id == id) f(it) else it }

    fun encode(all: List<Setlist>): String =
        MiniJson.write(all.map { linkedMapOf("id" to it.id, "nom" to it.name, "morceaux" to it.songs) })

    /** Relit [encode] ; lève [MiniJson.ParseError] si le texte est illisible, pour ne pas écraser un fichier abîmé. */
    fun decode(text: String): List<Setlist> {
        val list = MiniJson.parse(text) as? List<*> ?: throw MiniJson.ParseError("Fichier de listes illisible.")
        val out = ArrayList<Setlist>()
        for (item in list) {
            val m = item as? Map<*, *> ?: continue
            val id = (m["id"] as? String)?.takeIf { s -> s.isNotEmpty() && out.none { it.id == s } } ?: continue
            val name = m["nom"] as? String ?: continue
            val songs = (m["morceaux"] as? List<*>)?.filterIsInstance<String>().orEmpty()
            out += Setlist(id, name, songs.distinct())
        }
        return out
    }
}
