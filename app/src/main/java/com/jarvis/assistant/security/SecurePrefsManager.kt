package com.jarvis.assistant.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecurePrefsManager(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "jarvis_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun saveApiKey(key: String) = prefs.edit().putString("api_key", key.trim()).apply()
    fun getApiKey(): String = prefs.getString("api_key", "") ?: ""

    fun saveBaseUrl(url: String) = prefs.edit().putString("base_url", url.trim()).apply()
    fun getBaseUrl(): String =
        prefs.getString("base_url", "https://api.openai.com/v1/chat/completions")
            ?: "https://api.openai.com/v1/chat/completions"

    fun saveModelName(model: String) = prefs.edit().putString("model_name", model.trim()).apply()
    fun getModelName(): String = prefs.getString("model_name", "gpt-4o-mini") ?: "gpt-4o-mini"

    fun setKillSwitch(enabled: Boolean) = prefs.edit().putBoolean("kill_switch", enabled).apply()
    fun isKillSwitchEnabled(): Boolean = prefs.getBoolean("kill_switch", false)

    fun setVoiceEnabled(enabled: Boolean) = prefs.edit().putBoolean("voice_enabled", enabled).apply()
    fun isVoiceEnabled(): Boolean = prefs.getBoolean("voice_enabled", true)

    fun isTargetAuthorized(targetKey: String): Boolean {
        val set = prefs.getStringSet("authorized_targets", emptySet()) ?: emptySet()
        return set.contains(targetKey)
    }

    fun authorizeTargetPermanently(targetKey: String) {
        val current = prefs.getStringSet("authorized_targets", emptySet())?.toMutableSet() ?: mutableSetOf()
        current.add(targetKey)
        prefs.edit().putStringSet("authorized_targets", current).apply()
    }

    fun clearAllAuthorizations() {
        prefs.edit().remove("authorized_targets").apply()
    }
}