package com.aikeyboard.ai

/**
 * Common contract for every AI service used by AI Keyboard.
 * Providers receive only text explicitly submitted by the user.
 */
interface AIProvider {
    val id: String
    val displayName: String

    suspend fun generate(request: AIRequest): AIResult
}

data class AIRequest(
    val prompt: String,
    val instruction: String = "Answer helpfully and clearly.",
    val model: String? = null
)

sealed class AIResult {
    data class Success(
        val text: String,
        val provider: String? = null,
        val model: String? = null,
        val fallbackUsed: Boolean = false
    ) : AIResult()
    data class Failure(val message: String, val retryable: Boolean = false) : AIResult()
}
