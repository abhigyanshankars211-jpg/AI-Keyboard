package com.aikeyboard.grammar

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageGuardTest {
    private val guard = LanguageGuard()

    @Test fun detectsPlainEnglish() {
        assertEquals(TextLanguage.ENGLISH, guard.detect("I am going home"))
    }

    @Test fun blocksRomanHindi() {
        assertEquals(TextLanguage.HINGLISH, guard.detect("main ghar ja raha hu"))
    }

    @Test fun blocksMixedEnglishAndRomanHindi() {
        assertEquals(TextLanguage.HINGLISH, guard.detect("I am ghar ja raha"))
    }

    @Test fun blocksDevanagariHindi() {
        assertEquals(TextLanguage.HINDI, guard.detect("मुझे घर जाना है"))
    }

    @Test fun blankTextIsUnknown() {
        assertEquals(TextLanguage.UNKNOWN, guard.detect("   "))
    }
}
