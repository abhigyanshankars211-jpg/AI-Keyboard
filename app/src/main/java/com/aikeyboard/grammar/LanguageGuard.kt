package com.aikeyboard.grammar

/**
 * Conservative language gate. False negatives are preferred to rewriting Hindi/Hinglish.
 * Extend the Roman-Hindi lexicon only with reviewed entries and regression tests.
 */
class LanguageGuard {
    private val romanHindi = setOf(
        "hai", "hain", "ho", "hua", "hui", "tha", "thi", "the", "hoga", "hogi",
        "kya", "kyu", "kyun", "kaise", "kaisa", "kaisi", "mujhe", "muje", "mujh",
        "tum", "tumhe", "aap", "ap", "mai", "main", "mera", "meri", "mere",
        "tera", "teri", "tere", "nahi", "nahin", "nhi", "ni", "raha", "rahi",
        "rahe", "rha", "rhi", "rhe", "kar", "karo", "kr", "karna", "krna",
        "gaya", "gayi", "gaye", "gya", "gyi", "chahiye", "acha", "accha",
        "aur", "lekin", "par", "se", "ko", "ka", "ki", "ke", "bhi", "ab",
        "bas", "batao", "btao", "bolo", "kyunki", "iska", "iski", "iske",
        "vo", "ye", "yaha", "waha", "ghar", "jana", "jao", "aaunga", "aana",
        "kaha", "kab", "kitna", "kitni", "kitne", "wala", "wali", "wale"
    )

    fun detect(text: String): TextLanguage {
        if (text.isBlank()) return TextLanguage.UNKNOWN
        if (text.any { it.code in 0x0900..0x097F }) return TextLanguage.HINDI
        val words = Regex("[\\p{L}]+").findAll(text)
            .map { it.value.lowercase() }.toList()
        if (words.isEmpty()) return TextLanguage.UNKNOWN
        val hindiCount = words.count { it in romanHindi }
        val latinCount = words.count { it.all { ch -> ch.code < 128 && ch.isLetter() } }
        if (hindiCount > 0 && latinCount > 0) return TextLanguage.HINGLISH
        if (hindiCount > 0) return TextLanguage.HINGLISH
        if (latinCount == words.size && words.size >= 2) return TextLanguage.ENGLISH
        return TextLanguage.MIXED
    }
}
