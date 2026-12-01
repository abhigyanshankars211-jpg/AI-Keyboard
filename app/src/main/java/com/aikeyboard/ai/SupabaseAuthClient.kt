package com.aikeyboard.ai

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AuthResult(
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val message: String? = null,
    val success: Boolean
)

class SupabaseAuthClient(
    private val projectUrl: String,
    private val anonKey: String
) {
    fun signIn(email: String, password: String): AuthResult =
        request("/auth/v1/token?grant_type=password", email, password)

    fun signUp(email: String, password: String): AuthResult =
        request("/auth/v1/signup", email, password)

    private fun request(path: String, email: String, password: String): AuthResult {
        if (!projectUrl.startsWith("https://") || anonKey.isBlank()) {
            return AuthResult(message = "Configure your Supabase project URL and public anon key first.", success = false)
        }
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(projectUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("apikey", anonKey)
            }
            val body = JSONObject().put("email", email).put("password", password)
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(response) }.getOrNull()
            if (status !in 200..299) {
                val message = json?.optString("msg")?.takeIf { it.isNotBlank() }
                    ?: json?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: json?.optString("error_description")?.takeIf { it.isNotBlank() }
                    ?: "Authentication failed. Check your details and try again."
                AuthResult(message = message, success = false)
            } else {
                val token = json?.optString("access_token")?.takeIf { it.isNotBlank() }
                if (token == null) {
                    AuthResult(message = "Account request received. Check your email for confirmation, then sign in.", success = true)
                } else {
                    AuthResult(
                        accessToken = token,
                        refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() },
                        success = true
                    )
                }
            }
        } catch (_: Exception) {
            AuthResult(message = "Could not reach Supabase. Check your connection and project URL.", success = false)
        } finally {
            connection?.disconnect()
        }
    }
}
