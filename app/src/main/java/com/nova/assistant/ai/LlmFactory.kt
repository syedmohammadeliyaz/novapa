package com.nova.assistant.ai

import com.nova.assistant.data.Providers
import com.nova.assistant.data.Settings

object LlmFactory {

    /** The single fast model used for the main conversation loop. */
    fun buildPrimary(settings: Settings): LlmClient? {
        val first = settings.enabledWithKeys().firstOrNull() ?: return null
        return client(first, settings)
    }

    /** Every enabled-with-key provider, for multi-model "deep" answers. */
    fun buildAll(settings: Settings): List<LlmClient> =
        settings.enabledWithKeys().mapNotNull { client(it, settings) }

    private fun client(provider: String, settings: Settings): LlmClient? {
        val key = settings.keyFor(provider)
        if (key.isBlank()) return null
        return when (provider) {
            Providers.CLAUDE -> ClaudeClient(key)
            Providers.OPENAI -> OpenAiClient(key)
            Providers.GEMINI -> GeminiClient(key)
            else -> null
        }
    }
}
