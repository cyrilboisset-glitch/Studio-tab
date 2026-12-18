package com.studiotab.app.update

/** Ce que l'on sait d'une version publiée sur GitHub. */
data class UpdateInfo(val build: Int, val url: String, val sizeBytes: Long)

/**
 * Lit la réponse de l'API GitHub « release par tag ».
 * Le titre de la release se termine par « (build N) » : N est le numéro de build, aussi utilisé comme versionCode de l'APK.
 */
object UpdateParser {
    private val buildRegex = Regex("""\(build (\d+)\)""")
    private val nameRegex = Regex(""""name"\s*:\s*"StudioTab-debug\.apk"""")
    private val urlRegex = Regex(""""browser_download_url"\s*:\s*"([^"]+)"""")
    private val sizeRegex = Regex(""""size"\s*:\s*(\d+)""")

    fun parse(json: String): UpdateInfo? {
        val build = buildRegex.find(json)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val nameAt = nameRegex.find(json)?.range?.first ?: return null
        val url = urlRegex.find(json, nameAt)?.groupValues?.get(1) ?: return null
        val size = sizeRegex.find(json, nameAt)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        // On ne télécharge que depuis GitHub, en HTTPS.
        if (!url.startsWith("https://github.com/")) return null
        return UpdateInfo(build, url, size)
    }
}
