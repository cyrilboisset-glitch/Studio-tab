package com.studiotab.engine.gp

/** Durée d'une noire dans les fichiers Guitar Pro (unité de temps interne : les « ticks »). */
const val GP_QUARTER_TICKS = 960

enum class NoteKind { NORMAL, TIE, DEAD }

/** Une note : [string] de 1 (corde la plus aiguë) à N ; [fret] déjà résolu pour les notes liées. */
class GpNote(val string: Int, val fret: Int, val kind: NoteKind, val ghost: Boolean)

/**
 * Un temps d'une voix. [startTick] est relatif au début de la mesure. [tempo] : nouveau tempo (BPM) à partir de ce temps.
 * Un silence n'a pas de notes.
 */
class GpBeat(val startTick: Int, val durationTicks: Int, val notes: List<GpNote>, val tempo: Int?) {
    val rest: Boolean get() = notes.isEmpty()
}

/**
 * @param repeatClose nombre de reprises SUPPLÉMENTAIRES demandées à la fin de la mesure (0 : pas de barre de reprise)
 * @param repeatAlternative masque des passages où la mesure est jouée (bit 0 : 1re fois, bit 1 : 2e fois…) ; 0 : tous
 */
class GpMeasureHeader(
    val number: Int,
    val numerator: Int,
    val denominator: Int,
    val repeatOpen: Boolean,
    val repeatClose: Int,
    val repeatAlternative: Int,
    val marker: String?,
) {
    val lengthTicks: Int get() = numerator * 4 * GP_QUARTER_TICKS / denominator
}

/** Une piste. [tuning] : hauteur MIDI de chaque corde, la corde 1 (la plus aiguë) en premier. */
class GpTrack(
    val name: String,
    val tuning: List<Int>,
    val percussion: Boolean,
    /** voices[v][mesure] = temps de la voix v dans la mesure. */
    private val voices: List<List<List<GpBeat>>>,
) {
    val measureCount: Int get() = voices.firstOrNull()?.size ?: 0
    val voiceCount: Int get() = voices.size

    /** Temps bruts d'une voix précise (0 ou 1) dans une mesure. */
    fun voiceBeats(voice: Int, measure: Int): List<GpBeat> = voices[voice].getOrElse(measure) { emptyList() }

    /**
     * Temps à afficher pour une mesure : la voix 1, ou la voix 2 si la voix 1 n'a que des silences et que la 2 joue.
     */
    fun beats(measure: Int): List<GpBeat> {
        val first = voices[0].getOrElse(measure) { emptyList() }
        if (first.any { !it.rest } || voices.size < 2) return first
        val second = voices[1].getOrElse(measure) { emptyList() }
        return if (second.any { !it.rest }) second else first
    }

    /** Tous les temps de toutes les voix d'une mesure (pour y chercher les changements de tempo). */
    fun allBeats(measure: Int): List<GpBeat> = voices.flatMap { it.getOrElse(measure) { emptyList() } }

    val stringCount: Int get() = tuning.size
}

class GpSong(
    val title: String,
    val artist: String,
    val album: String,
    val tempo: Int,
    val headers: List<GpMeasureHeader>,
    val tracks: List<GpTrack>,
    /** Version du fichier, par exemple « 5.10 ». */
    val version: String,
)

/** Fichier illisible, ou format pas (encore) pris en charge : le message est affichable tel quel. */
class GpFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)
