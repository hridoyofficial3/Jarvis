package com.jarvis.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.switchmaterial.SwitchMaterial
import com.jarvis.assistant.R
import com.jarvis.assistant.ai.LlmClient
import com.jarvis.assistant.security.PermissionGateManager
import com.jarvis.assistant.security.SecurePrefsManager
import com.jarvis.assistant.service.JarvisAccessibilityService
import com.jarvis.assistant.service.JarvisNotificationService
import com.jarvis.assistant.voice.VoiceManager
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SecurePrefsManager
    private lateinit var gate: PermissionGateManager
    private lateinit var llmClient: LlmClient
    private lateinit var voiceManager: VoiceManager

    private lateinit var tvLog: TextView
    private lateinit var tvStatus: TextView
    private lateinit var etCommand: EditText
    private lateinit var switchKillSwitch: SwitchMaterial

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = SecurePrefsManager(this)
        gate = PermissionGateManager(prefs)
        llmClient = LlmClient(prefs)

        tvLog = findViewById(R.id.tvLog)
        tvStatus = findViewById(R.id.tvStatus)
        etCommand = findViewById(R.id.etCommand)
        switchKillSwitch = findViewById(R.id.switchKillSwitch)

        voiceManager = VoiceManager(this, prefs) { recognizedText ->
            etCommand.setText(recognizedText)
            executeUserDirective(recognizedText)
        }

        switchKillSwitch.isChecked = prefs.isKillSwitchEnabled()
        updateStatusText()

        switchKillSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.setKillSwitch(isChecked)
            if (isChecked) voiceManager.stopSpeaking()
            updateStatusText()
        }

        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnNotification).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnVoice).setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            } else {
                voiceManager.startListening()
            }
        }

        findViewById<Button>(R.id.btnSend).setOnClickListener {
            val cmd = etCommand.text.toString().trim()
            if (cmd.isNotEmpty()) {
                etCommand.setText("")
                executeUserDirective(cmd)
            }
        }
    }

    private fun updateStatusText() {
        tvStatus.text = if (prefs.isKillSwitchEnabled()) {
            "Status: KILL-SWITCH ACTIVE (All AI & Voice Halted)"
        } else {
            "Status: Active (Protected by Permission Gate)"
        }
    }

    private fun appendLog(line: String) {
        tvLog.append("\n$line\n")
    }

    private fun executeUserDirective(userCommand: String) {
        if (prefs.isKillSwitchEnabled()) {
            appendLog("[Blocked] Kill-Switch চালু আছে।")
            return
        }

        appendLog("You: $userCommand")
        lifecycleScope.launch {
            val acc = JarvisAccessibilityService.instance
            val screenText = acc?.readOnScreenContent() ?: "Accessibility not enabled."
            val notifText = JarvisNotificationService.getRecentNotifications()

            val decision = llmClient.decideAction(userCommand, screenText, notifText)
            appendLog("Jarvis: ${decision.reply}")
            voiceManager.speak(decision.reply)

            when (decision.action) {
                "OPEN_APP" -> {
                    val pkg = decision.target.trim()
                    val allowed = gate.requestAccess(
                        activity = this@MainActivity,
                        hasExplicitUserDirective = true,
                        type = PermissionGateManager.TargetType.APP,
                        targetIdentifier = pkg
                    )
                    if (allowed) {
                        val opened = acc?.openAppByPackage(pkg) ?: false
                        appendLog(if (opened) "[Action] Opened $pkg" else "[Error] App not found: $pkg")
                    } else {
                        appendLog("[Denied] আপনি $pkg খোলার অনুমতি দেননি।")
                    }
                }

                "READ_FILE" -> {
                    val path = decision.target.trim()
                    val allowed = gate.requestAccess(
                        activity = this@MainActivity,
                        hasExplicitUserDirective = true,
                        type = PermissionGateManager.TargetType.FILE,
                        targetIdentifier = path
                    )
                    if (allowed) {
                        val file = File(path)
                        if (file.exists() && file.canRead()) {
                            appendLog("[File Content]\n${file.readText().take(1500)}")
                        } else {
                            appendLog("[Error] ফাইলটি পাওয়া যায়নি বা পড়া যাচ্ছে না: $path")
                        }
                    } else {
                        appendLog("[Denied] আপনি ফাইলটি পড়ার অনুমতি দেননি।")
                    }
                }

                "TAP" -> {
                    val parts = decision.target.split(",")
                    if (parts.size == 2) {
                        val x = parts[0].trim().toFloatOrNull() ?: 0f
                        val y = parts[1].trim().toFloatOrNull() ?: 0f
                        acc?.performTap(x, y)
                    }
                }

                "TYPE_TEXT" -> acc?.typeText(decision.target)
                "BACK" -> acc?.goBack()
                "HOME" -> acc?.goHome()
            }
        }
    }

    override fun onDestroy() {
        voiceManager.shutdown()
        super.onDestroy()
    }
}