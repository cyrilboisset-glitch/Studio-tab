package com.studiotab.engine

/** Prépare un son pour Basic Pitch et l'estimation du tempo : mono, 22 050 Hz. */
object MonoAudio {
    private const val BLOCK = 16384

    /** Stéréo 44 100 Hz (le format des pistes séparées) vers mono 22 050 Hz, par blocs. */
    fun to22k(
        source: PcmSource,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): FloatArray {
        val resampler = StreamResampler(Htdemucs.SAMPLE_RATE, BasicPitch.SAMPLE_RATE)
        var out = FloatArray((source.frames / 2 + 1024).coerceAtMost(Int.MAX_VALUE.toLong() / 2).toInt())
        var size = 0
        val emit = { data: FloatArray, count: Int ->
            if (size + count > out.size) out = out.copyOf(maxOf(out.size * 2, size + count))
            System.arraycopy(data, 0, out, size, count)
            size += count
        }
        val left = FloatArray(BLOCK)
        val right = FloatArray(BLOCK)
        val mono = FloatArray(BLOCK)
        var position = 0L
        while (position < source.frames) {
            if (isCancelled()) throw SeparationCancelled()
            val n = minOf(BLOCK.toLong(), source.frames - position).toInt()
            source.read(position, n, left, right)
            for (i in 0 until n) mono[i] = (left[i] + right[i]) * 0.5f
            resampler.process(mono, n, emit)
            position += n
            onProgress(position.toFloat() / source.frames)
        }
        resampler.finish(emit)
        return out.copyOf(size)
    }
}
