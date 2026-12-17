package com.andyread.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class WordLookupServiceTest {

    @Test
    fun `normalizeLookupWord strips quotes and trailing punctuation`() {
        assertEquals("typography", WordLookupService.normalizeLookupWord("“typography,”"))
        assertEquals("serendipity", WordLookupService.normalizeLookupWord("  serendipity!  "))
        assertEquals("hello", WordLookupService.normalizeLookupWord("hello world"))
    }

    @Test
    fun `parseDictionaryApiJson extracts phonetic, part of speech, definition, and example`() {
        val sampleJson = """
            [
              {
                "word": "ephemeral",
                "phonetic": "/ɪˈfɛm.ə.ɹəl/",
                "meanings": [
                  {
                    "partOfSpeech": "adjective",
                    "definitions": [
                      {
                        "definition": "Lasting for a very short time.",
                        "example": "Fashions are ephemeral."
                      }
                    ]
                  }
                ]
              }
            ]
        """.trimIndent()

        val result = WordLookupService.parseDictionaryApiJson("ephemeral", sampleJson)
        assertFalse(result.isLoading)
        assertNull(result.fallbackMessage)
        assertEquals("ephemeral", result.word)
        assertEquals("/ɪˈfɛm.ə.ɹəl/", result.phonetic)
        assertEquals(1, result.entries.size)
        assertEquals("adjective", result.entries[0].partOfSpeech)
        assertEquals("Lasting for a very short time.", result.entries[0].definition)
        assertEquals("Fashions are ephemeral.", result.entries[0].example)
    }
}
