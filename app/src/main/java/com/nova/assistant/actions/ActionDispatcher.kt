package com.nova.assistant.actions

import android.content.Context
import com.nova.assistant.ai.ActionCatalogue
import com.nova.assistant.ai.AssistantIntent
import com.nova.assistant.ai.Ensemble
import com.nova.assistant.ai.LlmClient
import com.nova.assistant.service.NovaAccessibilityService
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Executes one [AssistantIntent], returns Pair(spokenReply, shouldCloseSession). */
class ActionDispatcher(private val context: Context) {

    private val launcher = AppLauncher(context)
    private val gmail = GmailRepo(context)

    /** Set by the service each session. */
    var primary: LlmClient? = null
    var clients: List<LlmClient> = emptyList()

    private var lastMails: List<GmailRepo.Mail> = emptyList()

    suspend fun run(intent: AssistantIntent): Pair<String, Boolean> {
        return when (intent.action) {
            ActionCatalogue.CLOSE_SESSION -> "Goodbye." to true

            ActionCatalogue.GET_TIME ->
                ("It's " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())) to false
            ActionCatalogue.GET_DATE ->
                ("Today is " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date())) to false

            ActionCatalogue.OPEN_APP -> launcher.open(intent.arg("app")) to false

            ActionCatalogue.WEB_ANSWER -> webAnswer(intent.arg("query")) to false
            ActionCatalogue.DEEP_ANSWER -> deepAnswer(intent.arg("query")) to false

            ActionCatalogue.GMAIL_OVERVIEW -> gmailOverview() to false
            ActionCatalogue.GMAIL_OPEN -> gmailOpen(intent) to false
            ActionCatalogue.GMAIL_SEND -> gmailSend(intent) to false
            ActionCatalogue.GMAIL_DELETE -> gmailDelete(intent) to false

            ActionCatalogue.MEDIA_PLAY -> mediaPlay(intent.arg("query")) to false
            ActionCatalogue.MEDIA_PAUSE -> media(false) to false
            ActionCatalogue.MEDIA_NEXT -> media(true) to false

            ActionCatalogue.SCREEN_READ -> screenRead() to false
            ActionCatalogue.TAP_TEXT -> tap(intent.arg("text")) to false
            ActionCatalogue.TYPE_TEXT -> type(intent.arg("text")) to false
            ActionCatalogue.SCROLL -> scroll(intent.arg("direction")) to false
            ActionCatalogue.BACK -> (accessibility()?.let { it.back(); "Going back." } ?: needA11y()) to false
            ActionCatalogue.HOME -> (accessibility()?.let { it.home(); "Home screen." } ?: needA11y()) to false

            else -> "I'm not sure how to do that yet." to false
        }
    }

    // ---- AI-backed answers ----

    private suspend fun webAnswer(query: String): String {
        if (query.isBlank()) return "What would you like me to look up?"
        val client = primary ?: return "I need an AI key set up before I can look that up."
        val r = client.groundedAnswer(query)
        val src = r.sources.take(2)
        return if (src.isNotEmpty()) "${r.text} According to ${src.joinToString(" and ")}." else r.text
    }

    private suspend fun deepAnswer(query: String): String {
        if (query.isBlank()) return "What would you like me to think through?"
        if (clients.isEmpty()) return "I need an AI key set up first."
        return Ensemble.deepAnswer(clients, query)
    }

    // ---- Gmail ----

    private suspend fun gmailOverview(): String {
        if (!gmail.isSignedIn()) return "Please sign in to Gmail in settings first."
        lastMails = gmail.overview()
        if (lastMails.isEmpty()) return "Your inbox looks empty, or I couldn't reach Gmail."
        val sb = StringBuilder("You have ${lastMails.size} recent mails. ")
        lastMails.forEachIndexed { i, m -> sb.append("${i + 1}: ${cleanSender(m.from)}, ${m.subject}. ") }
        return sb.toString()
    }

    private fun gmailOpen(intent: AssistantIntent): String {
        val mail = pickMail(intent) ?: return "Which mail? Try the number from the overview."
        return "From ${cleanSender(mail.from)}. Subject: ${mail.subject}. ${mail.snippet}"
    }

    private suspend fun gmailSend(intent: AssistantIntent): String {
        val to = intent.arg("to")
        if (to.isBlank()) return "Who should I send it to?"
        return if (gmail.send(to, intent.arg("subject"), intent.arg("body"))) "Sent to $to." else "I couldn't send that mail."
    }

    private suspend fun gmailDelete(intent: AssistantIntent): String {
        val mail = pickMail(intent) ?: return "Which mail should I delete?"
        return if (gmail.trash(mail.id)) "Moved that mail to trash." else "I couldn't delete it."
    }

    private fun pickMail(intent: AssistantIntent): GmailRepo.Mail? {
        intent.arg("index").toIntOrNull()?.let { return lastMails.getOrNull(it - 1) }
        val q = intent.arg("query").lowercase()
        if (q.isNotBlank()) return lastMails.firstOrNull {
            it.from.lowercase().contains(q) || it.subject.lowercase().contains(q)
        }
        return null
    }

    private fun cleanSender(from: String): String =
        Regex("""^"?([^"<]+)"?\s*<.*>""").find(from)?.groupValues?.get(1)?.trim()
            ?: from.substringBefore("<").ifBlank { from }.trim()

    // ---- Media + screen ----

    private suspend fun mediaPlay(query: String): String {
        val a11y = accessibility() ?: return needA11y()
        if (query.isBlank()) { a11y.tapByText("play"); return "Playing." }
        delay(300)
        return if (a11y.tapByText(query)) "Playing $query." else
            "I couldn't find $query on screen. Open the app and its playlist first."
    }

    private fun media(next: Boolean): String {
        val a11y = accessibility() ?: return needA11y()
        return if (a11y.tapByText(if (next) "next" else "pause")) "Done." else "I couldn't do that."
    }

    private fun screenRead(): String {
        val a11y = accessibility() ?: return needA11y()
        val lines = a11y.describeScreen()
        return if (lines.isEmpty()) "I can't read this screen." else "On screen: " + lines.joinToString(", ")
    }

    private fun tap(text: String): String {
        if (text.isBlank()) return "Tap what?"
        val a11y = accessibility() ?: return needA11y()
        return if (a11y.tapByText(text)) "Tapped $text." else "I couldn't find $text."
    }

    private fun type(text: String): String {
        val a11y = accessibility() ?: return needA11y()
        return if (a11y.typeText(text)) "Typed it." else "There's no text field focused."
    }

    private fun scroll(direction: String): String {
        val a11y = accessibility() ?: return needA11y()
        return if (a11y.scroll(!direction.lowercase().startsWith("up"))) "Scrolled." else "I can't scroll here."
    }

    private fun accessibility(): NovaAccessibilityService? = NovaAccessibilityService.instance
    private fun needA11y(): String = "I need the accessibility permission for that. Enable it in settings."
}
