package com.nova.assistant.ai

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Multi-model "deep thinking". When several providers are enabled and the model
 * judged a question hard enough to emit `deep_answer`, every enabled model
 * answers in parallel, and the FASTEST responder is then asked to merge all the
 * answers into one. With a single provider it just returns a grounded answer.
 */
object Ensemble {

    private const val EXPERT =
        "You are a careful expert. Answer the question accurately and concisely."

    private const val MERGE =
        "You are given several expert answers to the same question. Produce the single " +
        "best, correct, concise answer suitable for text-to-speech. Resolve any " +
        "disagreement and do not mention that multiple answers were provided."

    suspend fun deepAnswer(clients: List<LlmClient>, query: String): String {
        if (clients.isEmpty()) return ""
        if (clients.size == 1) return clients[0].groundedAnswer(query).text

        return coroutineScope {
            // Each call records its own latency so we can pick the fastest responder.
            val results = clients.map { c ->
                async {
                    val t0 = System.nanoTime()
                    val answer = c.chat(EXPERT, query)
                    Triple(c, answer, System.nanoTime() - t0)
                }
            }.awaitAll().filter { it.second.isNotBlank() }

            if (results.isEmpty()) return@coroutineScope "I couldn't get an answer."
            if (results.size == 1) return@coroutineScope results[0].second

            val merger = results.minByOrNull { it.third }!!.first
            val combined = results.joinToString("\n\n") { "Answer: ${it.second}" }
            merger.chat(MERGE, "Question: $query\n\n$combined")
                .ifBlank { results.minByOrNull { it.third }!!.second }
        }
    }
}
