package com.aikeyboard.dictionary

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale

/**
 * Isolated, on-device English spelling dictionary.
 *
 * This class is intentionally not wired into AIKeyboardService yet. Load/build it off
 * the main thread and only connect it to AutoCorrect after device benchmarks and tests.
 *
 * Input format: UTF-8, one lowercase word per line. Optional tab-separated frequency:
 *   keyboard\t950
 */
class OfflineEnglishDictionary private constructor(
    private val root: Node,
    val wordCount: Int
) {
    private class Node {
        val children = HashMap<Char, Node>()
        var frequency: Int = -1
    }

    data class Suggestion(
        val word: String,
        val distance: Int,
        val frequency: Int
    )

    /**
     * Returns spelling candidates ordered by edit distance, then corpus frequency.
     * Call from a worker thread; this method traverses the trie.
     */
    fun suggest(input: String, maxDistance: Int = 2, limit: Int = 3): List<Suggestion> {
        val query = normalize(input)
        if (query.length < 2 || maxDistance !in 1..2 || limit <= 0) return emptyList()

        val initialRow = IntArray(query.length + 1) { it }
        val found = ArrayList<Suggestion>()
        root.children.forEach { (character, child) ->
            search(
                node = child,
                character = character,
                query = query,
                previousRow = initialRow,
                prefix = StringBuilder().append(character),
                maxDistance = maxDistance,
                found = found
            )
        }
        return found
            .sortedWith(compareBy<Suggestion> { it.distance }.thenByDescending { it.frequency })
            .distinctBy { it.word }
            .take(limit)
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
            val replaceCost = previousRow[column - 1] +
                if (query[column - 1] == character) 0 else 1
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
        private fun normalize(value: String): String =
            value.trim().lowercase(Locale.ROOT).filter { it in 'a'..'z' }

        /**
         * Build from an app-bundled, properly licensed word list.
         * Invoke on Dispatchers.IO / another worker thread, never on the UI thread.
         */
        fun load(input: InputStream): OfflineEnglishDictionary {
            val root = Node()
            var count = 0
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                reader.forEachLine { line ->
                    val fields = line.trim().split('\t', limit = 2)
                    val word = normalize(fields.firstOrNull().orEmpty())
                    if (word.length in 2..32) {
                        val frequency = fields.getOrNull(1)?.toIntOrNull() ?: 1
                        var node = root
                        word.forEach { character ->
                            node = node.children.getOrPut(character) { Node() }
                        }
                        node.frequency = maxOf(node.frequency, frequency)
                        count++
                    }
                }
            }
            require(count > 0) { "The offline English word list is empty." }
            return OfflineEnglishDictionary(root, count)
        }
    }
}
