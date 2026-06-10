package com.nova.assistant.data

/** The three supported AI back-ends. Stored as these string ids. */
object Providers {
    const val CLAUDE = "claude"
    const val OPENAI = "openai"
    const val GEMINI = "gemini"

    /** Canonical priority order (used to pick the primary model). */
    val ORDER = listOf(GEMINI, CLAUDE, OPENAI)

    fun label(id: String): String = when (id) {
        CLAUDE -> "Claude"
        OPENAI -> "OpenAI"
        GEMINI -> "Gemini"
        else -> id
    }
}
