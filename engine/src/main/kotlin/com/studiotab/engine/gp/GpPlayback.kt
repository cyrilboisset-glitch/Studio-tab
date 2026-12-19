package com.studiotab.engine.gp

/** Ordre dans lequel les mesures sont jouées, reprises et fins alternées comprises. */
object GpPlayOrder {
    /**
     * Indices (à partir de 0) des mesures dans l'ordre de lecture. Gère les barres de reprise (avec leur nombre de
     * passages) et les fins alternées (1re fin, 2e fin…). Les signes de direction (coda, segno, D.C., D.S.) ne sont
     * pas suivis.
     */
    fun expand(headers: List<GpMeasureHeader>): List<Int> {
        val order = ArrayList<Int>()
        var i = 0
        var repeatStart = 0
        var pass = 0
        var jumped = false
        var guard = 0
        val limit = headers.size * 40 + 100
        while (i < headers.size && guard++ < limit) {
            val h = headers[i]
            if (h.repeatOpen) {
                repeatStart = i
                if (!jumped) pass = 0
            }
            jumped = false
            if (h.repeatAlternative != 0 && pass < 31 && h.repeatAlternative and (1 shl pass) == 0) {
                i++
                continue
            }
            order += i
            if (h.repeatClose > 0) {
                if (pass < h.repeatClose) {
                    pass++
                    i = repeatStart
                    jumped = true
                    continue
                }
                pass = 0
            }
            i++
        }
        return order
    }
}

/**
 * Temps (en millisecondes, à la vitesse de la partition) de chaque mesure jouée. Le tempo vient du morceau puis des
 * changements de tempo rencontrés dans les pistes ; il reste valable après une reprise jusqu'au changement suivant.
 */
class GpTimeline(private val song: GpSong) {
    class Piece(val tick: Int, val startMs: Double, val msPerTick: Double)
    class Segment(val measure: Int, val startMs: Double, val endMs: Double, val pieces: List<Piece>)

    /** Position dans la partition : la mesure imprimée (à partir de 0), et le temps (tick) dans cette mesure. */
    class Located(val segment: Int, val measure: Int, val tick: Int)

    val segments: List<Segment>
    val totalMs: Double
    private val firstStart = HashMap<Int, Double>()

    init {
        val events = Array(song.headers.size) { sortedMapOf<Int, Int>() }
        for (t in song.tracks) {
            for (m in events.indices) {
                if (m >= t.measureCount) continue
                for (b in t.allBeats(m)) b.tempo?.let { events[m].putIfAbsent(b.startTick, it) }
            }
        }
        var bpm = song.tempo.coerceAtLeast(1).toDouble()
        var now = 0.0
        val out = ArrayList<Segment>()
        for (m in GpPlayOrder.expand(song.headers)) {
            val length = song.headers[m].lengthTicks
            val pieces = ArrayList<Piece>()
            var pieceTick = 0
            var pieceStart = now
            var mpt = 60000.0 / (bpm * GP_QUARTER_TICKS)
            for ((tick, value) in events[m]) {
                if (tick >= length) continue
                if (tick > pieceTick) {
                    pieces += Piece(pieceTick, pieceStart, mpt)
                    pieceStart += (tick - pieceTick) * mpt
                    pieceTick = tick
                }
                bpm = value.coerceAtLeast(1).toDouble()
                mpt = 60000.0 / (bpm * GP_QUARTER_TICKS)
            }
            pieces += Piece(pieceTick, pieceStart, mpt)
            val end = pieceStart + (length - pieceTick) * mpt
            out += Segment(m, now, end, pieces)
            firstStart.putIfAbsent(m, now)
            now = end
        }
        segments = out
        totalMs = now
    }

    /** Début (ms) de la première lecture de la mesure imprimée [measure] (à partir de 0), ou null si elle n'est jamais jouée. */
    fun startMsOfMeasure(measure: Int): Double? = firstStart[measure]

    /** Où en est la partition à l'instant [ms] ? null avant le début ou après la fin. */
    fun locate(ms: Double): Located? {
        if (segments.isEmpty() || ms < 0.0 || ms >= totalMs) return null
        var lo = 0
        var hi = segments.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (segments[mid].startMs <= ms) lo = mid else hi = mid - 1
        }
        val seg = segments[lo]
        val piece = seg.pieces.last { it.startMs <= ms }
        val tick = piece.tick + ((ms - piece.startMs) / piece.msPerTick).toInt()
        return Located(lo, seg.measure, tick.coerceIn(0, song.headers[seg.measure].lengthTicks - 1))
    }

    /** Indice, dans [GpTrack.beats], du temps joué à [tick] ; -1 si la mesure n'a pas de temps. */
    fun beatIndex(track: GpTrack, measure: Int, tick: Int): Int {
        val beats = track.beats(measure)
        var found = -1
        for ((i, b) in beats.withIndex()) {
            if (b.startTick <= tick) found = i else break
        }
        return found
    }
}
