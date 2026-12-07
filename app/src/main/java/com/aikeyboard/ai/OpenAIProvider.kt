package com.aikeyboard.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * OpenAI adapter. It talks only to our own authenticated backend, never directly
 * to api.openai.com, so an OpenAI secret is never shipped inside the APK.
 *
 * Backend contract:
 * POST {backendUrl}/api/v1/keyboard/respond
 * { "prompt": "...", "instruction": "...", "model": "..." }
 * -> { "text": "..." }
 */
class OpenAIProvider(
    private val backendUrl: String,
    private val readTimeoutMs: Int = 45_000,
    private val sessionToken: (() -> String?)? = null
) : AIProvider {
    override val id: String = "openai"
    override val displayName: String = "OpenAI"

    override suspend fun generate(request: AIRequest): AIResult = withContext(Dispatchers.IO) {
        if (backendUrl.isBlank() || !backendUrl.startsWith("https://")) {
            return@withContext AIResult.Failure(
                "OpenAI backend is not configured. Add your secure HTTPS backend URL in app configuration."
            )
        }
        if (request.prompt.isBlank()) {
            return@withContext AIResult.Failure("Please enter some text first.")
        }

        var connection: HttpURLConnection? = null
        try {
            val endpoint = backendUrl.trimEnd('/') + "/api/v1/keyboard/respond"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = readTimeoutMs.coerceIn(45_000, 58_000)
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                sessionToken?.invoke()?.takeIf { it.isNotBlank() }?.let {
                    setRequestProperty("Authorization", "Bearer $it")
                }
            }

            val payload = JSONObject()
                .put("prompt", request.prompt)
                .put("instruction", request.instruction)
                .put("model", request.model ?: JSONObject.NULL)
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
            }.orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()

            if (status !in 200..299) {
                val message = json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "OpenAI service returned HTTP $status."
                return@withContext AIResult.Failure(message, retryable = status == 429 || status >= 500)
            }

            val text = json?.optString("text")?.trim().orEmpty()
            if (text.isBlank()) AIResult.Failure("The AI service returned an empty response.", true)
            else AIResult.Success(
                text = text,
                provider = json?.optString("provider")?.takeIf { it.isNotBlank() && it != "null" },
                model = json?.optString("model")?.takeIf { it.isNotBlank() && it != "null" },
                fallbackUsed = json?.optBoolean("fallbackUsed", false) ?: false
            )
        } catch (_: java.net.SocketTimeoutException) {
            AIResult.Failure("The request timed out. Please try again.", true)
        } catch (_: Exception) {
            AIResult.Failure("Could not connect to the AI service. Check your connection and try again.", true)
        } finally {
            connection?.disconnect()
        }
    }
}
