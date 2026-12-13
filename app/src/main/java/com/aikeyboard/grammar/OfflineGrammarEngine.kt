package com.aikeyboard.grammar

import com.aikeyboard.grammar.rules.BasicEnglishRules
import com.aikeyboard.grammar.spelling.SymSpellIndex
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/**
 * First offline engine slice. No network, Android service, or cloud-provider dependency.
 * Dictionary loading is explicit so a reviewed data pack can be added independently.
 */
class OfflineGrammarEngine(
    private val languageGuard: LanguageGuard = LanguageGuard(),
    private val spellIndex: SymSpellIndex = SymSpellIndex(),
    private val grammarRules: BasicEnglishRules = BasicEnglishRules()
) {
    fun loadFrequencyDictionary(input: InputStream) {
        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
            lines.forEach { line ->
                val fields = line.trim().split('\\t')
                val word = fields.firstOrNull().orEmpty()
                val frequency = fields.getOrNull(1)?.toLongOrNull() ?: 1L
                if (word.isNotBlank() && word.all { it.isLetter() }) {
                    spellIndex.addWord(word, frequency)
                }
            }
        }
    }

    fun analyze(sentence: String): GrammarResult {
        val language = languageGuard.detect(sentence)
        if (language != TextLanguage.ENGLISH) {
            return GrammarResult(sentence, sentence, language, emptyList(), false)
        }

        val corrected = grammarRules.correct(sentence)
        val issues = if (corrected == sentence) emptyList() else listOf(
            GrammarIssue(
                start = 0,
                end = sentence.length,
                original = sentence,
                replacement = corrected,
                ruleId = "basic-subject-verb",
                confidence = 0.99f
            )
        )
        return GrammarResult(
            original = sentence,
            corrected = corrected,
            language = language,
            issues = issues,
            shouldAutoApply = issues.isNotEmpty() && issues.all { it.confidence >= 0.98f }
        )
    }

    fun spellingSuggestions(word: String, limit: Int = 5): List<String> =
        spellIndex.suggest(word, limit)

    fun isKnownWord(word: String): Boolean = spellIndex.contains(word)
}
