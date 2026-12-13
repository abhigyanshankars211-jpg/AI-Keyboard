package com.aikeyboard.grammar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class OfflineGrammarEngineTest {
    @Test fun autoApplyOnlyForHighConfidenceEnglishRule() {
        val engine = OfflineGrammarEngine()
        val english = engine.analyze("I has a book")

        assertEquals("I have a book", english.corrected)
        assertTrue(english.shouldAutoApply)

        val hinglish = engine.analyze("main ghar ja raha hu")
        assertEquals("main ghar ja raha hu", hinglish.corrected)
        assertFalse(hinglish.shouldAutoApply)
    }

    @Test fun loadsFrequencyDictionaryFromTsv() {
        val engine = OfflineGrammarEngine()
        val dictionary = "hello\t100\nworld\t50\n"
        engine.loadFrequencyDictionary(ByteArrayInputStream(dictionary.toByteArray()))

        assertTrue(engine.isKnownWord("hello"))
        assertEquals("world", engine.spellingSuggestions("wurld").first())
    }
}
