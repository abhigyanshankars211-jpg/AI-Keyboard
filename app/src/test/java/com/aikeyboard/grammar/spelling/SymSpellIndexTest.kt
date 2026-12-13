package com.aikeyboard.grammar.spelling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SymSpellIndexTest {
    @Test fun suggestsNearWordsAndRanksByFrequency() {
        val index = SymSpellIndex(maxEditDistance = 2)
        index.addWord("spelling", 100)
        index.addWord("selling", 10)

        assertEquals("spelling", index.suggest("speling", 5).first())
    }

    @Test fun knownWordHasNoSuggestions() {
        val index = SymSpellIndex()
        index.addWord("hello", 50)

        assertTrue(index.contains("HELLO"))
        assertTrue(index.suggest("hello").isEmpty())
    }

    @Test fun ambiguousNearestCandidatesAreNotAutoCorrected() {
        val index = SymSpellIndex()
        index.addWord("cat", 10)
        index.addWord("bat", 10)

        assertEquals(null, index.correctionCandidate("at"))
    }

    @Test fun blankInputHasNoSuggestions() {
        assertTrue(SymSpellIndex().suggest(" ").isEmpty())
    }
}
