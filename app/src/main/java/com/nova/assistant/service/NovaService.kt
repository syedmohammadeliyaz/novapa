package com.nova.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.nova.assistant.R
import com.nova.assistant.actions.ActionDispatcher
import com.nova.assistant.ai.LlmFactory
import com.nova.assistant.ai.LlmResult
import com.nova.assistant.ai.MemoryUpdater
import com.nova.assistant.ai.Prompt
import com.nova.assistant.data.ConversationBus
import com.nova.assistant.data.MemoryStore
import com.nova.assistant.data.MicState
import com.nova.assistant.data.Settings
import com.nova.assistant.data.Speaker as SpeakerRole
import com.nova.assistant.data.Turn
import com.nova.assistant.ui.MainActivity
import com.nova.assistant.voice.Ears
import com.nova.assistant.voice.Speaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Always-on brain. Listens quietly for the wake phrase, then converses
 * turn-by-turn until "bye", then returns to wake listening. Persistent
 * foreground service (survives swipe-away; restarted by the OS via START_STICKY).
 */
class NovaService : LifecycleService() {

    private lateinit var settings: Settings
    private lateinit var ears: Ears
    private lateinit var speaker: Speaker
    private lateinit var dispatcher: ActionDispatcher
    private lateinit var memory: MemoryStore

    private val history = ArrayDeque<Pair<String, String>>()
    @Volatile private var running = false

    override fun onCreate() {
        super.onCreate()
        settings = Settings.get(this)
        ears = Ears(this)
        speaker = Speaker(this)
        dispatcher = ActionDispatcher(this)
        memory = MemoryStore(this).also { it.load() }
        val wake = settings.effectiveWake().ifBlank { "your assistant" }
        startForeground(NOTIF_ID, buildNotification("Listening for \u201C$wake\u201D"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!running) {
            running = true
            settings.serviceEnabled = true
            lifecycleScope.launch { mainLoop() }
        }
        return START_STICKY
    }

    private suspend fun mainLoop() {
        if (!ears.available()) {
            speaker.speak("Speech recognition isn't available on this phone.")
            return
        }
        while (running) {
            ConversationBus.mic.value = MicState.IDLE
            if (awaitWakeWord()) runConversation()
        }
    }

    private suspend fun awaitWakeWord(): Boolean {
        ConversationBus.mic.value = MicState.LISTENING
        val phrase = settings.effectiveWake().lowercase().trim()
        if (phrase.isBlank()) return false
        val heard = listenForFinal().lowercase()
        // Match the whole phrase, or its last word as a looser trigger.
        return heard.contains(phrase) || phrase.split(" ").lastOrNull()
            ?.let { it.length >= 3 && heard.contains(it) } == true
    }

    private suspend fun runConversation() {
        ConversationBus.sessionActive.value = true
        val primary = LlmFactory.buildPrimary(settings)
        if (primary == null) {
            reply("Please add an AI key in settings so I can think.")
            ConversationBus.sessionActive.value = false
            return
        }
        dispatcher.primary = primary
        dispatcher.clients = LlmFactory.buildAll(settings)
        val systemPrompt = Prompt.system(settings.assistantName, settings.userName, memory.promptBlock())
        reply("Yes?")

        var shouldBreak = false
        while (running && !shouldBreak) {
            ConversationBus.mic.value = MicState.LISTENING
            var userText = listenForFinal()
            if (userText.isBlank()) {
                userText = listenForFinal()
                if (userText.isBlank()) {
                    reply("I'll be here. Say my name when you need me.")
                    shouldBreak = true
                    continue
                }
            }
            emit(SpeakerRole.USER, userText)
            memory.addTurn("user", userText)

            if (isGoodbye(userText)) { reply("Goodbye."); shouldBreak = true; continue }

            ConversationBus.mic.value = MicState.THINKING
            pushHistory("user", userText)
            val result = primary.complete(systemPrompt, history.toList(), userText)
            if (handleResult(result)) { shouldBreak = true }
        }
        ConversationBus.sessionActive.value = false
        ConversationBus.mic.value = MicState.IDLE

        // Auto-learn only if the user enabled it. Best-effort, in the background.
        if (settings.learningEnabled) {
            lifecycleScope.launch(Dispatchers.IO) { MemoryUpdater.update(primary, memory) }
        }
    }

    private suspend fun handleResult(result: LlmResult): Boolean = when (result) {
        is LlmResult.Speak -> {
            reply(result.text); pushHistory("assistant", result.text)
            memory.addTurn("assistant", result.text); false
        }
        is LlmResult.Action -> {
            val (spoken, close) = dispatcher.run(result.intent)
            reply(spoken); pushHistory("assistant", spoken)
            memory.addTurn("assistant", spoken); close
        }
        is LlmResult.Error -> { reply("Something went wrong: ${result.message}"); false }
    }

    private suspend fun listenForFinal(): String {
        var result = ""
        withContext(Dispatchers.Main) {
            ears.listenOnce(partialResults = true).collect { ev ->
                when (ev) {
                    is Ears.Event.Final -> result = ev.text
                    is Ears.Event.Failed -> result = ""
                    else -> {}
                }
            }
        }
        return result.trim()
    }

    private suspend fun reply(text: String) {
        emit(SpeakerRole.ASSISTANT, text)
        ConversationBus.mic.value = MicState.SPEAKING
        speaker.speak(text)
        ConversationBus.mic.value = MicState.IDLE
    }

    private suspend fun emit(speaker: SpeakerRole, text: String) =
        ConversationBus.turns.emit(Turn(speaker, text))

    private fun pushHistory(role: String, text: String) {
        history.addLast(role to text)
        while (history.size > 10) history.removeFirst()
    }

    private fun isGoodbye(text: String): Boolean {
        val t = text.lowercase().trim()
        return t == "bye" || t.startsWith("bye ") || t.endsWith(" bye") ||
            t.contains("goodbye") || t == "stop" || t == "that's all" || t == "thats all"
    }

    private fun buildNotification(content: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, "Nova Assistant", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val title = settings.assistantName.ifBlank { "Assistant" }
        return NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        running = false
        settings.serviceEnabled = false
        speaker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "nova_service"
        private const val NOTIF_ID = 1001
    }
}
