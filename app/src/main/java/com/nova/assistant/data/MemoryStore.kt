package com.nova.assistant.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Long-term memory, persisted as an app-private JSON file (survives reboots).
 * Holds durable facts, a rolling summary, and recent raw turns.
 *
 * Honesty: this is *retrieval* memory, not model training — the model's weights
 * never change. Stored items are sent to the chosen AI provider as prompt
 * context when used, so they leave the device on normal API calls.
 */
class MemoryStore(context: Context) {

    private val file = File(context.filesDir, "nova_memory.json")
    private val lock = Any()

    private val factList = mutableListOf<String>()
    private var summary: String = ""
    private val turns = ArrayDeque<JSONObject>()

    fun load() = synchronized(lock) {
        if (!file.exists()) return@synchronized
        runCatching {
            val obj = JSONObject(file.readText())
            factList.clear()
            obj.optJSONArray("facts")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }
                    ?.let { factList.add(it) }
            }
            summary = obj.optString("summary", "")
            turns.clear()
            obj.optJSONArray("turns")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { turns.addLast(it) }
            }
        }
    }

    fun addTurn(role: String, text: String) = synchronized(lock) {
        if (text.isBlank()) return@synchronized
        turns.addLast(JSONObject().put("role", role).put("text", text).put("ts", System.currentTimeMillis()))
        while (turns.size > MAX_TURNS) turns.removeFirst()
        persist()
    }

    fun mergeFacts(newFacts: List<String>) = synchronized(lock) {
        for (raw in newFacts) {
            val f = raw.trim()
            if (f.isBlank() || factList.any { it.equals(f, ignoreCase = true) }) continue
            factList.add(f)
        }
        while (factList.size > MAX_FACTS) factList.removeAt(0)
        persist()
    }

    fun setSummary(text: String) = synchronized(lock) {
        if (text.isNotBlank()) { summary = text.trim(); persist() }
    }

    /** Injected into the system prompt so the assistant "remembers". */
    fun promptBlock(): String = synchronized(lock) {
        if (factList.isEmpty() && summary.isBlank()) return ""
        val sb = StringBuilder()
        if (factList.isNotEmpty()) {
            sb.append("Known facts:\n")
            factList.takeLast(40).forEach { sb.append("- ").append(it).append('\n') }
        }
        if (summary.isNotBlank()) sb.append("Recent summary: ").append(summary)
        sb.toString().trim()
    }

    fun recentTurnsText(limit: Int = MAX_TURNS): String = synchronized(lock) {
        turns.toList().takeLast(limit).joinToString("\n") {
            "${it.optString("role")}: ${it.optString("text")}"
        }
    }

    /** A copy of the current facts, for the review screen. */
    fun facts(): List<String> = synchronized(lock) { factList.toList() }

    fun removeFact(text: String) = synchronized(lock) {
        factList.removeAll { it == text }
        persist()
    }

    fun factCount(): Int = synchronized(lock) { factList.size }

    fun clear() = synchronized(lock) {
        factList.clear(); summary = ""; turns.clear()
        runCatching { if (file.exists()) file.delete() }
    }

    private fun persist() {
        runCatching {
            val obj = JSONObject()
                .put("facts", JSONArray(factList))
                .put("summary", summary)
                .put("turns", JSONArray(turns.toList()))
            file.writeText(obj.toString())
        }
    }

    companion object {
        private const val MAX_FACTS = 200
        private const val MAX_TURNS = 40
    }
}
