package com.studiotab.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Exécute htdemucs_6s avec ONNX Runtime (CPU). Même code sur Android (onnxruntime-android) et sur ordinateur.
 * Le modèle prend `mix` [1, 2, segment] et rend `stems` [1, 6, 2, segment].
 */
class OrtChunkRunner(
    modelPath: String,
    threads: Int,
    private val segment: Int = Htdemucs.SEGMENT,
    optimization: OrtSession.SessionOptions.OptLevel = OrtSession.SessionOptions.OptLevel.ALL_OPT,
) : ChunkRunner, Closeable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String
    private val inputBuffer: FloatBuffer =
        ByteBuffer.allocateDirect(4 * 2 * segment).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        val options = OrtSession.SessionOptions()
        try {
            options.setIntraOpNumThreads(threads)
            options.setInterOpNumThreads(1)
            options.setOptimizationLevel(optimization)
            session = env.createSession(modelPath, options)
        } finally {
            options.close()
        }
        inputName = session.inputNames.first()
    }

    override fun run(input: FloatArray, output: FloatArray) {
        inputBuffer.clear()
        inputBuffer.put(input, 0, 2 * segment)
        inputBuffer.rewind()
        OnnxTensor.createTensor(env, inputBuffer, longArrayOf(1, 2, segment.toLong())).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val out = result.get(0) as OnnxTensor
                val fb = out.floatBuffer
                fb.rewind()
                fb.get(output, 0, Htdemucs.STEM_COUNT * 2 * segment)
            }
        }
    }

    override fun close() {
        session.close()
    }
}
