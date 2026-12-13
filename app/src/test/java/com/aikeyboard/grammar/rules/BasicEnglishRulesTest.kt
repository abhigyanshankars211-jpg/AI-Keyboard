package com.aikeyboard.grammar.rules

import org.junit.Assert.assertEquals
import org.junit.Test

class BasicEnglishRulesTest {
    private val rules = BasicEnglishRules()

    @Test fun fixesSubjectVerbAgreement() {
        assertEquals("I have a book", rules.correct("I has a book"))
        assertEquals("He has a pen", rules.correct("he have a pen"))
        assertEquals("They were late", rules.correct("they was late"))
    }

    @Test fun capitalizesSentenceStart() {
        assertEquals("Today is sunny", rules.correct("today is sunny"))
    }

    @Test fun leavesAlreadyCorrectSentenceUnchanged() {
        assertEquals("We are ready.", rules.correct("We are ready."))
    }
}
