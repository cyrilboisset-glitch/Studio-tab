package com.studiotab.app.update

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class UpdateParserTest {
    private val sample = """{"tag_name":"apk-claude-relaxed-bohr-htwesk","name":"APK de test — claude/relaxed-bohr-htwesk (build 3)","draft":false,
"assets":[{"url":"https://api.github.com/repos/o/r/releases/assets/900621520","id":900621520,"name":"StudioTab-debug.apk","label":"",
"uploader":{"login":"github-actions[bot]","id":41898282},"content_type":"application/vnd.android.package-archive","state":"uploaded","size":185426955,"download_count":0,
"browser_download_url":"https://github.com/o/r/releases/download/apk-claude-relaxed-bohr-htwesk/StudioTab-debug.apk"}],"body":"Compilé automatiquement"}"""

    @Test
    fun readsBuildUrlAndSize() {
        val info = UpdateParser.parse(sample)!!
        assertEquals(3, info.build)
        assertEquals(185426955L, info.sizeBytes)
        assertEquals("https://github.com/o/r/releases/download/apk-claude-relaxed-bohr-htwesk/StudioTab-debug.apk", info.url)
    }

    @Test
    fun refusesOtherHostsAndMissingAsset() {
        assertNull(UpdateParser.parse(sample.replace("https://github.com/o/r/releases/download", "https://exemple.org/x")))
        assertNull(UpdateParser.parse(sample.replace("StudioTab-debug.apk\",\"label", "autre.apk\",\"label")))
        assertNull(UpdateParser.parse("""{"message":"Not Found"}"""))
    }
}
