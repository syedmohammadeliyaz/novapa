package com.nova.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Google Gemini via the official public generateContent REST endpoint
 * (generativelanguage.googleapis.com). Uses the free-tier friendly
 * gemini-1.5-flash model. Grounded answers use Google Search grounding so
 * current-events facts come from real, citable web pages rather than only the
 * model's training data.
 */
class GeminiClient(private val apiKey: String) : LlmClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private fun endpoint() =
        "https://generativelanguage.googleapis.com/v1beta/" +
            "models/gemini-1.5-flash:generateContent?key=$apiKey"

    override suspend fun complete(
        system: String,
        history: List<Pair<String, String>>,
        user: String
    ): LlmResult = withContext(Dispatchers.IO) {
        try {
            val contents = JSONArray()
            for ((role, text) in history) {
                contents.put(turn(if (role == "assistant") "model" else "user", text))
            }
            contents.put(turn("user", user))

            val body = JSONObject()
                .put("systemInstruction", JSONObject()
                    .put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .put("generationConfig", JSONObject()
                    .put("temperature", 0.3)
                    .put("responseMimeType", "application/json"))

            val raw = post(body) ?: return@withContext LlmResult.Error("Gemini request failed")
            val text = firstText(raw)
            ResultParser.parse(text)
        } catch (e: Exception) {
            LlmResult.Error(e.message ?: "Gemini request failed")
        }
    }

    override suspend fun groundedAnswer(query: String): GroundedResult =
        withContext(Dispatchers.IO) {
            try {
                val body = JSONObject()
                    .put("contents", JSONArray().put(turn("user", query)))
                    .put("tools", JSONArray().put(
                        JSONObject().put("google_search_retrieval",
                            JSONObject().put("dynamic_retrieval_config",
                                JSONObject()
                                    .put("mode", "MODE_DYNAMIC")
                                    .put("dynamic_threshold", 0.3)))))
                    .put("generationConfig", JSONObject().put("temperature", 0.2))

                val rawObj = postJson(body)
                    ?: return@withContext GroundedResult(
                        "I couldn't reach the web to verify that right now.", emptyList())

                val cand = rawObj.optJSONArray("candidates")?.optJSONObject(0)
                val text = cand?.optJSONObject("content")
                    ?.optJSONArray("parts")?.let { parts ->
                        (0 until parts.length()).joinToString(" ") {
                            parts.optJSONObject(it)?.optString("text").orEmpty()
                        }
                    }?.trim().orEmpty()

                GroundedResult(text.ifBlank { "I didn't find a clear answer." }, sources(cand))
            } catch (e: Exception) {
                GroundedResult("I hit an error checking the web: ${e.message}", emptyList())
            }
        }

    override suspend fun chat(system: String, user: String): String =
        withContext(Dispatchers.IO) {
            try {
                val body = JSONObject()
                    .put("systemInstruction", JSONObject()
                        .put("parts", JSONArray().put(JSONObject().put("text", system))))
                    .put("contents", JSONArray().put(turn("user", user)))
                    .put("generationConfig", JSONObject().put("temperature", 0.2))
                firstText(post(body).orEmpty())
            } catch (e: Exception) {
                ""
            }
        }

    // ---- helpers ----

    private fun turn(role: String, text: String) = JSONObject()
        .put("role", role)
        .put("parts", JSONArray().put(JSONObject().put("text", text)))

    private fun post(body: JSONObject): String? {
        val req = Request.Builder().url(endpoint())
            .post(body.toString().toRequestBody(JSON)).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            return resp.body?.string()
        }
    }

    private fun postJson(body: JSONObject): JSONObject? =
        post(body)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun firstText(raw: String): String =
        runCatching {
            JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
                ?.optString("text").orEmpty()
        }.getOrDefault("")

    /** Pull the distinct source domains out of groundingMetadata. */
    private fun sources(cand: JSONObject?): List<String> {
        val meta = cand?.optJSONObject("groundingMetadata") ?: return emptyList()
        val chunks = meta.optJSONArray("groundingChunks") ?: return emptyList()
        val out = LinkedHashSet<String>()
        for (i in 0 until chunks.length()) {
            val uri = chunks.optJSONObject(i)?.optJSONObject("web")?.optString("uri").orEmpty()
            if (uri.isNotBlank()) {
                val host = runCatching { URI(uri).host }.getOrNull()
                    ?.removePrefix("www.")
                if (!host.isNullOrBlank()) out.add(host)
            }
        }
        return out.toList()
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
