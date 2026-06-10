package com.nova.assistant.ai

/**
 * The model can either answer the user directly (SME mode) or emit a structured
 * action for the device to execute (open app, read gmail, play media, …).
 */
sealed class LlmResult {
    data class Speak(val text: String) : LlmResult()
    data class Action(val intent: AssistantIntent) : LlmResult()
    data class Error(val message: String) : LlmResult()
}

/** Result of a web-grounded answer, with the real source domains it relied on. */
data class GroundedResult(val text: String, val sources: List<String>)

interface LlmClient {
    /**
     * @param system  full system prompt (persona + tool catalogue + memory)
     * @param history prior turns as alternating user/assistant strings
     * @param user    the new user utterance
     */
    suspend fun complete(
        system: String,
        history: List<Pair<String, String>>,
        user: String
    ): LlmResult

    /**
     * Answer a factual / current-events question grounded in live web sources.
     * Gemini uses Google Search grounding (returns the real source domains it
     * used); other providers fall back to model knowledge with no sources.
     */
    suspend fun groundedAnswer(query: String): GroundedResult

    /** One-shot raw text completion, used for memory summarisation/extraction. */
    suspend fun chat(system: String, user: String): String
}
