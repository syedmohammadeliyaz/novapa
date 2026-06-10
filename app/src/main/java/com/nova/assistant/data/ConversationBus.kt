package com.nova.assistant.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** One spoken or heard line in the running conversation. */
data class Turn(
    val speaker: Speaker,
    val text: String,
    val ts: Long = System.currentTimeMillis()
)

enum class Speaker { USER, ASSISTANT }

enum class MicState { IDLE, LISTENING, THINKING, SPEAKING }

/**
 * Process-wide bus. The service writes; the activity observes. Kept tiny on
 * purpose – we only need a live transcript and a mic indicator for the orb UI.
 */
object ConversationBus {
    val turns = MutableSharedFlow<Turn>(replay = 50, extraBufferCapacity = 16)
    val partial = MutableStateFlow("")          // live (in-progress) recognition text
    val mic = MutableStateFlow(MicState.IDLE)
    val sessionActive = MutableStateFlow(false)  // true between wake word and "bye"
}
