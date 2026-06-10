package com.nova.assistant.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import com.google.api.services.gmail.GmailScopes
import com.nova.assistant.R
import com.nova.assistant.data.Providers
import com.nova.assistant.data.Settings
import com.nova.assistant.databinding.ActivitySettingsBinding
import com.nova.assistant.util.AssistantController
import com.nova.assistant.voice.Ears
import kotlinx.coroutines.launch
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var settings: Settings
    private var tts: TextToSpeech? = null
    private val voiceIds = mutableListOf<String>()   // parallel to spinner; "" = default

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { buildPermissionRows() }

    private val gmailSignIn = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        runCatching { GoogleSignIn.getSignedInAccountFromIntent(it.data).getResult(Exception::class.java) }
            .onSuccess { toast("Gmail connected.") }
            .onFailure { toast("Gmail sign-in cancelled.") }
        buildPermissionRows()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        settings = Settings.get(this)

        loadValues()
        initVoices()

        binding.powerBtn.setOnClickListener { togglePower() }
        binding.wakeRecordBtn.setOnClickListener { recordInto(isWake = true) }
        binding.userNameRecordBtn.setOnClickListener { recordInto(isWake = false) }
        binding.claudeSaveBtn.setOnClickListener { saveKey(Providers.CLAUDE) }
        binding.openAiSaveBtn.setOnClickListener { saveKey(Providers.OPENAI) }
        binding.geminiSaveBtn.setOnClickListener { saveKey(Providers.GEMINI) }
        binding.voicePreviewBtn.setOnClickListener { previewVoice() }
        binding.viewMemoryBtn.setOnClickListener {
            startActivity(Intent(this, MemoryActivity::class.java))
        }
        binding.saveBtn.setOnClickListener { saveAll() }
    }

    override fun onResume() {
        super.onResume()
        renderPower()
        buildPermissionRows()
    }

    // ---- load / save ----

    private fun loadValues() {
        binding.nameInput.setText(settings.assistantName)
        binding.userNameInput.setText(settings.userName)
        binding.claudeKeyInput.setText(settings.claudeKey)
        binding.openAiKeyInput.setText(settings.openAiKey)
        binding.geminiKeyInput.setText(settings.geminiKey)
        binding.cbClaude.isChecked = Providers.CLAUDE in settings.enabledProviders
        binding.cbOpenai.isChecked = Providers.OPENAI in settings.enabledProviders
        binding.cbGemini.isChecked = Providers.GEMINI in settings.enabledProviders
        binding.learnSwitch.isChecked = settings.learningEnabled
        binding.bootSwitch.isChecked = settings.startOnBoot
        binding.wakeLabel.text = "Wake phrase: " +
            (settings.wakePhrase.ifBlank { "(using the name)" })
    }

    private fun saveAll() {
        settings.assistantName = binding.nameInput.text?.toString().orEmpty()
        settings.userName = binding.userNameInput.text?.toString().orEmpty()
        val providers = buildSet {
            if (binding.cbClaude.isChecked) add(Providers.CLAUDE)
            if (binding.cbOpenai.isChecked) add(Providers.OPENAI)
            if (binding.cbGemini.isChecked) add(Providers.GEMINI)
        }
        settings.enabledProviders = providers
        settings.learningEnabled = binding.learnSwitch.isChecked
        settings.startOnBoot = binding.bootSwitch.isChecked
        toast("Saved.")
        finish()
    }

    private fun saveKey(provider: String) {
        val value = when (provider) {
            Providers.CLAUDE -> binding.claudeKeyInput.text?.toString()
            Providers.OPENAI -> binding.openAiKeyInput.text?.toString()
            else -> binding.geminiKeyInput.text?.toString()
        }.orEmpty().trim()
        if (value.isBlank()) { toast("Paste a key first."); return }
        AlertDialog.Builder(this)
            .setTitle("Save this key?")
            .setMessage("Store the ${Providers.label(provider)} API key on this device (encrypted)?")
            .setPositiveButton("Save") { _, _ ->
                when (provider) {
                    Providers.CLAUDE -> settings.claudeKey = value
                    Providers.OPENAI -> settings.openAiKey = value
                    else -> settings.geminiKey = value
                }
                toast("${Providers.label(provider)} key saved.")
            }
            .setNegativeButton("Don't save", null)
            .show()
    }

    // ---- power ----

    private fun togglePower() {
        if (settings.serviceEnabled) { AssistantController.stop(this); renderPower(); return }
        if (binding.nameInput.text.isNullOrBlank()) { toast("Enter the assistant's name first."); return }
        // persist name so the service sees it
        settings.assistantName = binding.nameInput.text.toString()
        if (!AssistantController.requiredGranted(this)) {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            permLauncher.launch(perms.toTypedArray()); return
        }
        if (!settings.hasUsableKey()) { toast("Enable a provider and save its key first."); return }
        AssistantController.start(this)
        binding.root.postDelayed({ renderPower() }, 400)
    }

    private fun renderPower() {
        val on = settings.serviceEnabled
        binding.powerBtn.setColorFilter(ContextCompat.getColor(this, if (on) R.color.ok else R.color.muted))
        binding.powerLabel.text = if (on) "Assistant is on" else "Assistant is off — tap to start"
    }

    // ---- voices ----

    private fun initVoices() {
        tts = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) return@TextToSpeech
            runOnUiThread { populateVoices() }
        }
    }

    private fun populateVoices() {
        val labels = mutableListOf("System default")
        voiceIds.clear(); voiceIds.add("")
        val voices: List<Voice> = runCatching {
            tts?.voices?.sortedBy { it.locale.toString() } ?: emptyList()
        }.getOrDefault(emptyList())
        for (v in voices) {
            labels.add("${v.locale.displayName} \u2014 ${v.name}")
            voiceIds.add(v.name)
        }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.voiceSpinner.adapter = adapter
        val idx = voiceIds.indexOf(settings.voiceName).takeIf { it >= 0 } ?: 0
        binding.voiceSpinner.setSelection(idx)
    }

    private fun selectedVoiceId(): String {
        val pos = binding.voiceSpinner.selectedItemPosition
        return voiceIds.getOrNull(pos) ?: ""
    }

    private fun previewVoice() {
        val id = selectedVoiceId()
        settings.voiceName = id   // persist immediately so the live service uses it next start
        val engine = tts ?: return
        if (id.isNotBlank()) engine.voices?.firstOrNull { it.name == id }?.let { engine.voice = it }
        else engine.language = Locale.getDefault()
        engine.speak("Hello, this is how I sound.", TextToSpeech.QUEUE_FLUSH, null, "preview")
    }

    // ---- voice capture for name fields ----

    private fun recordInto(isWake: Boolean) {
        if (!AssistantController.hasMic(this)) {
            permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)); return
        }
        val ears = Ears(this)
        if (!ears.available()) { toast("Speech recognition unavailable."); return }
        toast("Listening\u2026 say it now.")
        lifecycleScope.launch {
            var text = ""
            ears.listenOnce(partialResults = false).collect { ev ->
                if (ev is Ears.Event.Final) text = ev.text
            }
            text = text.trim()
            if (text.isBlank()) { toast("Didn't catch that."); return@launch }
            if (isWake) {
                settings.wakePhrase = text
                binding.wakeLabel.text = "Wake phrase: $text"
                speakBack("Wake phrase set to $text")
            } else {
                binding.userNameInput.setText(text)
                speakBack("I'll call you $text")
            }
        }
    }

    private fun speakBack(msg: String) {
        tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "confirm")
    }

    // ---- Gmail ----

    private fun connectGmail() {
        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(GmailScopes.GMAIL_MODIFY), Scope(GmailScopes.GMAIL_SEND))
            .build()
        gmailSignIn.launch(GoogleSignIn.getClient(this, options).signInIntent)
    }

    // ---- permissions list (built in code) ----

    private data class Perm(
        val title: String, val reason: String, val required: Boolean,
        val granted: () -> Boolean, val grant: () -> Unit
    )

    private fun buildPermissionRows() {
        val container = binding.permissionsContainer
        container.removeAllViews()
        val perms = listOf(
            Perm("Microphone", "So I can hear your voice commands.", true,
                { AssistantController.hasMic(this) },
                { AssistantController.openAppDetails(this) }),
            Perm("Notifications", "Required for the ongoing background-listening notice.", true,
                { AssistantController.hasNotifications(this) },
                { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                  else AssistantController.openAppDetails(this) }),
            Perm("App control (Accessibility)", "Lets me read the screen and tap/type in other apps.", false,
                { AssistantController.hasAccessibility() },
                { AssistantController.openAccessibilitySettings(this) }),
            Perm("Notification access", "Lets me give quick message overviews without opening apps.", false,
                { AssistantController.hasNotificationAccess(this) },
                { AssistantController.openNotificationAccess(this) }),
            Perm("Gmail", "Lets me read, send, and manage your email.", false,
                { GoogleSignIn.getLastSignedInAccount(this) != null },
                { connectGmail() }),
            Perm("Ignore battery optimization", "Keeps background listening alive and helps start-on-boot.", false,
                { AssistantController.ignoresBatteryOptimizations(this) },
                { AssistantController.openBatterySettings(this) })
        )
        val inflater = layoutInflater
        for (p in perms) {
            val row = inflater.inflate(R.layout.row_permission, container, false)
            row.findViewById<android.widget.TextView>(R.id.permTitle).text =
                p.title + if (p.required) " *" else ""
            row.findViewById<android.widget.TextView>(R.id.permReason).text = p.reason
            val status = row.findViewById<android.widget.TextView>(R.id.permStatus)
            val btn = row.findViewById<com.google.android.material.button.MaterialButton>(R.id.permGrant)
            if (p.granted()) {
                status.text = "Granted"
                status.setTextColor(ContextCompat.getColor(this, R.color.ok))
                btn.visibility = View.GONE
            } else {
                status.text = "Needed"
                status.setTextColor(ContextCompat.getColor(this, R.color.warn))
                btn.visibility = View.VISIBLE
                btn.setOnClickListener { p.grant() }
            }
            container.addView(row)
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        tts?.stop(); tts?.shutdown()
        super.onDestroy()
    }
}
