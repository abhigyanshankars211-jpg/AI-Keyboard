package com.aikeyboard.grammar.rules

/**
 * Conservative, deterministic rules only. Context-sensitive tense/article rewrites
 * are deliberately excluded until a parser and corpus validate them.
 */
class BasicEnglishRules {
    fun correct(sentence: String): String {
        var result = sentence
        val rules = listOf(
            Regex("\\bI\\s+has\\b", RegexOption.IGNORE_CASE) to "I have",
            Regex("\\b(he|she|it)\\s+have\\b", RegexOption.IGNORE_CASE) to "\$1 has",
            Regex("\\b(he|she|it)\\s+don't\\b", RegexOption.IGNORE_CASE) to "$1 doesn't",
            Regex("\\b(he|she|it)\\s+do\\b", RegexOption.IGNORE_CASE) to "\$1 does",
            Regex("\\b(they|we)\\s+was\\b", RegexOption.IGNORE_CASE) to "\$1 were",
            Regex("\\byou\\s+was\\b", RegexOption.IGNORE_CASE) to "you were"
        )
        rules.forEach { (pattern, replacement) -> result = pattern.replace(result, replacement) }
        if (result.isNotEmpty()) {
            result = result.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
        return result
    }
}
