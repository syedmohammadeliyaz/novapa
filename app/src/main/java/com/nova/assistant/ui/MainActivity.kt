package com.nova.assistant.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.nova.assistant.R
import com.nova.assistant.data.ConversationBus
import com.nova.assistant.data.MicState
import com.nova.assistant.data.Settings
import com.nova.assistant.databinding.ActivityMainBinding
import com.nova.assistant.util.AssistantController
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var settings: Settings
    private val clockHandler = Handler(Looper.getMainLooper())

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { if (AssistantController.requiredGranted(this) && settings.isConfigured()) turnOn() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        settings = Settings.get(this)

        binding.settingsBtn.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.powerBtn.setOnClickListener { togglePower() }

        observeBus()
        startClock()
    }

    override fun onResume() {
        super.onResume()
        renderPower()
    }

    private fun togglePower() {
        if (settings.serviceEnabled) {
            AssistantController.stop(this)
            renderPower()
            return
        }
        // Turning ON — auto-prompt for whatever is missing.
        if (settings.assistantName.isBlank()) {
            toast("Set the assistant's name in settings first.")
            startActivity(Intent(this, SettingsActivity::class.java)); return
        }
        if (!AssistantController.requiredGranted(this)) { requestRequired(); return }
        if (!settings.hasUsableKey()) {
            toast("Add and enable an AI key in settings.")
            startActivity(Intent(this, SettingsActivity::class.java)); return
        }
        turnOn()
    }

    private fun turnOn() {
        AssistantController.start(this)
        binding.root.postDelayed({ renderPower() }, 400)
    }

    private fun requestRequired() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) permLauncher.launch(missing.toTypedArray())
    }

    private fun observeBus() {
        lifecycleScope.launch { ConversationBus.mic.collect { renderMic(it) } }
        lifecycleScope.launch {
            ConversationBus.partial.collect { p -> if (p.isNotBlank()) binding.transcript.text = "\u201C$p\u201D" }
        }
        lifecycleScope.launch { ConversationBus.turns.collect { binding.transcript.text = it.text } }
    }

    private fun renderMic(state: MicState) {
        if (!settings.serviceEnabled) { binding.stateLabel.text = "Off"; return }
        val name = settings.effectiveWake().ifBlank { "your assistant" }
        binding.stateLabel.text = when (state) {
            MicState.IDLE -> "Listening for \u201C$name\u201D"
            MicState.LISTENING -> "Listening\u2026"
            MicState.THINKING -> "Thinking\u2026"
            MicState.SPEAKING -> "Speaking\u2026"
        }
        val active = state != MicState.IDLE
        binding.orbGlow.animate().alpha(if (active) 1f else 0.5f)
            .scaleX(if (active) 1.08f else 1f).scaleY(if (active) 1.08f else 1f)
            .setDuration(300).start()
    }

    private fun renderPower() {
        val on = settings.serviceEnabled
        binding.powerBtn.setColorFilter(
            ContextCompat.getColor(this, if (on) R.color.ok else R.color.muted)
        )
        binding.powerLabel.text = if (on) "On — tap to turn off" else "Tap to turn on"
        if (!on) {
            binding.stateLabel.text = "Off"
            binding.orbGlow.animate().alpha(0.4f).scaleX(1f).scaleY(1f).setDuration(200).start()
        }
    }

    private fun startClock() {
        val tick = object : Runnable {
            override fun run() {
                binding.clock.text = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                clockHandler.postDelayed(this, 10_000)
            }
        }
        clockHandler.post(tick)
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        clockHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
