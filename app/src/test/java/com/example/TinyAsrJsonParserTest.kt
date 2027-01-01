package com.example

import com.example.core.speech.TinyAsrSpeechEngine
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TinyAsrJsonParserTest {

    @Test
    fun joinsWordsAndHonorsJoinFlag() {
        val json = """
            [
              {"text":"Hello","start":0.1,"end":0.4},
              {"text":",","start":0.4,"end":0.45,"join":true},
              {"text":"world","start":0.5,"end":0.9},
              {"text":"!","start":0.9,"end":0.95,"join":true}
            ]
        """.trimIndent()
        assertEquals("Hello, world!", TinyAsrSpeechEngine.parseWordsJson(json))
    }

    @Test
    fun handlesEmptyAndNullPayloads() {
        assertEquals("", TinyAsrSpeechEngine.parseWordsJson(null))
        assertEquals("", TinyAsrSpeechEngine.parseWordsJson(""))
        assertEquals("", TinyAsrSpeechEngine.parseWordsJson("[]"))
    }

    @Test
    fun resolvesSingleLanguageSafely() {
        assertEquals("bn", TinyAsrSpeechEngine.resolveBestLanguage(listOf("bn"), null))
        assertEquals("bn", TinyAsrSpeechEngine.resolveBestLanguage(listOf("bn"), "en"))
        assertEquals("bn", TinyAsrSpeechEngine.resolveBestLanguage(listOf("gu", "bn", "pa"), "bn"))
        assertEquals("gu", TinyAsrSpeechEngine.resolveBestLanguage(listOf("gu", "bn", "pa"), "BN_INVALID"))
        assertEquals("bn", TinyAsrSpeechEngine.resolveBestLanguage(listOf("gu", "bn", "pa"), "BN"))
        assertEquals("", TinyAsrSpeechEngine.resolveBestLanguage(emptyList(), "bn"))
    }
}
