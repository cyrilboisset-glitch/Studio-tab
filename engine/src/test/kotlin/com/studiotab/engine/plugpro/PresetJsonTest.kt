package com.studiotab.engine.plugpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Locale
import java.util.Random

class PresetJsonTest {
    private fun norm(s: String) = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun ok(text: String): PresetImport.Ok = when (val r = PresetJson.parse(text)) {
        is PresetImport.Ok -> r
        is PresetImport.Failed -> fail("Rejeté : ${r.errors}").let { throw IllegalStateException() }
    }

    private fun errors(text: String): List<String> = when (val r = PresetJson.parse(text)) {
        is PresetImport.Failed -> r.errors
        is PresetImport.Ok -> fail("Accepté à tort").let { throw IllegalStateException() }
    }

    private fun assertSame(msg: String, a: PlugProPreset, b: PlugProPreset) {
        assertEquals("$msg niveau", a.master, b.master)
        assertEquals("$msg ordre", a.order, b.order)
        for (m in a.modules) {
            val o = b.module(m.def.key)
            assertEquals("$msg ${m.def.key} effet", m.effectPos, o.effectPos)
            assertEquals("$msg ${m.def.key} actif", m.enabled, o.enabled)
            assertEquals("$msg ${m.def.key} valeurs", m.values.toList(), o.values.toList())
        }
    }

    private fun randomPreset(r: Random): PlugProPreset {
        val p = PlugProPreset.defaults()
        for (m in p.modules) {
            m.effectPos = r.nextInt(m.def.effects.size)
            m.enabled = r.nextBoolean()
            m.values = IntArray(m.effect.params.size) { i -> r.nextInt(PlugProValues.max(m.effect.params[i]) + 1) }
        }
        p.master = r.nextInt(101)
        p.order = PlugProPreset.DEFAULT_ORDER.shuffled(r)
        return p
    }

    // ------------------------------------------------------------------ JSON minimal

    @Test
    fun jsonRoundTripAndEscapes() {
        val v = linkedMapOf<String, Any?>(
            "a" to "é \"guillemets\" \\ \n tab\t",
            "b" to listOf(1, 2, 3),
            "c" to linkedMapOf("x" to true, "y" to null, "z" to 1.5),
            "d" to emptyList<Any?>(),
        )
        val back = MiniJson.parse(MiniJson.write(v)) as Map<*, *>
        assertEquals("é \"guillemets\" \\ \n tab\t", back["a"])
        assertEquals(listOf(1.0, 2.0, 3.0), back["b"])
        assertEquals(1.5, (back["c"] as Map<*, *>)["z"])
        assertEquals("A", MiniJson.parse("\"\\u0041\""))
    }

    @Test
    fun jsonErrorsSayWhere() {
        val e = errors("{\n  \"nom\": \"x\",\n  \"modules\": {\"amp\": }\n}")
        assertTrue(e.toString(), e[0].contains("ligne 3"))
        assertTrue(errors("{\"a\": 1,}")[0].startsWith("JSON invalide"))
        assertTrue(errors("{\"a\": 1} xx")[0].contains("texte en trop"))
        assertTrue(errors("{\"a\": 1, \"a\": 2}")[0].contains("deux fois"))
        assertTrue(errors("")[0].contains("vide"))
        assertTrue(errors("42")[0].contains("objet"))
    }

    // ------------------------------------------------------------------ catalogue

    @Test
    fun namesAreUniqueSoLookupIsUnambiguous() {
        for (m in PlugProCatalog.modules) {
            val eff = m.effects.map { norm(it.name) }
            assertEquals("effets de ${m.key}", eff.size, eff.toSet().size)
            for (e in m.effects) {
                val ps = e.params.map { norm(it.name) }
                assertEquals("réglages de ${e.name}", ps.size, ps.toSet().size)
            }
        }
    }

    // ------------------------------------------------------------------ aller-retour

    @Test
    fun randomPresetsSurviveWriteThenParse() {
        val r = Random(12345)
        repeat(300) { n ->
            val p = randomPreset(r)
            val text = PresetJson.write(listOf(PresetFile("Test $n", "guitare", "Une note, avec « accents ».", p)))
            val back = ok(text).presets.single()
            assertEquals("Test $n", back.name)
            assertEquals("guitare", back.instrument)
            assertEquals("Une note, avec « accents ».", back.notes)
            assertSame("preset $n", p, back.preset)
        }
    }

