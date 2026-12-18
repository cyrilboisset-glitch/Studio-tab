package com.studiotab.app.separation

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * Le modèle est livré dans l'APK (assets) : aucun téléchargement. ONNX Runtime ayant besoin d'un chemin de fichier,
 * on le copie une fois dans le stockage privé de l'appli.
 */
class ModelStore(private val context: Context) {

    /** Modèle de séparation des pistes (htdemucs_6s). */
    fun ensure(onProgress: (Float) -> Unit = {}): File = copyAsset(FILE_NAME, EXPECTED_SIZE, onProgress)

    /** Modèle de transcription des notes (Basic Pitch de Spotify). */
    fun ensureNotes(): File = copyAsset(NOTES_FILE_NAME, NOTES_SIZE) {}

    private fun copyAsset(fileName: String, expectedSize: Long, onProgress: (Float) -> Unit): File {
        val dir = File(context.filesDir, "models").apply { mkdirs() }
        val target = File(dir, fileName)
        if (target.exists() && target.length() == expectedSize) return target

        val temp = File(dir, "$fileName.part")
        try {
            val input = try {
                context.assets.open("models/$fileName")
            } catch (e: IOException) {
                throw IOException("Le modèle d'IA est absent de cet APK. Réinstallez la dernière version depuis GitHub.", e)
            }
            input.use { i ->
                temp.outputStream().use { o ->
                    val buffer = ByteArray(1 shl 20)
                    var copied = 0L
                    while (true) {
                        val n = i.read(buffer)
                        if (n < 0) break
                        o.write(buffer, 0, n)
                        copied += n
                        onProgress((copied.toFloat() / expectedSize).coerceIn(0f, 1f))
                    }
                }
            }
            if (temp.length() != expectedSize) {
                throw IOException("Modèle d'IA incomplet (${temp.length()} octets au lieu de $expectedSize).")
            }
            if (!temp.renameTo(target)) throw IOException("Impossible d'installer le modèle d'IA.")
        } finally {
            temp.delete()
        }
        return target
    }

    companion object {
        const val FILE_NAME = "htdemucs_6s_fp16weights.onnx"
        const val EXPECTED_SIZE = 136_428_532L
        const val NOTES_FILE_NAME = "nmp.onnx"
        const val NOTES_SIZE = 230_444L
    }
}
