package com.studiotab.app.audio

/** Où le son du lecteur doit sortir. */
enum class OutputMode(val key: String) {
    /** Le Plug Pro d'abord (USB, puis Bluetooth) ; si aucun n'est trouvé, Android choisit. */
    PLUG("plug"),

    /** Android choisit (casque, enceinte, télé…). */
    SYSTEM("system");

    companion object {
        fun fromKey(key: String?): OutputMode = entries.firstOrNull { it.key == key } ?: PLUG
    }
}

enum class OutKind { USB, BLUETOOTH, HDMI, REMOTE, WIRED, BUILTIN, OTHER }

/** Une sortie audio disponible, décrite sans type Android pour pouvoir être testée. */
data class OutCandidate(val id: Int, val kind: OutKind, val name: String)

/** Le choix retenu : [candidate] est nul quand on laisse Android décider. [tvRisk] : une sortie télé existe et n'est pas écartée. */
data class OutChoice(val candidate: OutCandidate?, val label: String, val tvRisk: Boolean = false)

object OutputPicker {
    private val PLUG_NAME = Regex("nux|mighty|plug", RegexOption.IGNORE_CASE)

    fun looksLikePlug(name: String): Boolean = PLUG_NAME.containsMatchIn(name)

    /**
     * Ordre en mode [OutputMode.PLUG] : USB nommé comme un Plug Pro, Bluetooth nommé comme un Plug Pro, puis n'importe quelle
     * sortie USB. Sinon on ne force rien : Android choisit, et on prévient si une télé pourrait recevoir le son.
     */
    fun choose(mode: OutputMode, candidates: List<OutCandidate>): OutChoice {
        val tv = candidates.any { it.kind == OutKind.HDMI || it.kind == OutKind.REMOTE }
        if (mode == OutputMode.SYSTEM) {
            return OutChoice(null, "choisie par Android" + if (tv) " (une télé est connectée : elle peut recevoir le son)" else "", tvRisk = tv)
        }
        val usb = candidates.filter { it.kind == OutKind.USB }
        val bluetooth = candidates.filter { it.kind == OutKind.BLUETOOTH }
        usb.firstOrNull { looksLikePlug(it.name) }?.let { return OutChoice(it, "Plug Pro (USB)") }
        bluetooth.firstOrNull { looksLikePlug(it.name) }?.let { return OutChoice(it, "Plug Pro (Bluetooth)") }
        usb.firstOrNull()?.let { return OutChoice(it, "${it.name.ifBlank { "appareil" }} (USB)") }
        return OutChoice(
            null,
            "aucun Plug Pro audio détecté (USB ou Bluetooth) : Android choisit la sortie" +
                if (tv) ", et une télé est connectée : elle peut recevoir le son" else "",
            tvRisk = tv,
        )
    }
}