    @Test
    fun everyWireValueOfEveryKindRoundTrips() {
        // Un réglage représentatif de chaque genre, toutes les valeurs de 0 à 100.
        val seen = HashSet<ParamKind>()
        for (m in PlugProCatalog.modules) for ((pos, e) in m.effects.withIndex()) for ((pi, d) in e.params.withIndex()) {
            if (!seen.add(d.kind)) continue
            for (v in 0..PlugProValues.max(d)) {
                val p = PlugProPreset.defaults()
                p.selectEffect(m.key, pos)
                p.module(m.key).values[pi] = v
                val back = ok(PresetJson.write(listOf(PresetFile("t", null, null, p)))).presets.single().preset
                assertEquals("${e.name}/${d.name} ${d.kind} = $v", v, back.module(m.key).values[pi])
            }
        }
        assertEquals(ParamKind.entries.toSet(), seen)
    }

    @Test
    fun bundleRoundTrip() {
        val r = Random(7)
        val files = (1..5).map { PresetFile("Preset $it", null, null, randomPreset(r)) }
        val res = ok(PresetJson.write(files))
        assertEquals(5, res.presets.size)
        files.forEachIndexed { i, f -> assertSame("lot $i", f.preset, res.presets[i].preset) }
    }

    @Test
    fun parsedPresetsCanBeSentToTheDevice() {
        val r = Random(99)
        repeat(50) {
            val p = ok(PresetJson.write(listOf(PresetFile("t", null, null, randomPreset(r))))).presets.single().preset
            assertTrue(p.messagesFull().isNotEmpty())
            assertNotNull(PresetCodec.decode(PresetCodec.encode(p)))
        }
    }

    // ------------------------------------------------------------------ fichiers écrits à la main

    @Test
    fun handWrittenPreset() {
        val res = ok(
            """
            {
              "format": "studiotab-preset", "version": 1,
              "nom": "Test à la main", "instrument": "guitare", "notes": "Hypothèse.",
              "niveau": 60,
              "modules": {
                "gate": {"effet": "Noise Gate", "reglages": {"Sensitivity": 40}},
                "amp": {"effet": "plexi100", "reglages": {"gain": 72, "Presence": 55}},
                "cab": {"effet": "m1960av", "reglages": {"Low Cut": "80 Hz", "High Cut": "8 kHz", "Level": "+1.5 dB"}},
                "delay": {"effet": "Digital Delay", "reglages": {"Time": "420 ms", "Feedback": 30}},
                "reverb": {"effet": "Spring", "actif": false}
              }
            }
            """.trimIndent(),
        )
        val p = res.presets.single().preset
        assertEquals(60, p.master)
        val amp = p.module("amp")
        assertEquals("Plexi 100", amp.effect.name)
        assertTrue(amp.enabled)
        assertEquals(72, amp.values[amp.effect.params.indexOfFirst { it.name == "Gain" }])
        // Un réglage non cité garde sa valeur par défaut.
        assertEquals(66, amp.values[amp.effect.params.indexOfFirst { it.name == "Master" }])
        val cab = p.module("cab")
        assertEquals("M1960AV", cab.effect.name)
        assertEquals(21, cab.values[cab.effect.params.indexOfFirst { it.name == "Low Cut" }]) // (80-20)/280
        assertEquals(34, cab.values[cab.effect.params.indexOfFirst { it.name == "High Cut" }]) // log(8000/5000)/log(4)
        assertEquals(56, cab.values[cab.effect.params.indexOfFirst { it.name == "Level" }])
        val delay = p.module("delay")
        val t = delay.effect.params.first { it.name == "Time" }
        assertEquals(
            0.42,
            PlugProValues.delaySeconds(t.kind, delay.values[delay.effect.params.indexOf(t)]),
            0.004,
        )
        // Les modules absents sont coupés ; « actif: false » coupe aussi.
        for (k in listOf("comp", "efx", "mod", "eq")) assertTrue("$k", !p.module(k).enabled)
        assertTrue(!p.module("reverb").enabled)
        assertTrue(p.module("gate").enabled && p.module("delay").enabled)
        assertEquals(PlugProPreset.DEFAULT_ORDER, p.order)
        assertTrue(res.warnings.isEmpty())
    }

    @Test
    fun orderAndListRoot() {
        val res = ok(
            """
            [ {"nom": "A", "ordre": ["amp","cab","gate","comp","efx","mod","eq","delay","reverb"], "modules": {"amp": {}}},
              {"nom": "B", "modules": {}} ]
            """.trimIndent(),
        )
        assertEquals(2, res.presets.size)
        assertEquals(listOf(3, 9, 5, 1, 2, 6, 4, 7, 8), res.presets[0].preset.order)
        assertTrue(res.presets[0].preset.module("amp").enabled)
        assertTrue(!res.presets[1].preset.module("amp").enabled)
    }

