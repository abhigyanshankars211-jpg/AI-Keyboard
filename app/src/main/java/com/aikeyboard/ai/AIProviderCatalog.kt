package com.aikeyboard.ai

/**
 * Provider catalog shown in the model selector.
 * OpenAI is configured through the app's secure backend; other providers
 * will be added after the first provider is working end-to-end.
 */
data class AIProviderInfo(
    val id: String,
    val name: String,
    val requiresUserApiKey: Boolean = true
)

object AIProviderCatalog {
    val providers = listOf(
        AIProviderInfo("openai", "OpenAI", requiresUserApiKey = false),
        AIProviderInfo("google", "Google Gemini"),
        AIProviderInfo("anthropic", "Anthropic Claude"),
        AIProviderInfo("deepseek", "DeepSeek"),
        AIProviderInfo("mistral", "Mistral"),
        AIProviderInfo("openai-compatible", "Other compatible APIs")
    )
}
