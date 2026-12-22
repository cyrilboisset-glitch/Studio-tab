package com.studiotab.engine.practice

/** Ce qu'une pédale peut commander. L'ordre est celui de l'écran de réglage. */
enum class PedalAction(val key: String, val label: String, val help: String) {
    PLAY_PAUSE("lecture", "Lecture / pause", "Démarre ou arrête le morceau."),
    RESTART("debut", "Revenir au début", "Retour au début de la boucle, ou du morceau sans boucle."),
    NEXT_LOOP("boucle_suivante", "Boucle suivante", "Passe à la boucle nommée suivante."),
    LOOP_POINT("point_boucle", "Poser A, B, effacer", "Un appui pose A, le suivant pose B, le troisième efface la boucle."),
    NEXT_SONG("morceau_suivant", "Morceau suivant", "Dans une liste de morceaux."),
    PREVIOUS_SONG("morceau_precedent", "Morceau précédent", "Dans une liste de morceaux."),
}

/**
 * Quelle touche envoyée par la pédale déclenche quoi. Les pédales Bluetooth de type clavier (tourne-pages) envoient
 * des codes de touche Android ; une touche ne commande qu'une action.
 */
data class PedalMap(val keys: Map<Int, PedalAction>) {

    fun action(keyCode: Int): PedalAction? = keys[keyCode]

    fun keysOf(action: PedalAction): List<Int> = keys.filterValues { it == action }.keys.sorted()

    /** Affecte la touche à l'action (en la retirant d'où elle était). Les touches réservées au téléphone sont refusées. */
    fun assign(keyCode: Int, action: PedalAction): PedalMap =
        if (keyCode in RESERVED) this else PedalMap(keys + (keyCode to action))

    /** Retire toutes les touches d'une action. */
    fun clear(action: PedalAction): PedalMap = PedalMap(keys.filterValues { it != action })

    fun encode(): String = keys.entries.sortedBy { it.key }.joinToString(";") { "${it.key}=${it.value.key}" }

    companion object {
        // Codes de android.view.KeyEvent (stables depuis Android 1), recopiés pour rester testable sur ordinateur.
        const val KEY_HOME = 3
        const val KEY_BACK = 4
        const val KEY_UP = 19
        const val KEY_DOWN = 20
        const val KEY_LEFT = 21
        const val KEY_RIGHT = 22
        const val KEY_POWER = 26
        const val KEY_SPACE = 62
        const val KEY_ENTER = 66
        const val KEY_PAGE_UP = 92
        const val KEY_PAGE_DOWN = 93
        const val KEY_MEDIA_PLAY_PAUSE = 85
        const val KEY_MEDIA_NEXT = 87
        const val KEY_MEDIA_PREVIOUS = 88
        const val KEY_MEDIA_PLAY = 126
        const val KEY_MEDIA_PAUSE = 127
        const val KEY_APP_SWITCH = 187

        val RESERVED = setOf(0, KEY_HOME, KEY_BACK, KEY_POWER, KEY_APP_SWITCH)

        /** Réglage de départ, pour une pédale à deux boutons : l'un joue ou arrête, l'autre revient au début. */
        val DEFAULT = PedalMap(
            mapOf(
                KEY_PAGE_DOWN to PedalAction.PLAY_PAUSE,
                KEY_RIGHT to PedalAction.PLAY_PAUSE,
                KEY_DOWN to PedalAction.PLAY_PAUSE,
                KEY_SPACE to PedalAction.PLAY_PAUSE,
                KEY_ENTER to PedalAction.PLAY_PAUSE,
                KEY_MEDIA_PLAY_PAUSE to PedalAction.PLAY_PAUSE,
                KEY_MEDIA_PLAY to PedalAction.PLAY_PAUSE,
                KEY_MEDIA_PAUSE to PedalAction.PLAY_PAUSE,
                KEY_PAGE_UP to PedalAction.RESTART,
                KEY_LEFT to PedalAction.RESTART,
                KEY_UP to PedalAction.RESTART,
                KEY_MEDIA_PREVIOUS to PedalAction.RESTART,
                KEY_MEDIA_NEXT to PedalAction.NEXT_LOOP,
            ),
        )

        /** Relit [encode] ; un texte absent donne le réglage de départ, les entrées inconnues sont ignorées. */
        fun decode(text: String?): PedalMap {
            if (text == null) return DEFAULT
            val out = LinkedHashMap<Int, PedalAction>()
            for (part in text.split(';')) {
                val code = part.substringBefore('=').toIntOrNull() ?: continue
                val action = PedalAction.entries.firstOrNull { it.key == part.substringAfter('=', "") } ?: continue
                if (code !in RESERVED) out[code] = action
            }
            return PedalMap(out)
        }
    }
}
