package com.aikeyboard.ai

/**
 * Provider catalog shown in the model selector.
 * Actual network adapters will be added in the AI integration phase.
 */
data class AIProviderInfo(
    val id: String,
    val name: String,
    val requiresUserApiKey: Boolean = true
)

object AIProviderCatalog {
    val providers = listOf(
        AIProviderInfo("openai", "OpenAI"),
        AIProviderInfo("google", "Google Gemini"),
        AIProviderInfo("anthropic", "Anthropic Claude"),
        AIProviderInfo("deepseek", "DeepSeek"),
        AIProviderInfo("mistral", "Mistral"),
        AIProviderInfo("openai-compatible", "Other compatible APIs")
    )
}
