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
 * OpenAI Chat Completions (gpt-4o-mini) with JSON response mode for actions.
 *
 * Note: the Chat Completions endpoint has no built-in web search tool, so
 * groundedAnswer falls back to the model's own knowledge and returns no source
 * list. For web-grounded, source-cited answers use the Gemini provider.
 */
class OpenAiClient(private val apiKey: String) : LlmClient {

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
            messages.put(msg("system", system))
            for ((role, text) in history) messages.put(msg(role, text))
            messages.put(msg("user", user))

            val body = JSONObject()
                .put("model", "gpt-4o-mini")
                .put("temperature", 0.3)
                .put("response_format", JSONObject().put("type", "json_object"))
                .put("messages", messages)

            val text = post(body) ?: return@withContext LlmResult.Error("OpenAI request failed")
            ResultParser.parse(text)
        } catch (e: Exception) {
            LlmResult.Error(e.message ?: "OpenAI request failed")
        }
    }

    override suspend fun groundedAnswer(query: String): GroundedResult =
        withContext(Dispatchers.IO) {
            val sys = "Answer the question factually and concisely for text-to-speech. " +
                "If you are not certain because the answer may have changed recently, say so."
            val text = chat(sys, query)
            GroundedResult(text.ifBlank { "I'm not sure." }, emptyList())
        }

    override suspend fun chat(system: String, user: String): String =
        withContext(Dispatchers.IO) {
            try {
                val body = JSONObject()
                    .put("model", "gpt-4o-mini")
                    .put("temperature", 0.2)
                    .put("messages", JSONArray().put(msg("system", system)).put(msg("user", user)))
                post(body).orEmpty()
            } catch (e: Exception) {
                ""
            }
        }

    private fun msg(role: String, content: String) =
        JSONObject().put("role", role).put("content", content)

    private fun post(body: JSONObject): String? {
        val req = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(body.toString().toRequestBody(JSON))
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string().orEmpty()
            return runCatching {
                JSONObject(raw).optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content").orEmpty()
            }.getOrDefault("")
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
