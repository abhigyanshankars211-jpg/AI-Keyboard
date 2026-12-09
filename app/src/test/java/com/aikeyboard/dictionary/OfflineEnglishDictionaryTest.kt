package com.aikeyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class OfflineEnglishDictionaryTest {
    private fun dictionary(): OfflineEnglishDictionary {
        val words = listOf(
            "color", "colour", "center", "centre", "organize", "organise",
            "school", "the", "trend", "friend", "from", "form"
        ).joinToString("\n")
        return OfflineEnglishDictionary.load(ByteArrayInputStream(words.toByteArray(Charsets.UTF_8)))
    }

    @Test fun bothRegionalSpellingsAreAccepted() {
        val d = dictionary()
        listOf("color", "colour", "center", "centre", "organize", "organise").forEach {
            assertTrue("Expected dictionary to contain $it", d.contains(it))
        }
    }

    @Test fun defaultDialectIsBoth() {
        assertEquals(OfflineEnglishDictionary.Dialect.BOTH, dictionary().dialect)
    }

    @Test fun exactWordsAreNeverAutoCorrected() {
        val d = dictionary()
        assertNull(d.highConfidenceAutoCorrection("color"))
        assertNull(d.highConfidenceAutoCorrection("colour"))
    }

    @Test fun uniqueOneEditTypoCanBeCorrected() {
        assertEquals("school", dictionary().highConfidenceAutoCorrection("scholl"))
    }

    @Test fun shortWordsAndAmbiguousCandidatesAreNotAutoCorrected() {
        val d = dictionary()
        assertNull(d.highConfidenceAutoCorrection("the"))
        assertNull(d.highConfidenceAutoCorrection("form"))
        assertNull(d.highConfidenceAutoCorrection("frend"))
    }

    @Test fun mixedCaseTokensAreLeftUntouched() {
        val d = dictionary()
        assertNull(d.highConfidenceAutoCorrection("London"))
        assertNull(d.highConfidenceAutoCorrection("iPhone"))
    }

    @Test fun suggestionsAreOrderedByDistance() {
        val suggestions = dictionary().suggest("scholl", maxDistance = 2, limit = 3)
        assertTrue(suggestions.isNotEmpty())
        assertEquals(1, suggestions.first().distance)
        assertEquals("school", suggestions.first().word)
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyWordListIsRejected() {
        OfflineEnglishDictionary.load(ByteArrayInputStream(ByteArray(0)))
    }
}
