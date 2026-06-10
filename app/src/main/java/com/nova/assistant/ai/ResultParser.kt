package com.nova.assistant.ai

import org.json.JSONObject

/** Converts the model's raw text into a typed result, defensively. */
object ResultParser {

    fun parse(raw: String): LlmResult {
        val cleaned = extractJson(raw) ?: return LlmResult.Speak(raw.trim())
        return try {
            val obj = JSONObject(cleaned)
            val intent = AssistantIntent.fromJson(obj)
            if (intent.action == ActionCatalogue.ANSWER) {
                LlmResult.Speak(intent.arg("text").ifBlank { "Okay." })
            } else {
                LlmResult.Action(intent)
            }
        } catch (e: Exception) {
            // If the model ignored the contract, just speak what it said.
            LlmResult.Speak(raw.trim())
        }
    }

    /** Pull the first {...} block out, stripping ```json fences if present. */
    private fun extractJson(text: String): String? {
        var t = text.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        val start = t.indexOf('{')
        val end = t.lastIndexOf('}')
        if (start == -1 || end == -1 || end < start) return null
        return t.substring(start, end + 1)
    }
}
