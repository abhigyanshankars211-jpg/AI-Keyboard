package com.aikeyboard.dictionary

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale

/**
 * Isolated on-device English spelling dictionary.
 * In BOTH mode, load the union of the approved en_US and en_GB lists. Both variants
 * remain valid (e.g. color and colour); neither is silently rewritten into the other.
 * UTF-8 input: one lowercase word per line; optional tab-separated frequency.
 * Load and query from a worker thread. Not yet wired into AIKeyboardService.
 */
class OfflineEnglishDictionary private constructor(
    private val root: Node,
    val wordCount: Int,
    val dialect: Dialect
) {
    enum class Dialect { US, UK, BOTH }
    data class Suggestion(val word: String, val distance: Int, val frequency: Int)

    private class Node {
        val children = HashMap<Char, Node>()
        var frequency: Int = -1
    }

    /** Exact membership check. BOTH mode uses the combined US+UK asset. */
    fun contains(input: String): Boolean {
        val word = normalize(input)
        if (word.length < 2) return false
        var node = root
        for (character in word) node = node.children[character] ?: return false
        return node.frequency >= 0
    }

    /** Trie-pruned Levenshtein suggestions; invoke off the UI thread. */
    fun suggest(input: String, maxDistance: Int = 2, limit: Int = 3): List<Suggestion> {
        val query = normalize(input)
        if (query.length < 2 || maxDistance !in 1..2 || limit <= 0) return emptyList()
        val found = ArrayList<Suggestion>()
        val initialRow = IntArray(query.length + 1) { it }
        root.children.forEach { (character, child) ->
            search(child, character, query, initialRow, StringBuilder().append(character), maxDistance, found)
        }
        return found.sortedWith(compareBy<Suggestion> { it.distance }.thenByDescending { it.frequency })
            .distinctBy { it.word }.take(limit)
    }

    /**
     * Conservative auto mode: lowercase ASCII words >=4 chars only; exact words,
     * mixed-case tokens and ambiguous candidates are never replaced. Only one unique
     * candidate at edit distance 1 qualifies. This is a baseline pending real-device
     * tests and user dictionary support.
     */
    fun highConfidenceAutoCorrection(input: String): String? {
        if (input.length < 4 || input != input.lowercase(Locale.ROOT)) return null
        if (input.any { it !in 'a'..'z' } || contains(input)) return null
        val candidates = suggest(input, maxDistance = 1, limit = 2)
        return candidates.singleOrNull()?.takeIf { it.distance == 1 }?.word
    }

    private fun search(
        node: Node,
        character: Char,
        query: String,
        previousRow: IntArray,
        prefix: StringBuilder,
        maxDistance: Int,
        found: MutableList<Suggestion>
    ) {
        val currentRow = IntArray(query.length + 1)
        currentRow[0] = previousRow[0] + 1
        var rowMinimum = currentRow[0]
        for (column in 1..query.length) {
            val insertCost = currentRow[column - 1] + 1
            val deleteCost = previousRow[column] + 1
            val replaceCost = previousRow[column - 1] + if (query[column - 1] == character) 0 else 1
            currentRow[column] = minOf(insertCost, deleteCost, replaceCost)
            rowMinimum = minOf(rowMinimum, currentRow[column])
        }
        if (currentRow[query.length] <= maxDistance && node.frequency >= 0) {
            found.add(Suggestion(prefix.toString(), currentRow[query.length], node.frequency))
        }
        if (rowMinimum <= maxDistance) {
            node.children.forEach { (nextCharacter, child) ->
                prefix.append(nextCharacter)
                search(child, nextCharacter, query, currentRow, prefix, maxDistance, found)
                prefix.deleteCharAt(prefix.length - 1)
            }
        }
    }

    companion object {
        const val BOTH_DIALECT_ASSET = "english_words_both.txt"
        const val WORD_LIST_SOURCE_VERSION = "ESDB/SCOWL 2026.02.25"

        private fun normalize(value: String): String =
            value.trim().lowercase(Locale.ROOT).filter { it in 'a'..'z' }

        /** Build from approved bundled US+UK union asset on Dispatchers.IO. */
        fun load(input: InputStream, dialect: Dialect = Dialect.BOTH): OfflineEnglishDictionary {
            val root = Node()
            var count = 0
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                reader.forEachLine { line ->
                    val fields = line.trim().split('\t', limit = 2)
                    val word = normalize(fields.firstOrNull().orEmpty())
                    if (word.length in 2..32) {
                        val frequency = fields.getOrNull(1)?.toIntOrNull() ?: 1
                        var node = root
                        word.forEach { character -> node = node.children.getOrPut(character) { Node() } }
                        node.frequency = maxOf(node.frequency, frequency)
                        count++
                    }
                }
            }
            require(count > 0) { "The offline English word list is empty." }
            return OfflineEnglishDictionary(root, count, dialect)
        }
    }
}
