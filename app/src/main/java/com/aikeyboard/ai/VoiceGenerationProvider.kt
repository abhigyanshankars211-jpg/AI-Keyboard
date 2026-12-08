package com.aikeyboard.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class GeneratedVoice(
    val audioBytes: ByteArray,
    val language: String,
    val model: String?
)

class VoiceGenerationProvider(
    private val backendUrl: String,
    private val sessionToken: () -> String?
) {
    suspend fun generate(text: String, language: String): Result<GeneratedVoice> = withContext(Dispatchers.IO) {
        if (backendUrl.isBlank() || !backendUrl.startsWith("https://")) {
            return@withContext Result.failure(IllegalStateException("Secure backend is not configured."))
        }
        if (text.isBlank()) return@withContext Result.failure(IllegalArgumentException("Enter text first."))
        if (text.length > 2000) return@withContext Result.failure(IllegalArgumentException("Voice text is limited to 2,000 characters."))
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(backendUrl.trimEnd('/') + "/api/v1/keyboard/voice").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 100000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                sessionToken().takeIf { !it.isNullOrBlank() }?.let { setRequestProperty("Authorization", "Bearer " + it) }
            }
            val payload = JSONObject().put("text", text.trim()).put("language", language)
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (status !in 200..299) {
                return@withContext Result.failure(IllegalStateException(
                    json?.optString("error")?.takeIf { it.isNotBlank() } ?: "Voice service returned HTTP $status."
                ))
            }
            val encoded = json?.optString("audioBase64").orEmpty()
            if (encoded.isBlank()) return@withContext Result.failure(IllegalStateException("No audio was returned."))
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            if (bytes.size < 44) return@withContext Result.failure(IllegalStateException("The generated audio file is invalid."))
            Result.success(GeneratedVoice(bytes, json?.optString("language", language) ?: language, json?.optString("model")?.takeIf { it.isNotBlank() }))
        } catch (_: java.net.SocketTimeoutException) {
            Result.failure(IllegalStateException("Voice generation timed out. Please try again."))
        } catch (_: Exception) {
            Result.failure(IllegalStateException("Could not connect to voice generation. Check your connection."))
        } finally {
            connection?.disconnect()
        }
    }
}
