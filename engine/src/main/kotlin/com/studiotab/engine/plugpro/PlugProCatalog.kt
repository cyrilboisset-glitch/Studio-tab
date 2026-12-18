// FICHIER GÉNÉRÉ par tools/gen_plugpro_catalog.py : ne pas modifier à la main.
//
// Catalogue des effets du NUX Mighty Plug Pro (noms, numéros de CC, positions dans le preset,
// valeurs par défaut). Dérivé du projet Mightier Amp, (c) 2020-2021 Dian Iliev (Tuntorius),
// licence MIT : https://github.com/tuntorius/mightier_amp
package com.studiotab.engine.plugpro

/** Façon d'afficher et de convertir la valeur brute (0..100 sur le fil) d'un réglage. */
enum class ParamKind {
    PERCENT, DB12, DB15, LOWFREQ, HIGHFREQ, SWITCH,

    /** Temps de delay : la valeur 0..100 se convertit en durée par une table propre à chaque delay. */
    TEMPO, TEMPO_ANALOG, TEMPO_TAPE, TEMPO_MOD,
}

class ParamDef(
    val name: String,
    /** Position de la valeur dans le bloc de données d'un preset. */
    val payloadIndex: Int,
    /** Numéro de CC MIDI pour le réglage en direct, ou -1 s'il n'existe pas. */
    val cc: Int,
    val kind: ParamKind,
    /** Valeur par défaut, en valeur brute du fil. */
    val default: Int,
    val switchLabels: List<String> = emptyList(),
)

class EffectDef(
    val name: String,
    /** Numéro de l'effet dans son module (valeur de l'en-tête). */
    val index: Int,
    val category: String?,
    val params: List<ParamDef>,
    /** Pour un ampli : numéro du baffle associé par défaut, ou -1. */
    val defaultCab: Int = -1,
)

class ModuleDef(
    val key: String,
    val title: String,
    /** Position de l'en-tête dans le preset ET numéro de CC de sélection/activation. */
    val head: Int,
    val effects: List<EffectDef>,
)

