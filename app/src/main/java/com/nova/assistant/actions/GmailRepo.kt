package com.nova.assistant.actions

import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.gmail.Gmail
import com.google.api.services.gmail.GmailScopes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Properties
import javax.mail.Session
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage
import android.util.Base64 as AndroidBase64

/**
 * Gmail control through the official API. Requires the user to have signed in
 * (handled in SettingsActivity) with Gmail scopes. All methods are suspend and
 * run off the main thread.
 *
 * NOTE: requires the JavaMail (com.sun.mail:android-mail/android-activation)
 * dependency for MimeMessage; add it in build.gradle if send is needed.
 */
class GmailRepo(private val context: Context) {

    private fun service(): Gmail? {
        val account = GoogleSignIn.getLastSignedInAccount(context) ?: return null
        val credential = GoogleAccountCredential.usingOAuth2(
            context, listOf(GmailScopes.GMAIL_MODIFY, GmailScopes.GMAIL_SEND)
        )
        credential.selectedAccount = account.account
        return Gmail.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance(), credential)
            .setApplicationName("Nova Assistant")
            .build()
    }

    data class Mail(val id: String, val from: String, val subject: String, val snippet: String)

    suspend fun overview(max: Long = 6): List<Mail> = withContext(Dispatchers.IO) {
        val gmail = service() ?: return@withContext emptyList()
        val list = gmail.users().messages().list("me")
            .setQ("in:inbox")
            .setMaxResults(max)
            .execute()
        val ids = list.messages ?: return@withContext emptyList()
        ids.mapNotNull { ref ->
            try {
                val msg = gmail.users().messages().get("me", ref.id)
                    .setFormat("metadata")
                    .setMetadataHeaders(listOf("From", "Subject"))
                    .execute()
                val headers = msg.payload?.headers.orEmpty()
                Mail(
                    id = ref.id,
                    from = headers.firstOrNull { it.name == "From" }?.value.orEmpty(),
                    subject = headers.firstOrNull { it.name == "Subject" }?.value.orEmpty(),
                    snippet = msg.snippet.orEmpty()
                )
            } catch (e: Exception) { null }
        }
    }

    suspend fun send(to: String, subject: String, body: String): Boolean =
        withContext(Dispatchers.IO) {
            val gmail = service() ?: return@withContext false
            try {
                val props = Properties()
                val session = Session.getDefaultInstance(props, null)
                val email = MimeMessage(session).apply {
                    setFrom(InternetAddress("me"))
                    addRecipient(
                        javax.mail.Message.RecipientType.TO,
                        InternetAddress(to)
                    )
                    setSubject(subject)
                    setText(body)
                }
                val buffer = java.io.ByteArrayOutputStream()
                email.writeTo(buffer)
                val encoded = AndroidBase64.encodeToString(
                    buffer.toByteArray(),
                    AndroidBase64.URL_SAFE or AndroidBase64.NO_WRAP
                )
                val message = com.google.api.services.gmail.model.Message().setRaw(encoded)
                gmail.users().messages().send("me", message).execute()
                true
            } catch (e: Exception) {
                false
            }
        }

    /** Moves a message to Trash (recoverable — never a hard delete). */
    suspend fun trash(id: String): Boolean = withContext(Dispatchers.IO) {
        val gmail = service() ?: return@withContext false
        try {
            gmail.users().messages().trash("me", id).execute()
            true
        } catch (e: Exception) {
            false
        }
    }

    fun isSignedIn(): Boolean = GoogleSignIn.getLastSignedInAccount(context) != null
}
