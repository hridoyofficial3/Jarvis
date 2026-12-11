package com.jarvis.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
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
    private lateinit var miniWave: MiniWaveView
    private lateinit var chatScroll: ScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var tvStatus: TextView
    private lateinit var tvOrbState: TextView
    private lateinit var etCommand: EditText
    private lateinit var btnMic: ImageButton
    private lateinit var btnSend: ImageButton
    private lateinit var btnVoiceToggle: ImageButton

    private var orbState = OrbState.IDLE
    private val uiHandler = Handler(Looper.getMainLooper())
    private var idleRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.BLACK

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
        miniWave = findViewById(R.id.miniWave)
        chatScroll = findViewById(R.id.chatScroll)
        chatContainer = findViewById(R.id.chatContainer)
        tvStatus = findViewById(R.id.tvStatus)
        tvOrbState = findViewById(R.id.tvOrbState)
        etCommand = findViewById(R.id.etCommand)
        btnMic = findViewById(R.id.btnMic)
        btnSend = findViewById(R.id.btnSend)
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
                miniWave.updateVoiceLevel(rmsDb)
            },
            onListeningStateChanged = { isListening ->
                runOnUiThread {
                    if (isListening) {
                        setOrbState(OrbState.LISTENING)
                    } else if (orbState == OrbState.LISTENING) {
                        setOrbState(OrbState.IDLE)
                    }
                }
            },
            onSpeakingStateChanged = { speaking ->
                runOnUiThread {
                    cancelIdleTimer()
                    if (speaking) {
                        setOrbState(OrbState.SPEAKING)
                    } else if (orbState == OrbState.SPEAKING) {
                        setOrbState(OrbState.IDLE)
                    }
                }
            }
        )

        addMessage("হাই! কেমন আছো?", isUser = false)
        setOrbState(OrbState.IDLE)
        updateStatusText()
        updateVoiceToggleIcon()
        updateSendButton()

        val openSettings = View.OnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<ImageButton>(R.id.btnMenu).setOnClickListener(openSettings)
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener(openSettings)

        btnVoiceToggle.setOnClickListener {
            val next = !prefs.isTtsEnabled()
            prefs.setTtsEnabled(next)
            if (!next) {
                voiceManager.stopSpeaking()
                cancelIdleTimer()
                if (orbState == OrbState.SPEAKING) setOrbState(OrbState.IDLE)
            }
            updateVoiceToggleIcon()
            Toast.makeText(this, if (next) "ভয়েস আউটপুট চালু" else "ভয়েস আউটপুট মিউট", Toast.LENGTH_SHORT).show()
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

        btnSend.setOnClickListener { sendTypedMessage() }

        etCommand.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateSendButton()
            }
        })

        etCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendTypedMessage()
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

    // ---------- UI হেল্পার ----------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun sendTypedMessage() {
        val cmd = etCommand.text.toString().trim()
        if (cmd.isNotEmpty()) {
            etCommand.setText("")
            executeUserDirective(cmd)
        }
    }

    private fun updateSendButton() {
        val hasText = etCommand.text.toString().isNotBlank()
        btnSend.visibility = if (hasText) View.VISIBLE else View.GONE
        btnMic.visibility = if (hasText) View.GONE else View.VISIBLE
    }

    private fun updateVoiceToggleIcon() {
        btnVoiceToggle.alpha = if (prefs.isTtsEnabled()) 1.0f else 0.4f
    }

    private fun setOrbState(state: OrbState) {
        orbState = state
        jarvisOrbView.setState(state)
        miniWave.setState(state)
        when (state) {
            OrbState.IDLE -> {
                tvOrbState.text = "জারভিস সক্রিয় • কথা বলতে অরব বা মাইক চাপুন"
                tvOrbState.setTextColor(Color.parseColor("#9CA3AF"))
            }
            OrbState.LISTENING -> {
                tvOrbState.text = "জারভিস সক্রিয় • শুনছে"
                tvOrbState.setTextColor(Color.parseColor("#FFD166"))
            }
            OrbState.THINKING -> {
                tvOrbState.text = "জারভিস ভাবছে..."
                tvOrbState.setTextColor(Color.parseColor("#C4B5FD"))
            }
            OrbState.SPEAKING -> {
                tvOrbState.text = "জারভিস বলছে..."
                tvOrbState.setTextColor(Color.parseColor("#FFD166"))
            }
        }
    }

    private fun setStatus(dotColor: Int, label: String) {
        val s = SpannableString("● $label")
        s.setSpan(ForegroundColorSpan(dotColor), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(ForegroundColorSpan(Color.parseColor("#A7B0BE")), 1, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        tvStatus.text = s
    }

    private fun updateStatusText() {
        when {
            prefs.isKillSwitchEnabled() -> setStatus(Color.parseColor("#F87171"), "Kill-Switch Active")
            JarvisAccessibilityService.instance == null -> setStatus(Color.parseColor("#FBBF24"), "Enable Accessibility")
            else -> setStatus(Color.parseColor("#4ADE80"), "Active")
        }
    }

    private fun addMessage(text: String, isUser: Boolean, isLog: Boolean = false) {
        val tv = TextView(this)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(14)

        if (isUser) {
            lp.gravity = Gravity.END
            lp.marginStart = dp(56)
            tv.setBackgroundResource(R.drawable.bg_user_bubble)
            tv.setPadding(dp(24), dp(14), dp(24), dp(14))
            tv.textSize = 19f
            tv.setTextColor(Color.WHITE)
        } else {
            lp.gravity = Gravity.START
            lp.marginEnd = dp(16)
            if (isLog) {
                tv.textSize = 14f
                tv.setTextColor(Color.parseColor("#B6BDCB"))
            } else {
                tv.textSize = 20f
                tv.setTextColor(Color.WHITE)
            }
        }

        tv.setLineSpacing(dp(4).toFloat(), 1f)
        tv.text = text
        tv.layoutParams = lp
        chatContainer.addView(tv)

        if (chatContainer.childCount > 60) {
            chatContainer.removeViewAt(0)
        }
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun appendLog(line: String) {
        addMessage(line, isUser = false, isLog = true)
    }

    // ---------- ভয়েস অবস্থা ----------

    private fun cancelIdleTimer() {
        idleRunnable?.let { uiHandler.removeCallbacks(it) }
        idleRunnable = null
    }

    private fun scheduleIdle(ms: Long) {
        cancelIdleTimer()
        val r = Runnable {
            if (orbState == OrbState.SPEAKING) setOrbState(OrbState.IDLE)
        }
        idleRunnable = r
        uiHandler.postDelayed(r, ms)
    }

    private fun speakReply(text: String) {
        cancelIdleTimer()
        setOrbState(OrbState.SPEAKING)
        if (prefs.isTtsEnabled() && !prefs.isKillSwitchEnabled()) {
            voiceManager.speak(text)
            // TTS থেকে কোনো সাড়া না এলে অরব যেন আটকে না থাকে
            scheduleIdle((text.length * 150L).coerceIn(4000L, 60000L))
        } else {
            // ভয়েস বন্ধ থাকলেও উত্তর দেওয়ার সময় অরব নড়বে
            scheduleIdle((text.length * 45L).coerceIn(1200L, 7000L))
        }
    }

    private fun startVoiceInputWithPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
        } else {
            cancelIdleTimer()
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

    // ---------- কমান্ড চালানো ----------

    private fun executeUserDirective(userCommand: String) {
        if (prefs.isKillSwitchEnabled()) {
            appendLog("[Blocked] Kill-Switch চালু আছে।")
            return
        }

        addMessage(userCommand, isUser = true)
        cancelIdleTimer()
        voiceManager.stopSpeaking()
        setOrbState(OrbState.THINKING)

        lifecycleScope.launch {
            val acc = JarvisAccessibilityService.instance
            val screenText = acc?.readOnScreenContent() ?: "Accessibility not enabled."
            val notifText = JarvisNotificationService.getRecentNotifications()

            val decision = llmClient.decideAction(userCommand, screenText, notifText)
            addMessage(decision.reply, isUser = false)
            speakReply(decision.reply)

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
                            val content = try {
                                file.readText().take(1500)
                            } catch (e: Exception) {
                                "পড়তে সমস্যা: ${e.message}"
                            }
                            appendLog("[File Content]\n$content")
                        } else {
                            appendLog("[Error] ফাইলটি পাওয়া যায়নি বা পড়া যাচ্ছে না: $path")
                        }
                    } else {
                        appendLog("[Denied] আপনি ফাইলটি পড়ার অনুমতি দেননি।")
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
        cancelIdleTimer()
        voiceManager.shutdown()
        super.onDestroy()
    }
}
