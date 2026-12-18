package com.studiotab.engine

/** Constantes du modèle htdemucs_6s (export ONNX StemSplitio : entrée `mix`, sortie `stems`). */
object Htdemucs {
    const val SAMPLE_RATE = 44_100
    const val CHANNELS = 2

    /** Longueur d'un segment : 7,8 s. Le modèle est exporté avec cette taille fixe. */
    const val SEGMENT = 343_980

    /** Ordre des 6 sorties du modèle. */
    val SOURCES = listOf("drums", "bass", "other", "vocals", "guitar", "piano")

    /** Noms de fichiers français, dans le même ordre que [SOURCES]. */
    val FILE_NAMES = listOf("batterie", "basse", "autres", "voix", "guitare", "piano")

    const val STEM_COUNT = 6
}
