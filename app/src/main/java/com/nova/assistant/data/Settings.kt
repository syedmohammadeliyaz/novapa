package com.nova.assistant.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Single source of truth for configuration. API keys live in an
 * EncryptedSharedPreferences file (not plain text); toggles in a normal file.
 */
class Settings private constructor(context: Context) {

    private val plain: SharedPreferences =
        context.getSharedPreferences("nova_prefs", Context.MODE_PRIVATE)

    private val secure: SharedPreferences by lazy {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context, "nova_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    // ---- Identity (no defaults; name is required before turning on) ----
    var assistantName: String
        get() = plain.getString(KEY_NAME, "") ?: ""
        set(v) = plain.edit().putString(KEY_NAME, v.trim()).apply()

    /** Spoken trigger phrase. Empty = fall back to the assistant name. */
    var wakePhrase: String
        get() = plain.getString(KEY_WAKE, "") ?: ""
        set(v) = plain.edit().putString(KEY_WAKE, v.trim()).apply()

    /** What the assistant calls the user. */
    var userName: String
        get() = plain.getString(KEY_USER, "") ?: ""
        set(v) = plain.edit().putString(KEY_USER, v.trim()).apply()

    /** Selected TTS voice id (Voice.getName()). Empty = system default. */
    var voiceName: String
        get() = plain.getString(KEY_VOICE, "") ?: ""
        set(v) = plain.edit().putString(KEY_VOICE, v).apply()

    // ---- Behaviour ----
    var startOnBoot: Boolean
        get() = plain.getBoolean(KEY_BOOT, false)
        set(v) = plain.edit().putBoolean(KEY_BOOT, v).apply()

    var serviceEnabled: Boolean
        get() = plain.getBoolean(KEY_SERVICE, false)
        set(v) = plain.edit().putBoolean(KEY_SERVICE, v).apply()

    /** Auto-learn ("train data"). OFF by default. */
    var learningEnabled: Boolean
        get() = plain.getBoolean(KEY_LEARN, false)
        set(v) = plain.edit().putBoolean(KEY_LEARN, v).apply()

    // ---- AI providers (multi-select) ----
    var enabledProviders: Set<String>
        get() = plain.getStringSet(KEY_PROVIDERS, emptySet()) ?: emptySet()
        set(v) = plain.edit().putStringSet(KEY_PROVIDERS, v).apply()

    var claudeKey: String
        get() = secure.getString(KEY_CLAUDE, "") ?: ""
        set(v) = secure.edit().putString(KEY_CLAUDE, v.trim()).apply()

    var openAiKey: String
        get() = secure.getString(KEY_OPENAI, "") ?: ""
        set(v) = secure.edit().putString(KEY_OPENAI, v.trim()).apply()

    var geminiKey: String
        get() = secure.getString(KEY_GEMINI, "") ?: ""
        set(v) = secure.edit().putString(KEY_GEMINI, v.trim()).apply()

    fun keyFor(provider: String): String = when (provider) {
        Providers.CLAUDE -> claudeKey
        Providers.OPENAI -> openAiKey
        Providers.GEMINI -> geminiKey
        else -> ""
    }

    /** Enabled providers that also have a key, in canonical order. */
    fun enabledWithKeys(): List<String> =
        Providers.ORDER.filter { it in enabledProviders && keyFor(it).isNotBlank() }

    fun hasUsableKey(): Boolean = enabledWithKeys().isNotEmpty()

    fun effectiveWake(): String = wakePhrase.ifBlank { assistantName }

    /** Minimum config to run: a name and at least one usable provider key. */
    fun isConfigured(): Boolean = assistantName.isNotBlank() && hasUsableKey()

    // ---- Finance blocklist ----
    var blockedPackages: Set<String>
        get() = plain.getStringSet(KEY_BLOCKED, DEFAULT_BLOCKED) ?: DEFAULT_BLOCKED
        set(v) = plain.edit().putStringSet(KEY_BLOCKED, v).apply()

    companion object {
        private const val KEY_NAME = "assistant_name"
        private const val KEY_WAKE = "wake_phrase"
        private const val KEY_USER = "user_name"
        private const val KEY_VOICE = "voice_name"
        private const val KEY_BOOT = "start_on_boot"
        private const val KEY_SERVICE = "service_enabled"
        private const val KEY_LEARN = "learning_enabled"
        private const val KEY_PROVIDERS = "providers"
        private const val KEY_CLAUDE = "claude_key"
        private const val KEY_OPENAI = "openai_key"
        private const val KEY_GEMINI = "gemini_key"
        private const val KEY_BLOCKED = "blocked_packages"

        val DEFAULT_BLOCKED: Set<String> = setOf(
            "com.google.android.apps.nbu.paisa.user", "com.phonepe.app",
            "net.one97.paytm", "in.org.npci.upiapp", "com.csam.icici.bank.imobile",
            "com.sbi.lotusintouch", "com.sbi.SBIFreedomPlus", "com.snapwork.hdfc",
            "com.axis.mobile", "com.fss.pnbpsp", "com.bankofbaroda.mconnect",
            "com.amazon.in.amazonpay", "com.whatsapp.payments", "com.coinbase.android",
            "com.binance.dev", "com.paypal.android.p2pmobile"
        )

        @Volatile private var instance: Settings? = null
        fun get(context: Context): Settings =
            instance ?: synchronized(this) {
                instance ?: Settings(context.applicationContext).also { instance = it }
            }
    }
}
