package com.aikeyboard.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class GeneratedImage(val url: String?, val base64: String?, val model: String?)

class ImageGenerationProvider(
    private val backendUrl: String,
    private val sessionToken: () -> String?
) {
    suspend fun generate(prompt: String): Result<GeneratedImage> = withContext(Dispatchers.IO) {
        if (backendUrl.isBlank() || !backendUrl.startsWith("https://")) {
            return@withContext Result.failure(IllegalStateException("Secure backend is not configured."))
        }
        if (prompt.isBlank()) return@withContext Result.failure(IllegalArgumentException("Describe the image first."))
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(backendUrl.trimEnd('/') + "/api/v1/keyboard/image").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 100000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                sessionToken()?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer " + it) }
            }
            val payload = JSONObject().put("prompt", prompt.trim())
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (status !in 200..299) {
                return@withContext Result.failure(IllegalStateException(json?.optString("error")?.takeIf { it.isNotBlank() } ?: "Image service returned HTTP $status."))
            }
            val url = json?.optString("imageUrl")?.takeIf { it.startsWith("https://") }
            val base64 = json?.optString("imageBase64")?.takeIf { it.isNotBlank() }
            if (url == null && base64 == null) Result.failure(IllegalStateException("No image was returned."))
            else Result.success(GeneratedImage(url, base64, json?.optString("model")))
        } catch (_: java.net.SocketTimeoutException) {
            Result.failure(IllegalStateException("Image generation timed out. Please try again."))
        } catch (_: Exception) {
            Result.failure(IllegalStateException("Could not connect to image generation. Check your connection."))
        } finally {
            connection?.disconnect()
        }
    }
}
