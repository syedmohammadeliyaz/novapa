package com.nova.assistant.ai

import com.nova.assistant.data.MemoryStore
import org.json.JSONObject

/**
 * After a conversation ends, ask the model to distil the session into durable
 * facts + a short rolling summary, and merge them into [MemoryStore]. This is
 * what lets the assistant "automatically learn and remember" across sessions.
 *
 * Runs best-effort: any failure is swallowed so it can never break the assistant.
 */
object MemoryUpdater {

    private const val SYSTEM = """
You maintain long-term memory for a personal voice assistant.
From the conversation transcript, extract:
  1. Durable facts worth remembering about the user (name, role, preferences,
     relationships, recurring tasks, goals). Skip trivia and one-off details.
     Never store passwords, OTPs, card/account numbers, or other financial or
     sensitive data, even if mentioned.
  2. A 2-3 sentence rolling summary of what the user has been doing / asking.
Return JSON only, no markdown:
{"summary":"...","facts":["...","..."]}
If nothing is worth storing, return {"summary":"","facts":[]}.
"""

    suspend fun update(client: LlmClient, store: MemoryStore) {
        val transcript = store.recentTurnsText()
        if (transcript.isBlank()) return
        runCatching {
            val raw = client.chat(SYSTEM.trim(), transcript)
            val json = extractJson(raw) ?: return
            val obj = JSONObject(json)
            obj.optString("summary").takeIf { it.isNotBlank() }?.let { store.setSummary(it) }
            obj.optJSONArray("facts")?.let { arr ->
                val list = ArrayList<String>(arr.length())
                for (i in 0 until arr.length()) arr.optString(i).let { if (it.isNotBlank()) list.add(it) }
                if (list.isNotEmpty()) store.mergeFacts(list)
            }
        }
    }

    private fun extractJson(text: String): String? {
        val t = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = t.indexOf('{'); val end = t.lastIndexOf('}')
        return if (start == -1 || end < start) null else t.substring(start, end + 1)
    }
}