object PlugProCatalog {
    val modules: List<ModuleDef> = listOf(
        ModuleDef("gate", "Noise Gate", 5, listOf(
            EffectDef("Noise Gate", 1, null, listOf(
                ParamDef("Sensitivity", 49, 43, ParamKind.PERCENT, 50),
                ParamDef("Decay", 50, 44, ParamKind.PERCENT, 50),
            ), -1),
        )),
        ModuleDef("comp", "Compresseur", 1, listOf(
            EffectDef("Rose Comp", 1, null, listOf(
                ParamDef("Level", 16, 14, ParamKind.PERCENT, 50),
                ParamDef("Sustain", 15, 13, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("K Comp", 2, null, listOf(
                ParamDef("Level", 16, 14, ParamKind.PERCENT, 50),
                ParamDef("Sustain", 15, 13, ParamKind.PERCENT, 50),
                ParamDef("Clipping", 17, 15, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Studio Comp", 3, null, listOf(
                ParamDef("Gain", 17, 15, ParamKind.PERCENT, 50),
                ParamDef("Threshold", 15, 13, ParamKind.PERCENT, 50),
                ParamDef("Ratio", 16, 14, ParamKind.PERCENT, 50),
                ParamDef("Release", 18, 16, ParamKind.PERCENT, 50),
            ), -1),
        )),
        ModuleDef("efx", "Distorsion / EFX", 2, listOf(
            EffectDef("Distortion+", 1, null, listOf(
                ParamDef("Output", 20, 17, ParamKind.PERCENT, 75),
                ParamDef("Sensitivity", 21, 18, ParamKind.PERCENT, 80),
            ), -1),
            EffectDef("RC Boost", 2, null, listOf(
                ParamDef("Volume", 21, 18, ParamKind.PERCENT, 40),
                ParamDef("Gain", 20, 17, ParamKind.PERCENT, 35),
                ParamDef("Bass", 22, 19, ParamKind.PERCENT, 35),
                ParamDef("Treble", 23, 20, ParamKind.PERCENT, 70),
            ), -1),
            EffectDef("AC Boost", 3, null, listOf(
                ParamDef("Volume", 21, 18, ParamKind.PERCENT, 40),
                ParamDef("Gain", 20, 17, ParamKind.PERCENT, 60),
                ParamDef("Bass", 22, 19, ParamKind.PERCENT, 35),
                ParamDef("Treble", 23, 20, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Dist One", 4, null, listOf(
                ParamDef("Level", 20, 17, ParamKind.PERCENT, 50),
                ParamDef("Drive", 22, 19, ParamKind.PERCENT, 40),
                ParamDef("Tone", 21, 18, ParamKind.PERCENT, 55),
            ), -1),
            EffectDef("T Screamer", 5, null, listOf(
                ParamDef("Level", 22, 19, ParamKind.PERCENT, 55),
                ParamDef("Drive", 20, 17, ParamKind.PERCENT, 60),
                ParamDef("Tone", 21, 18, ParamKind.PERCENT, 60),
            ), -1),
            EffectDef("Blues Drive", 6, null, listOf(
                ParamDef("Level", 20, 17, ParamKind.PERCENT, 40),
                ParamDef("Gain", 22, 19, ParamKind.PERCENT, 65),
                ParamDef("Tone", 21, 18, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Morning Drive", 7, null, listOf(
                ParamDef("Volume", 20, 17, ParamKind.PERCENT, 50),
                ParamDef("Drive", 21, 18, ParamKind.PERCENT, 70),
                ParamDef("Tone", 22, 19, ParamKind.PERCENT, 65),
            ), -1),
            EffectDef("Eat Dist", 8, null, listOf(
                ParamDef("Volume", 22, 19, ParamKind.PERCENT, 60),
                ParamDef("Distortion", 20, 17, ParamKind.PERCENT, 65),
                ParamDef("Filter", 21, 18, ParamKind.PERCENT, 70),
            ), -1),
            EffectDef("Red Dirt", 9, null, listOf(
                ParamDef("Level", 22, 19, ParamKind.PERCENT, 50),
                ParamDef("Drive", 20, 17, ParamKind.PERCENT, 65),
                ParamDef("Tone", 21, 18, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Crunch", 10, null, listOf(
                ParamDef("Volume", 20, 17, ParamKind.PERCENT, 25),
                ParamDef("Gain", 22, 19, ParamKind.PERCENT, 45),
                ParamDef("Tone", 21, 18, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Muff Fuzz", 11, null, listOf(
                ParamDef("Volume", 20, 17, ParamKind.PERCENT, 40),
                ParamDef("Sustain", 22, 19, ParamKind.PERCENT, 40),
                ParamDef("Tone", 21, 18, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Katana", 12, null, listOf(
                ParamDef("Volume", 21, 18, ParamKind.PERCENT, 45),
                ParamDef("Boost", 20, 17, ParamKind.SWITCH, 0, listOf("Off", "On")),
            ), -1),
            EffectDef("ST Singer", 13, null, listOf(
                ParamDef("Volume", 20, 17, ParamKind.PERCENT, 50),
                ParamDef("Gain", 21, 18, ParamKind.PERCENT, 50),
                ParamDef("Filter", 22, 19, ParamKind.PERCENT, 40),
            ), -1),
            EffectDef("Touch Wah", 14, null, listOf(
                ParamDef("Type", 20, 17, ParamKind.SWITCH, 1, listOf("Cry", "VX", "Full", "Talk")),
                ParamDef("Wow", 21, 18, ParamKind.PERCENT, 35),
                ParamDef("Sense", 22, 19, ParamKind.PERCENT, 90),
                ParamDef("Level", 24, 21, ParamKind.PERCENT, 100),
                ParamDef("Up/Down Switch", 23, 20, ParamKind.SWITCH, 0, listOf("Bas", "Haut")),
            ), -1),
        )),
        ModuleDef("amp", "Ampli", 3, listOf(
            EffectDef("Jazz Clean", 1, "Guitar", listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 65),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 70),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 65),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 55),
                ParamDef("Bright", 32, 28, ParamKind.SWITCH, 1, listOf("Off", "On")),
            ), 1),
            EffectDef("Deluxe Rvb", 2, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 65),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 80),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 70),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 60),
            ), 2),
            EffectDef("Bass Mate", 3, "Bass", listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 60),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 85),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 60),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 70),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 55),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 100),
            ), 17),
            EffectDef("Tweedy", 4, "Guitar", listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 78),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 80),
                ParamDef("Tone", 32, 28, ParamKind.PERCENT, 68),
            ), 2),
            EffectDef("Twin Reverb", 5, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 50),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Bright", 32, 28, ParamKind.SWITCH, 1, listOf("Off", "On")),
            ), 3),
            EffectDef("Hiwire", 6, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 76),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 75),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 62),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 54),
            ), 4),
            EffectDef("Cali Crunch", 7, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 60),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 92),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 42),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 59),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 66),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 49),
            ), 5),
            EffectDef("Class A15", 8, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 50),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Cut", 32, 28, ParamKind.PERCENT, 50),
            ), 6),
            EffectDef("Class A30", 9, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 80),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 60),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 60),
                ParamDef("Cut", 32, 28, ParamKind.PERCENT, 40),
            ), 18),
            EffectDef("Plexi 100", 10, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 71),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 66),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 60),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 62),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 53),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 67),
            ), 7),
            EffectDef("Plexi 45", 11, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 26),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 53),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 60),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 62),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 53),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 67),
            ), 7),
            EffectDef("Brit 800", 12, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 44),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 81),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 35),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 71),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 52),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 58),
            ), 9),
            EffectDef("1987x50", 13, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 44),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 81),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 35),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 71),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 52),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 58),
            ), 10),
            EffectDef("Slo 100", 14, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 44),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 81),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 35),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 71),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 52),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 58),
            ), 11),
            EffectDef("Fireman HBE", 15, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 70),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 77),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 55),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 65),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 60),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 70),
            ), 12),
            EffectDef("Dual Rect", 16, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 60),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 70),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 55),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 65),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 65),
            ), 13),
            EffectDef("DIE VH4", 17, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 68),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 72),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 41),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 64),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 55),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 51),
            ), 14),
            EffectDef("Vibro King", 18, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 50),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Bright", 32, 28, ParamKind.SWITCH, 1, listOf("Off", "On")),
            ), 24),
            EffectDef("Budda", 19, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 50),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Cut", 32, 28, ParamKind.PERCENT, 50),
            ), 21),
            EffectDef("Mr. Z38", 20, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 44),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 81),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 35),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 71),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 52),
                ParamDef("Cut", 32, 28, ParamKind.PERCENT, 58),
            ), 22),
            EffectDef("Super Rvb", 21, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 65),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 70),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 65),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 55),
                ParamDef("Bright", 32, 28, ParamKind.SWITCH, 1, listOf("Off", "On")),
            ), 23),
            EffectDef("Brit Blues", 22, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 50),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 50),
            ), 7),
            EffectDef("Match D30", 23, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 50),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Cut", 32, 28, ParamKind.PERCENT, 50),
            ), 15),
            EffectDef("Brit 2000", 24, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 50),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 50),
            ), 9),
            EffectDef("Uber HiGain", 25, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 50),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 50),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
                ParamDef("Presence", 32, 28, ParamKind.PERCENT, 50),
            ), 16),
            EffectDef("AGL", 26, "Bass", listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 61),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 89),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 72),
                ParamDef("Mid Freq", 32, 28, ParamKind.PERCENT, 63),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 63),
            ), 25),
            EffectDef("MLD", 27, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 70),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 91),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 59),
                ParamDef("Mid Freq", 32, 28, ParamKind.PERCENT, 63),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 61),
            ), 31),
            EffectDef("Optima Air", 28, "Acoustic", listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 72),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 100),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
            ), 33),
            EffectDef("Stageman", 29, null, listOf(
                ParamDef("Gain", 27, 23, ParamKind.PERCENT, 60),
                ParamDef("Master", 28, 24, ParamKind.PERCENT, 90),
                ParamDef("Bass", 29, 25, ParamKind.PERCENT, 50),
                ParamDef("Middle", 30, 26, ParamKind.PERCENT, 50),
                ParamDef("Treble", 31, 27, ParamKind.PERCENT, 50),
            ), 34),
        )),
        ModuleDef("cab", "Baffle / IR", 9, listOf(
            EffectDef("JZ120", 1, "Electric IR", listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("DR112", 2, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("TR212", 3, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("HIWIRE412", 4, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("CALI 112", 5, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("A112", 6, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("GB412", 7, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("M1960AX", 8, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("M1960AV", 9, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("M1960TV", 10, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("SLO412", 11, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("FIREMAN 412", 12, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("RECT 412", 13, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("DIE412", 14, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("MATCH212", 15, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("UBER412", 16, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("BS410", 17, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("A212", 18, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("M1960AHW", 19, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("M1936", 20, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("BUDDA112", 21, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("Z212", 22, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("SUPERVERB410", 23, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("VIBROKING310", 24, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("AGL_DB810", 25, "Bass IR", listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("AMP_SV212", 26, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("AMP_SV410", 27, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("AMP_SV810", 28, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("BASSGUY410", 29, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("EDEN410", 30, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("MKB410", 31, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("G-HBIRD", 32, "Acoustic IR", listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("G-J15", 33, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("M-D45", 34, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 1", 35, "IR perso", listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 2", 36, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 3", 37, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 4", 38, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 5", 39, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 6", 40, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 7", 41, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 8", 42, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 9", 43, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 10", 44, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 11", 45, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 12", 46, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 13", 47, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 14", 48, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 15", 49, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 16", 50, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 17", 51, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 18", 52, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 19", 53, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
            EffectDef("IR perso 20", 54, null, listOf(
                ParamDef("Level", 78, 68, ParamKind.DB12, 50),
                ParamDef("Low Cut", 79, 69, ParamKind.LOWFREQ, 0),
                ParamDef("High Cut", 80, 70, ParamKind.HIGHFREQ, 100),
            ), -1),
        )),
        ModuleDef("eq", "Égaliseur", 4, listOf(
            EffectDef("6-Band", 1, null, listOf(
                ParamDef("100", 36, 31, ParamKind.DB15, 50),
                ParamDef("220", 37, 32, ParamKind.DB15, 50),
                ParamDef("500", 38, 33, ParamKind.DB15, 50),
                ParamDef("1.2K", 39, 34, ParamKind.DB15, 50),
                ParamDef("2.6K", 40, 35, ParamKind.DB15, 50),
                ParamDef("6.4K", 41, 36, ParamKind.DB15, 50),
            ), -1),
            EffectDef("10-Band", 3, null, listOf(
                ParamDef("Vol", 36, 31, ParamKind.DB15, 50),
                ParamDef("31", 37, 32, ParamKind.DB15, 50),
                ParamDef("62", 38, 33, ParamKind.DB15, 50),
                ParamDef("125", 39, 34, ParamKind.DB15, 50),
                ParamDef("250", 40, 35, ParamKind.DB15, 50),
                ParamDef("500", 41, 36, ParamKind.DB15, 50),
                ParamDef("1K", 42, 37, ParamKind.DB15, 50),
                ParamDef("2K", 43, 38, ParamKind.DB15, 50),
                ParamDef("4K", 44, 39, ParamKind.DB15, 50),
                ParamDef("8K", 45, 40, ParamKind.DB15, 50),
                ParamDef("16K", 46, 41, ParamKind.DB15, 50),
            ), -1),
        )),
        ModuleDef("mod", "Modulation", 6, listOf(
            EffectDef("CE-1", 1, null, listOf(
                ParamDef("Rate", 56, 49, ParamKind.PERCENT, 39),
                ParamDef("Depth", 55, 48, ParamKind.PERCENT, 60),
                ParamDef("Intensity", 54, 47, ParamKind.PERCENT, 32),
            ), -1),
            EffectDef("CE-2", 2, null, listOf(
                ParamDef("Rate", 54, 47, ParamKind.PERCENT, 50),
                ParamDef("Depth", 55, 48, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("ST Chorus", 3, null, listOf(
                ParamDef("Rate", 56, 49, ParamKind.PERCENT, 60),
                ParamDef("Width", 55, 48, ParamKind.PERCENT, 36),
                ParamDef("Intensity", 54, 47, ParamKind.PERCENT, 74),
            ), -1),
            EffectDef("Vibrato", 4, null, listOf(
                ParamDef("Rate", 54, 47, ParamKind.PERCENT, 56),
                ParamDef("Depth", 55, 48, ParamKind.PERCENT, 68),
            ), -1),
            EffectDef("Detune", 5, null, listOf(
                ParamDef("Shift-L", 54, 47, ParamKind.PERCENT, 54),
                ParamDef("Shift-R", 56, 49, ParamKind.PERCENT, 0),
                ParamDef("Mix", 55, 48, ParamKind.PERCENT, 80),
            ), -1),
            EffectDef("Flanger", 6, null, listOf(
                ParamDef("Rate", 55, 48, ParamKind.PERCENT, 59),
                ParamDef("Width", 56, 49, ParamKind.PERCENT, 63),
                ParamDef("Level", 54, 47, ParamKind.PERCENT, 59),
                ParamDef("Feedback", 57, 50, ParamKind.PERCENT, 63),
            ), -1),
            EffectDef("Phase 90", 7, null, listOf(
                ParamDef("Speed", 54, 47, ParamKind.PERCENT, 60),
            ), -1),
            EffectDef("Phase 100", 8, null, listOf(
                ParamDef("Speed", 55, 48, ParamKind.PERCENT, 39),
                ParamDef("Intensity", 54, 47, ParamKind.PERCENT, 60),
            ), -1),
            EffectDef("S.C.F.", 9, null, listOf(
                ParamDef("Speed", 54, 47, ParamKind.PERCENT, 60),
                ParamDef("Width", 55, 48, ParamKind.PERCENT, 70),
                ParamDef("Intensity", 57, 50, ParamKind.PERCENT, 60),
                ParamDef("Mode", 56, 49, ParamKind.SWITCH, 1, listOf("Chorus", "P.M.", "Flanger")),
            ), -1),
            EffectDef("U-Vibe", 10, null, listOf(
                ParamDef("Speed", 54, 47, ParamKind.PERCENT, 50),
                ParamDef("Volume", 55, 48, ParamKind.PERCENT, 80),
                ParamDef("Intensity", 56, 49, ParamKind.PERCENT, 80),
                ParamDef("Mode", 57, 50, ParamKind.SWITCH, 0, listOf("Chorus", "Vibrato")),
            ), -1),
            EffectDef("Tremolo", 11, null, listOf(
                ParamDef("Rate", 54, 47, ParamKind.PERCENT, 70),
                ParamDef("Depth", 55, 48, ParamKind.PERCENT, 15),
            ), -1),
            EffectDef("Rotary", 12, null, listOf(
                ParamDef("Speed", 55, 48, ParamKind.PERCENT, 50),
                ParamDef("Balance", 54, 47, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("SCH-1", 13, null, listOf(
                ParamDef("Rate", 54, 47, ParamKind.PERCENT, 30),
                ParamDef("Depth", 55, 48, ParamKind.PERCENT, 70),
                ParamDef("Tone", 56, 49, ParamKind.PERCENT, 60),
            ), -1),
            EffectDef("Mono Octave", 14, null, listOf(
                ParamDef("Sub", 54, 47, ParamKind.PERCENT, 50),
                ParamDef("Dry", 55, 48, ParamKind.PERCENT, 50),
                ParamDef("Up", 56, 49, ParamKind.PERCENT, 50),
            ), -1),
        )),
        ModuleDef("delay", "Delay", 7, listOf(
            EffectDef("Analog", 1, null, listOf(
                ParamDef("Intensity", 63, 55, ParamKind.PERCENT, 52),
                ParamDef("Rate", 61, 53, ParamKind.TEMPO_ANALOG, 34),
                ParamDef("Echo", 62, 54, ParamKind.PERCENT, 45),
            ), -1),
            EffectDef("Digital Delay", 2, null, listOf(
                ParamDef("E.Level", 61, 53, ParamKind.PERCENT, 49),
                ParamDef("Time", 63, 55, ParamKind.TEMPO, 48),
                ParamDef("Feedback", 62, 54, ParamKind.PERCENT, 68),
            ), -1),
            EffectDef("Modulation", 3, null, listOf(
                ParamDef("Level", 62, 54, ParamKind.PERCENT, 68),
                ParamDef("Time", 61, 53, ParamKind.TEMPO_MOD, 49),
                ParamDef("Repeat", 64, 56, ParamKind.PERCENT, 48),
                ParamDef("Mod", 63, 55, ParamKind.PERCENT, 68),
            ), -1),
            EffectDef("Tape Echo", 4, null, listOf(
                ParamDef("Level", 62, 54, ParamKind.PERCENT, 43),
                ParamDef("Time", 61, 53, ParamKind.TEMPO_TAPE, 61),
                ParamDef("Repeat", 63, 55, ParamKind.PERCENT, 56),
            ), -1),
            EffectDef("Pan Delay", 5, null, listOf(
                ParamDef("Level", 63, 55, ParamKind.PERCENT, 45),
                ParamDef("Time", 61, 53, ParamKind.TEMPO, 50),
                ParamDef("Repeat", 62, 54, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Phi Delay", 6, null, listOf(
                ParamDef("Time", 61, 53, ParamKind.TEMPO, 50),
                ParamDef("Repeat", 62, 54, ParamKind.PERCENT, 50),
                ParamDef("Mix", 63, 55, ParamKind.PERCENT, 45),
            ), -1),
        )),
        ModuleDef("reverb", "Reverb", 8, listOf(
            EffectDef("Room", 1, null, listOf(
                ParamDef("Level", 72, 63, ParamKind.PERCENT, 50),
                ParamDef("Decay", 70, 61, ParamKind.PERCENT, 50),
                ParamDef("Tone", 71, 62, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Hall", 2, null, listOf(
                ParamDef("Level", 73, 64, ParamKind.PERCENT, 50),
                ParamDef("Decay", 70, 61, ParamKind.PERCENT, 50),
                ParamDef("Pre Delay", 71, 62, ParamKind.PERCENT, 50),
                ParamDef("Liveliness", 72, 63, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Plate", 3, null, listOf(
                ParamDef("Level", 71, 62, ParamKind.PERCENT, 50),
                ParamDef("Decay", 70, 61, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Spring", 4, null, listOf(
                ParamDef("Level", 71, 62, ParamKind.PERCENT, 50),
                ParamDef("Decay", 70, 61, ParamKind.PERCENT, 32),
            ), -1),
            EffectDef("Shimmer", 5, null, listOf(
                ParamDef("Mix", 70, 61, ParamKind.PERCENT, 50),
                ParamDef("Decay", 71, 62, ParamKind.PERCENT, 50),
                ParamDef("Shimmer", 72, 63, ParamKind.PERCENT, 50),
            ), -1),
            EffectDef("Damp", 6, null, listOf(
                ParamDef("Mix", 70, 61, ParamKind.PERCENT, 50),
                ParamDef("Depth", 71, 62, ParamKind.PERCENT, 50),
            ), -1),
        )),
    )
}