    @Test
    fun switchByNameAndUnknownTopLevelKeyIsOnlyAWarning() {
        val res = ok(
            """{"nom": "S", "notess": "faute de frappe", "modules": {"amp": {"effet": "Jazz Clean", "reglages": {"Bright": "Off"}}}}""",
        )
        val amp = res.presets.single().preset.module("amp")
        assertEquals(0, amp.values[amp.effect.params.indexOfFirst { it.name == "Bright" }])
        assertEquals(1, res.warnings.size)
        assertTrue(res.warnings[0].contains("notess"))
    }

    // ------------------------------------------------------------------ erreurs

    @Test
    fun unknownEffectListsTheChoices() {
        val e = errors("""{"nom": "x", "modules": {"amp": {"effet": "Plexi 101"}}}""")
        assertEquals(1, e.size)
        assertTrue(e[0], e[0].startsWith("modules.amp.effet"))
        assertTrue(e[0], e[0].contains("Plexi 100") && e[0].contains("Dual Rect"))
        val cab = errors("""{"nom": "x", "modules": {"cab": {"effet": "nope"}}}""")[0]
        assertTrue(cab, cab.contains("IR perso 1 à 20") && !cab.contains("IR perso 7,"))
    }

    @Test
    fun problemsAreAllReportedWithTheirPath() {
        val e = errors(
            """
            {"nom": "Cumul", "niveau": 120, "modules": {
              "amp": {"effet": "Plexi 100", "reglages": {"Gain": 150, "Volume": 10, "Bass": 12.5}},
              "bidule": {},
              "cab": {"reglages": {"Low Cut": "80"}, "couleur": 1}
            }}
            """.trimIndent(),
        )
        val all = e.joinToString("\n")
        assertTrue(all, all.contains("niveau : doit être un entier de 0 à 100"))
        assertTrue(all, all.contains("modules.amp.reglages.Gain : 150 est hors de 0 à 100"))
        assertTrue(all, all.contains("modules.amp.reglages.Volume : réglage inconnu pour « Plexi 100 »"))
        assertTrue(all, all.contains("modules.amp.reglages.Bass : doit être un entier"))
        assertTrue(all, all.contains("modules.bidule : module inconnu"))
        assertTrue(all, all.contains("modules.cab.reglages.Low Cut") && all.contains("écrivez par exemple \"80 Hz\""))
        assertTrue(all, all.contains("modules.cab.couleur : champ inconnu"))
    }

    @Test
    fun humanUnitsAreRangeChecked() {
        fun err(cab: String) = errors("""{"nom": "x", "modules": {"cab": {"reglages": {$cab}}}}""")[0]
        assertTrue(err("\"Low Cut\": \"500 Hz\"").contains("hors de 20 à 300 Hz"))
        assertTrue(err("\"High Cut\": \"2 kHz\"").contains("hors de 5 à 20 kHz"))
        assertTrue(err("\"Level\": \"+20 dB\"").contains("hors de −12 à +12 dB"))
        val d = errors("""{"nom": "x", "modules": {"delay": {"effet": "Analog", "reglages": {"Rate": "3000 ms"}}}}""")[0]
        assertTrue(d, d.contains("hors de") && d.contains("ms pour cet effet"))
    }

    @Test
    fun structureErrors() {
        assertTrue(errors("""{"modules": {}}""")[0].contains("nom"))
        assertTrue(errors("""{"nom": "x"}""")[0].contains("modules"))
        assertTrue(errors("""{"nom": "x", "version": 2, "modules": {}}""")[0].contains("plus récente"))
        assertTrue(errors("""{"format": "autre", "nom": "x", "modules": {}}""")[0].contains("format"))
        assertTrue(errors("""{"nom": "x", "ordre": ["amp"], "modules": {}}""")[0].contains("9 modules"))
        assertTrue(errors("""{"nom": "x", "ordre": ["amp","amp","cab","gate","comp","efx","mod","eq","delay"], "modules": {}}""")[0].contains("9 modules"))
        assertTrue(errors("""{"nom": "${"x".repeat(81)}", "modules": {}}""")[0].contains("trop long"))
        assertTrue(errors("""{"nom": "x", "modules": {"amp": 3}}""")[0].contains("modules.amp"))
        assertTrue(errors("""{"presets": []}""")[0].contains("aucun preset"))
    }

