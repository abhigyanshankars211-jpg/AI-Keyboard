package com.aikeyboard.grammar.spelling

/**
 * Compact SymSpell-style delete index. Dictionary words and frequencies are supplied
 * by the separately licensed, versioned asset pack; no vocabulary is bundled here.
 */
class SymSpellIndex(
    private val maxEditDistance: Int = 2
) {
    private val frequencies = HashMap<String, Long>()
    private val deletes = HashMap<String, MutableSet<String>>()

    fun addWord(word: String, frequency: Long = 1L) {
        val normalized = word.lowercase()
        if (normalized.isBlank()) return
        frequencies[normalized] = maxOf(frequencies[normalized] ?: 0L, frequency)
        deletesFor(normalized).forEach { key ->
            deletes.getOrPut(key) { linkedSetOf() }.add(normalized)
        }
    }

    fun contains(word: String): Boolean = frequencies.containsKey(word.lowercase())

    fun suggest(word: String, limit: Int = 5): List<String> {
        val input = word.lowercase()
        if (input.isBlank() || contains(input)) return emptyList()
        return rankedCandidates(input)
            .take(limit.coerceAtLeast(1))
            .map { it.first }
    }

    /**
     * Auto-correct only when there is exactly one closest candidate at edit distance 1.
     * Ambiguous words and distance-2 guesses are suggestions only, never auto-applied.
     */
    fun correctionCandidate(word: String): String? {
        val input = word.lowercase()
        if (input.isBlank() || contains(input)) return null
        val ranked = rankedCandidates(input)
        val best = ranked.firstOrNull() ?: return null
        if (best.second != 1) return null
        if (ranked.count { it.second == best.second } != 1) return null
        return best.first
    }

    private fun rankedCandidates(input: String): List<Pair<String, Int>> {
        val candidates = linkedSetOf<String>()
        deletesFor(input).forEach { key -> deletes[key]?.let(candidates::addAll) }
        return candidates.asSequence()
            .map { candidate -> candidate to editDistance(input, candidate) }
            .filter { (_, distance) -> distance <= maxEditDistance }
            .sortedWith(compareBy<Pair<String, Int>> { it.second }
                .thenByDescending { frequencies[it.first] ?: 0L }
                .thenBy { it.first })
            .toList()
    }

    private fun deletesFor(word: String): Set<String> {
        val seen = linkedSetOf(word)
        var frontier = setOf(word)
        repeat(maxEditDistance) {
            val next = linkedSetOf<String>()
            frontier.forEach { item ->
                for (i in item.indices) {
                    val reduced = item.removeRange(i, i + 1)
                    if (seen.add(reduced)) next.add(reduced)
                }
            }
            frontier = next
        }
        return seen
    }

    private fun editDistance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > maxEditDistance) return maxEditDistance + 1
        var previous = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val current = IntArray(b.length + 1)
            current[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + cost
                )
            }
            previous = current
        }
        return previous[b.length]
    }
}
