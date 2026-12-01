package com.aikeyboard.ai

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class AuthResult(
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val message: String? = null,
    val success: Boolean
)

/** Firebase Authentication REST client. The Web API key identifies the Firebase project. */
class FirebaseAuthClient(private val webApiKey: String) {
    fun signIn(email: String, password: String): AuthResult =
        request("accounts:signInWithPassword", email, password)

    fun signUp(email: String, password: String): AuthResult =
        request("accounts:signUp", email, password)

    private fun request(method: String, email: String, password: String): AuthResult {
        if (webApiKey.isBlank()) {
            return AuthResult(message = "Add your Firebase Web API key in connection settings first.", success = false)
        }
        var connection: HttpURLConnection? = null
        return try {
            val key = URLEncoder.encode(webApiKey, "UTF-8")
            connection = (URL("https://identitytoolkit.googleapis.com/v1/$method?key=$key").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            val body = JSONObject()
                .put("email", email)
                .put("password", password)
                .put("returnSecureToken", true)
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(response) }.getOrNull()
            if (status !in 200..299) {
                val code = json?.optJSONObject("error")?.optString("message").orEmpty()
                val message = when {
                    code.contains("EMAIL_EXISTS") -> "This email is already registered. Please sign in."
                    code.contains("INVALID_LOGIN_CREDENTIALS") || code.contains("INVALID_PASSWORD") || code.contains("EMAIL_NOT_FOUND") -> "Email or password is incorrect."
                    code.contains("WEAK_PASSWORD") -> "Choose a stronger password (at least 6 characters)."
                    code.contains("INVALID_EMAIL") -> "Enter a valid email address."
                    code.contains("OPERATION_NOT_ALLOWED") -> "Enable Email/Password sign-in in Firebase Authentication settings."
                    else -> "Firebase authentication failed. Check your project settings and try again."
                }
                AuthResult(message = message, success = false)
            } else {
                val token = json?.optString("idToken")?.takeIf { it.isNotBlank() }
                val refresh = json?.optString("refreshToken")?.takeIf { it.isNotBlank() }
                if (token == null) AuthResult(message = "Firebase did not return a sign-in token.", success = false)
                else AuthResult(accessToken = token, refreshToken = refresh, success = true)
            }
        } catch (_: Exception) {
            AuthResult(message = "Could not reach Firebase. Check your internet connection.", success = false)
        } finally {
            connection?.disconnect()
        }
    }
}