    @Test
    fun errorsInABundleNameThePreset() {
        val e = errors("""{"presets": [{"nom": "Bon", "modules": {}}, {"nom": "Mauvais", "modules": {"amp": {"effet": "zzz"}}}]}""")
        assertTrue(e[0], e[0].startsWith("presets[2] « Mauvais » › modules.amp.effet"))
    }

    @Test
    fun errorListIsCapped() {
        val bad = (1..30).joinToString(",") { "\"m$it\": {}" }
        val e = errors("""{"nom": "x", "modules": {$bad}}""")
        assertEquals(11, e.size)
        assertTrue(e.last().contains("autre(s) problème(s)"))
    }

    @Test
    fun tooManyPresetsAreRefused() {
        val one = """{"nom": "x", "modules": {}}"""
        val text = "[" + (1..(PresetJson.MAX_PRESETS + 1)).joinToString(",") { one } + "]"
        assertTrue(errors(text)[0].contains("trop de presets"))
    }

    @Test
    fun fileCanBeWrittenToTheModelAndReadBack() {
        // Ce que l'appli exporte doit rester lisible : des noms, pas des numéros.
        val text = PresetJson.write(listOf(PresetFile("Lisible", "basse", null, PlugProPreset.defaults())))
        assertTrue(text, text.contains("\"effet\": \"Plexi") || text.contains("\"effet\": \"Jazz Clean\""))
        assertTrue(text, text.contains("\"Low Cut\": \"20.0 Hz\""))
        assertTrue(text.startsWith("{\n  \"format\": \"studiotab-preset\""))
    }

    @Test
    fun theDocumentedExampleIsValid() {
        val f = java.io.File("../docs/exemple-preset.json")
        assertTrue("fichier d'exemple absent : ${f.absolutePath}", f.exists())
        val res = ok(f.readText())
        assertTrue(res.warnings.toString(), res.warnings.isEmpty())
        val p = res.presets.single().preset
        assertEquals("Plexi 100", p.module("amp").effect.name)
        assertEquals("T Screamer", p.module("efx").effect.name)
        assertTrue(!p.module("efx").enabled)
    }

    @Test
    fun songAndInstrumentRoundTrip() {
        val f = PresetFile("Hysteria (basse)", "basse", null, PlugProPreset.defaults(), song = "Muse - Hysteria")
        val text = PresetJson.write(listOf(f))
        assertTrue(text, text.contains("\"morceau\": \"Muse - Hysteria\""))
        val back = ok(text)
        assertEquals("Muse - Hysteria", back.presets.single().song)
        assertTrue(back.warnings.isEmpty())
        // Dans un lot aussi.
        val g = PresetFile("Hysteria (guitare)", "guitare", null, PlugProPreset.defaults(), song = "Muse - Hysteria")
        assertEquals(listOf("Muse - Hysteria", "Muse - Hysteria"), ok(PresetJson.write(listOf(f, g))).presets.map { it.song })
    }

    @Test
    fun songWithoutAKnownInstrumentWarns() {
        val res = ok("""{"nom": "x", "morceau": "A - B", "instrument": "banjo", "modules": {}}""")
        assertEquals(1, res.warnings.size)
        assertTrue(res.warnings[0].contains("guitare") && res.warnings[0].contains("basse"))
        assertTrue(ok("""{"nom": "x", "morceau": "A - B", "instrument": "Basse", "modules": {}}""").warnings.isEmpty())
        assertTrue(errors("""{"nom": "x", "morceau": 12, "modules": {}}""")[0].contains("morceau"))
    }

    @Test
    fun songMatchingIgnoresAccentsCaseAndPunctuation() {
        assertEquals(SongMatch.key("Muse - Hysteria"), SongMatch.key("muse – HYSTERIA"))
        assertEquals(SongMatch.key("Beyoncé - Halo"), SongMatch.key("Beyonce - Halo"))
        assertTrue(SongMatch.key("AC/DC - Thunderstruck") != SongMatch.key("ACDC - Thunderstruck 2"))
        assertEquals("guitare", SongMatch.slotOf("Guitare électrique"))
        assertEquals("guitare", SongMatch.slotOf("guitar"))
        assertEquals("basse", SongMatch.slotOf("BASSE"))
        assertEquals("basse", SongMatch.slotOf("bass"))
        assertEquals(null, SongMatch.slotOf("piano"))
        assertEquals(null, SongMatch.slotOf(null))
    }
}
