package com.aikeyboard.grammar.rules

/** Conservative deterministic rules; context-sensitive rewrites are intentionally excluded. */
class BasicEnglishRules {
    fun correct(sentence: String): String {
        var result = sentence
        val rules = listOf(
            Regex("\\bI\\s+has\\b", RegexOption.IGNORE_CASE) to "I have",
            Regex("\\bhe\\s+have\\b", RegexOption.IGNORE_CASE) to "he has",
            Regex("\\bshe\\s+have\\b", RegexOption.IGNORE_CASE) to "she has",
            Regex("\\bit\\s+have\\b", RegexOption.IGNORE_CASE) to "it has",
            Regex("\\bhe\\s+don't\\b", RegexOption.IGNORE_CASE) to "he doesn't",
            Regex("\\bshe\\s+don't\\b", RegexOption.IGNORE_CASE) to "she doesn't",
            Regex("\\bit\\s+don't\\b", RegexOption.IGNORE_CASE) to "it doesn't",
            Regex("\\bhe\\s+do\\b", RegexOption.IGNORE_CASE) to "he does",
            Regex("\\bshe\\s+do\\b", RegexOption.IGNORE_CASE) to "she does",
            Regex("\\bit\\s+do\\b", RegexOption.IGNORE_CASE) to "it does",
            Regex("\\bthey\\s+was\\b", RegexOption.IGNORE_CASE) to "they were",
            Regex("\\bwe\\s+was\\b", RegexOption.IGNORE_CASE) to "we were",
            Regex("\\byou\\s+was\\b", RegexOption.IGNORE_CASE) to "you were"
        )
        rules.forEach { (pattern, replacement) -> result = pattern.replace(result, replacement) }
        if (result.isNotEmpty()) {
            result = result.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
        return result
    }
}
