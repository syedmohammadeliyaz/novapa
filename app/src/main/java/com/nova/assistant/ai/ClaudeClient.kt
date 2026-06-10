package com.nova.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Anthropic Claude via the official Messages API (api.anthropic.com).
 *
 * The Messages API has no JSON response mode, so the action contract is enforced
 * by the strict system prompt and parsed by ResultParser. Grounded answers fall
 * back to model knowledge (no live web sources) — use Gemini for source-cited
 * answers.
 */
class ClaudeClient(private val apiKey: String) : LlmClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    override suspend fun complete(
        system: String,
        history: List<Pair<String, String>>,
        user: String
    ): LlmResult = withContext(Dispatchers.IO) {
        try {
            val messages = JSONArray()
            for ((role, text) in history) messages.put(msg(role, text))
            messages.put(msg("user", user))
            val text = post(system, messages)
                ?: return@withContext LlmResult.Error("Claude request failed")
            ResultParser.parse(text)
        } catch (e: Exception) {
            LlmResult.Error(e.message ?: "Claude request failed")
        }
    }

    override suspend fun groundedAnswer(query: String): GroundedResult =
        withContext(Dispatchers.IO) {
            val sys = "Answer factually and concisely for text-to-speech. If the answer " +
                "may have changed recently and you are unsure, say so."
            GroundedResult(chat(sys, query).ifBlank { "I'm not sure." }, emptyList())
        }

    override suspend fun chat(system: String, user: String): String =
        withContext(Dispatchers.IO) {
            try { post(system, JSONArray().put(msg("user", user))).orEmpty() }
            catch (e: Exception) { "" }
        }

    private fun msg(role: String, content: String): JSONObject {
        val r = if (role == "assistant") "assistant" else "user"
        return JSONObject().put("role", r).put("content", content)
    }

    private fun post(system: String, messages: JSONArray): String? {
        val body = JSONObject()
            .put("model", MODEL)
            .put("max_tokens", 1024)
            .put("system", system)
            .put("messages", messages)
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody(JSON))
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string().orEmpty()
            return runCatching {
                val parts = JSONObject(raw).optJSONArray("content") ?: return ""
                (0 until parts.length()).joinToString(" ") {
                    val b = parts.optJSONObject(it)
                    if (b?.optString("type") == "text") b.optString("text") else ""
                }.trim()
            }.getOrDefault("")
        }
    }

    companion object {
        private const val MODEL = "claude-3-5-haiku-20241022"
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
