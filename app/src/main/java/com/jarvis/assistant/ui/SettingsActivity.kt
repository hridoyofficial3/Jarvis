package com.jarvis.assistant.ui

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.switchmaterial.SwitchMaterial
import com.jarvis.assistant.R
import com.jarvis.assistant.security.SecurePrefsManager

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val prefs = SecurePrefsManager(this)

        val etApiKey = findViewById<EditText>(R.id.etApiKey)
        val etBaseUrl = findViewById<EditText>(R.id.etBaseUrl)
        val etModelName = findViewById<EditText>(R.id.etModelName)
        val switchVoiceMode = findViewById<SwitchMaterial>(R.id.switchVoiceMode)

        etApiKey.setText(prefs.getApiKey())
        etBaseUrl.setText(prefs.getBaseUrl())
        etModelName.setText(prefs.getModelName())
        switchVoiceMode.isChecked = prefs.isVoiceEnabled()

        findViewById<Button>(R.id.btnSaveSettings).setOnClickListener {
            prefs.saveApiKey(etApiKey.text.toString())
            prefs.saveBaseUrl(etBaseUrl.text.toString())
            prefs.saveModelName(etModelName.text.toString())
            prefs.setVoiceEnabled(switchVoiceMode.isChecked)
            Toast.makeText(this, "Encrypted settings saved!", Toast.LENGTH_SHORT).show()
            finish()
        }

        findViewById<Button>(R.id.btnClearPermissions).setOnClickListener {
            prefs.clearAllAuthorizations()
            Toast.makeText(this, "সব অ্যাপ ও ফাইলের অনুমতি রিসেট করা হয়েছে।", Toast.LENGTH_SHORT).show()
        }
    }
}