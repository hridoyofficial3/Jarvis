package com.jarvis.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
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

    private lateinit var jarvisOrbView: JarvisOrbView
    private lateinit var chatScroll: ScrollView
    private lateinit var tvResponse: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvOrbState: TextView
    private lateinit var etCommand: EditText
    private lateinit var btnMic: ImageButton
    private lateinit var btnVoiceToggle: ImageButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.parseColor("#06070B")

        setContentView(R.layout.activity_main)

        val rootView = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomPadding = maxOf(systemBars.bottom, ime.bottom)
            view.setPadding(systemBars.left, 0, systemBars.right, bottomPadding)
            insets
        }

        prefs = SecurePrefsManager(this)
        gate = PermissionGateManager(prefs)
        llmClient = LlmClient(prefs)

        jarvisOrbView = findViewById(R.id.jarvisOrbView)
        chatScroll = findViewById(R.id.chatScroll)
        tvResponse = findViewById(R.id.tvResponse)
        tvStatus = findViewById(R.id.tvStatus)
        tvOrbState = findViewById(R.id.tvOrbState)
        etCommand = findViewById(R.id.etCommand)
        btnMic = findViewById(R.id.btnMic)
        btnVoiceToggle = findViewById(R.id.btnVoiceToggle)

        voiceManager = VoiceManager(
            context = this,
            prefs = prefs,
            onSpeechResult = { recognizedText ->
                etCommand.setText("")
                executeUserDirective(recognizedText)
            },
            onRmsChanged = { rmsDb ->
                jarvisOrbView.updateVoiceLevel(rmsDb)
            },
            onListeningStateChanged = { isListening ->
                runOnUiThread {
                    if (isListening) {
                        tvOrbState.text = "জারভিস সক্রিয় • শুনছে..."
                        tvOrbState.setTextColor(Color.parseColor("#FFD166"))
                    } else {
                        jarvisOrbView.resetVoiceLevel()
                        tvOrbState.text = "জারভিস সক্রিয় • কথা বলতে অরব বা মাইক চাপুন"
                        tvOrbState.setTextColor(Color.parseColor("#94A3B8"))
                    }
                }
            }
        )

        updateStatusText()
        updateVoiceToggleIcon()

        val openSettings = View.OnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<ImageButton>(R.id.btnMenu).setOnClickListener(openSettings)
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener(openSettings)

        btnVoiceToggle.setOnClickListener {
            val next = !prefs.isTtsEnabled()
            prefs.setTtsEnabled(next)
            if (!next) voiceManager.stopSpeaking()
            updateVoiceToggleIcon()
            Toast.makeText(this, if (next) "ভয়েস আউটপুট চালু" else "ভয়েস আউটপুট মিউট", Toast.LENGTH_SHORT).show()
        }

        findViewById<ImageButton>(R.id.btnAdd).setOnClickListener {
            executeUserDirective("সর্বশেষ নোটিফিকেশন ও স্ক্রিনের সারসংক্ষেপ বলো")
        }

        tvStatus.setOnClickListener {
            if (JarvisAccessibilityService.instance == null) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val triggerVoice = View.OnClickListener { startVoiceInputWithPermission() }
        btnMic.setOnClickListener(triggerVoice)
        jarvisOrbView.setOnClickListener(triggerVoice)

        etCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                val cmd = etCommand.text.toString().trim()
                if (cmd.isNotEmpty()) {
                    etCommand.setText("")
                    executeUserDirective(cmd)
                }
                true
            } else {
                false
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatusText()
        updateVoiceToggleIcon()
    }

    private fun updateVoiceToggleIcon() {
        btnVoiceToggle.alpha = if (prefs.isTtsEnabled()) 1.0f else 0.4f
    }

    private fun startVoiceInputWithPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
        } else {
            voiceManager.stopSpeaking()
            voiceManager.startListening()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            voiceManager.startListening()
        }
    }

    private fun updateStatusText() {
        when {
            prefs.isKillSwitchEnabled() -> {
                tvStatus.text = "● Kill-Switch Active"
                tvStatus.setTextColor(Color.parseColor("#F87171"))
            }
            JarvisAccessibilityService.instance == null -> {
                tvStatus.text = "● Enable Accessibility"
                tvStatus.setTextColor(Color.parseColor("#FBBF24"))
            }
            else -> {
                tvStatus.text = "● Active"
                tvStatus.setTextColor(Color.parseColor("#4ADE80"))
            }
        }
    }

    private fun appendLog(line: String) {
        tvResponse.append("\n\n$line")
        chatScroll.post {
            chatScroll.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun executeUserDirective(userCommand: String) {
        if (prefs.isKillSwitchEnabled()) {
            appendLog("[Blocked] Kill-Switch চালু আছে।")
            return
        }

        appendLog("তুমি: $userCommand")
        tvOrbState.text = "জারভিস ভাবছে..."

        lifecycleScope.launch {
            val acc = JarvisAccessibilityService.instance
            val screenText = acc?.readOnScreenContent() ?: "Accessibility not enabled."
            val notifText = JarvisNotificationService.getRecentNotifications()

            val decision = llmClient.decideAction(userCommand, screenText, notifText)
            appendLog("জারভিস: ${decision.reply}")
            tvOrbState.text = "জারভিস সক্রিয় • কথা বলতে অরব বা মাইক চাপুন"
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
                            val content = try { file.readText().take(1500) } catch (e: Exception) { "পড়তে সমস্যা: ${e.message}" }
                            appendLog("[File Content]\n$content")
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
