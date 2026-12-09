package com.aikeyboard.dictionary

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale

/** Standalone trie-based offline English dictionary. Load and query off the UI thread. */
class OfflineEnglishDictionary private constructor(
    private val root: Node, val wordCount: Int, val dialect: Dialect
) {
    enum class Dialect { US, UK, BOTH }
    data class Suggestion(val word: String, val distance: Int, val frequency: Int)
    private class Node { val children = HashMap<Char, Node>(); var frequency: Int = -1 }

    fun contains(input: String): Boolean {
        val word = normalize(input)
        if (word.length < 2) return false
        var node = root
        for (character in word) node = node.children[character] ?: return false
        return node.frequency >= 0
    }

    fun suggest(input: String, maxDistance: Int = 2, limit: Int = 3): List<Suggestion> {
        val query = normalize(input)
        if (query.length < 2 || maxDistance !in 1..2 || limit <= 0) return emptyList()
        val found = ArrayList<Suggestion>()
        val initialRow = IntArray(query.length + 1) { it }
        root.children.forEach { (ch, child) ->
            search(child, ch, query, initialRow, StringBuilder().append(ch), maxDistance, found)
        }
        return found.sortedWith(compareBy<Suggestion> { it.distance }.thenByDescending { it.frequency })
            .distinctBy { it.word }.take(limit)
    }

    /** Only unique, one-edit, lowercase ASCII words of 4+ chars are eligible. */
    fun highConfidenceAutoCorrection(input: String): String? {
        if (input.length < 4 || input != input.lowercase(Locale.ROOT)) return null
        if (input.any { it !in 'a'..'z' } || contains(input)) return null
        return suggest(input, maxDistance = 1, limit = 2).singleOrNull()
            ?.takeIf { it.distance == 1 }?.word
    }

    private fun search(node: Node, character: Char, query: String, previousRow: IntArray,
        prefix: StringBuilder, maxDistance: Int, found: MutableList<Suggestion>) {
        val row = IntArray(query.length + 1)
        row[0] = previousRow[0] + 1
        var min = row[0]
        for (column in 1..query.length) {
            row[column] = minOf(row[column-1]+1, previousRow[column]+1,
                previousRow[column-1] + if (query[column-1] == character) 0 else 1)
            min = minOf(min, row[column])
        }
        if (row[query.length] <= maxDistance && node.frequency >= 0)
            found.add(Suggestion(prefix.toString(), row[query.length], node.frequency))
        if (min <= maxDistance) node.children.forEach { (next, child) ->
            prefix.append(next); search(child,next,query,row,prefix,maxDistance,found); prefix.deleteCharAt(prefix.length-1)
        }
    }

    companion object {
        const val BOTH_DIALECT_ASSET = "english_words_both.txt"
        const val WORD_LIST_SOURCE_VERSION = "ESDB/SCOWL 2026.02.25"
        private fun normalize(value: String) = value.trim().lowercase(Locale.ROOT).filter { it in 'a'..'z' }
        fun load(input: InputStream, dialect: Dialect = Dialect.BOTH): OfflineEnglishDictionary {
            val root=Node(); var count=0
            BufferedReader(InputStreamReader(input,Charsets.UTF_8)).use { reader ->
                reader.forEachLine { line ->
                    val fields=line.trim().split('\t',limit=2); val word=normalize(fields.firstOrNull().orEmpty())
                    if(word.length in 2..32) {
                        val frequency=fields.getOrNull(1)?.toIntOrNull() ?: 1
                        var node=root
                        word.forEach { ch -> node=node.children.getOrPut(ch){Node()} }
                        node.frequency=maxOf(node.frequency,frequency); count++
                    }
                }
            }
            require(count>0) { "The offline English word list is empty." }
            return OfflineEnglishDictionary(root,count,dialect)
        }
    }
}
