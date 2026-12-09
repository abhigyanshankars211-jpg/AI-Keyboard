package com.aikeyboard.keyboard

import android.content.Context
import java.util.Locale

/**
 * Offline English word list for the suggestion strip only.
 * Loaded off the key-press path. Never commits or replaces text by itself.
 */
internal object EnglishDictionary {
    private const val SUGGEST_RANK = 10_000

    @Volatile
    private var ranks: HashMap<String, Int>? = null

    @Volatile
    private var started = false

    fun preload(context: Context) {
        if (started || ranks != null) return
        started = true
        val app = context.applicationContext
        Thread {
            try {
                val loaded = HashMap<String, Int>(32_000)
                app.assets.open("english_words.txt").bufferedReader().useLines { lines ->
                    var rank = 0
                    for (line in lines) {
                        val word = line.trim().lowercase(Locale.US)
                        if (word.length !in 2..20 || word.any { it !in 'a'..'z' }) continue
                        if (loaded.putIfAbsent(word, rank) == null) rank++
                    }
                }
                ranks = loaded
            } catch (_: Exception) {
                // A missing word list must not affect typing.
            }
        }.apply {
            name = "english-dictionary"
            isDaemon = true
            start()
        }
    }

    fun ready(): Boolean = ranks != null

    fun contains(word: String): Boolean {
        val key = normalize(word) ?: return false
        return ranks?.containsKey(key) == true
    }

    /** Closest common English words at one edit. Empty when the word is already valid. */
    fun corrections(typed: String, limit: Int): List<String> {
        val table = ranks ?: return emptyList()
        val raw = typed.trim()
        val lower = normalize(raw) ?: return emptyList()
        if (table.containsKey(lower) || limit <= 0) return emptyList()
        val hits = ArrayList<Triple<Int, Int, String>>(8)
        fun consider(candidate: String) {
            val rank = table[candidate] ?: return
            if (rank >= SUGGEST_RANK || candidate == lower) return
            val sameFirst = if (candidate[0] == lower[0]) 0 else 1
            hits.add(Triple(sameFirst, rank, candidate))
        }
        val letters = 'a'..'z'
        val splits = Array(lower.length + 1) { lower.substring(0, it) to lower.substring(it) }
        for ((left, right) in splits) {
            if (right.isNotEmpty()) consider(left + right.substring(1))
            if (right.length > 1) {
                consider(left + right[1] + right[0] + right.substring(2))
            }
            if (right.isNotEmpty()) {
                for (letter in letters) consider(left + letter + right.substring(1))
            }
            for (letter in letters) consider(left + letter + right)
        }
        if (hits.isEmpty()) return emptyList()
        hits.sortWith(compareBy({ it.first }, { it.second }))
        val out = ArrayList<String>(limit)
        val seen = HashSet<String>()
        for ((_, _, candidate) in hits) {
            if (!seen.add(candidate)) continue
            out.add(matchCase(raw, candidate))
            if (out.size == limit) break
        }
        return out
    }

    private fun normalize(word: String): String? {
        val lower = word.lowercase(Locale.US)
        if (lower.length !in 2..20 || lower.any { it !in 'a'..'z' }) return null
        return lower
    }

    private fun matchCase(source: String, suggestion: String): String {
        return when {
            source.all { it.isUpperCase() } -> suggestion.uppercase(Locale.US)
            source[0].isUpperCase() -> suggestion.replaceFirstChar { it.titlecase(Locale.US) }
            else -> suggestion
        }
    }
}
