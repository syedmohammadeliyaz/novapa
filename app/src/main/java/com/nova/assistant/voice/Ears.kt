package com.nova.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.nova.assistant.data.ConversationBus
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Wraps Android SpeechRecognizer. Because the platform recognizer is single-shot,
 * we expose each recognition as a one-result flow and the service re-arms it.
 *
 * Two modes:
 *   - wake listening: low-stakes, we only look for the wake phrase in partials.
 *   - command listening: full final result returned to the conversation loop.
 *
 * Note: SpeechRecognizer must be created and called on the main thread.
 */
class Ears(private val context: Context) {

    sealed class Event {
        data class Partial(val text: String) : Event()
        data class Final(val text: String) : Event()
        data class Failed(val code: Int) : Event()
        object Ready : Event()
        object EndOfSpeech : Event()
    }

    fun available(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /** Emits recognition events for a single listening pass, then completes. */
    fun listenOnce(partialResults: Boolean = true): Flow<Event> = callbackFlow {
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)

        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { trySend(Event.Ready) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { trySend(Event.EndOfSpeech) }

            override fun onError(error: Int) {
                trySend(Event.Failed(error)); close()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    ConversationBus.partial.value = text
                    trySend(Event.Partial(text))
                }
            }

            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                ConversationBus.partial.value = ""
                trySend(Event.Final(text))
                close()
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

        recognizer.setRecognitionListener(listener)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, partialResults)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault())
            // Prefer on-device recognition when offered (Android 13+).
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }

        recognizer.startListening(intent)

        awaitClose {
            try {
                recognizer.stopListening()
                recognizer.cancel()
                recognizer.destroy()
            } catch (_: Exception) {
            }
        }
    }
}
