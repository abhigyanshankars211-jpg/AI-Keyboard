package com.aikeyboard.keyboard

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/**
 * Private, on-device next-word model.
 * Learns only text explicitly typed through this keyboard. No network calls.
 */
internal class PersonalizedPredictionEngine(context: Context) {
    private val prefs = context.getSharedPreferences("ai_keyboard_personal_prediction", Context.MODE_PRIVATE)
    private val countsKey = "transition_counts"
    private val maxEntries = 600

    fun learn(textBeforeCursor: String) {
        val tokens = tokenize(textBeforeCursor).takeLast(3)
        if (tokens.size < 2) return
        val updates = JSONObject()
        for (index in 1 until tokens.size) {
            val key = if (index >= 2) {
                "2|\${tokens[index - 2]}|\${tokens[index - 1]}|\${tokens[index]}"
            } else {
                "1|\${tokens[index - 1]}|\${tokens[index]}"
            }
            updates.put(key, 1)
        }
        synchronized(this) {
            val stored = try { JSONObject(prefs.getString(countsKey, "{}").orEmpty()) } catch (_: Exception) { JSONObject() }
            val keys = updates.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                stored.put(key, stored.optInt(key, 0) + 1)
            }
            if (stored.length() > maxEntries) {
                val ranked = stored.keys().asSequence()
                    .map { it to stored.optInt(it, 0) }
                    .sortedByDescending { it.second }
                    .take(maxEntries)
                    .toList()
                val compact = JSONObject()
                ranked.forEach { (key, value) -> compact.put(key, value) }
                prefs.edit().putString(countsKey, compact.toString()).apply()
            } else {
                prefs.edit().putString(countsKey, stored.toString()).apply()
            }
        }
    }

    fun predict(textBeforeCursor: String, limit: Int = 3): List<String> {
        val tokens = tokenize(textBeforeCursor).takeLast(2)
        if (tokens.isEmpty()) return emptyList()
        val stored = try { JSONObject(prefs.getString(countsKey, "{}").orEmpty()) } catch (_: Exception) { JSONObject() }
        val contextKey = if (tokens.size >= 2) "2|\${tokens[0]}|\${tokens[1]}|" else "1|\${tokens[0]}|"
        val matches = stored.keys().asSequence()
            .filter { it.startsWith(contextKey) }
            .map { it.removePrefix(contextKey) to stored.optInt(it, 0) }
            .filter { it.first.isNotBlank() }
            .sortedByDescending { it.second }
            .toList()
        if (matches.isNotEmpty()) return matches.map { it.first }.distinct().take(limit)
        if (tokens.size < 2) return emptyList()
        val fallbackKey = "1|\${tokens.last()}|"
        return stored.keys().asSequence()
            .filter { it.startsWith(fallbackKey) }
            .map { it.removePrefix(fallbackKey) to stored.optInt(it, 0) }
            .filter { it.first.isNotBlank() }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinct()
            .take(limit)
            .toList()
    }

    private fun tokenize(text: String): List<String> =
        Regex("[\\p{L}\\p{N}']+")
            .findAll(text.lowercase(Locale.ROOT))
            .map { it.value }
            .toList()
}
