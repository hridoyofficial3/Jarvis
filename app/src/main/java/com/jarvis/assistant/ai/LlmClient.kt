package com.jarvis.assistant.ai

import com.jarvis.assistant.security.SecurePrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class LlmClient(private val prefs: SecurePrefsManager) {

    data class AgentDecision(
        val reply: String,
        val action: String,
        val target: String
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun decideAction(
        userCommand: String,
        screenContent: String,
        notifications: String
    ): AgentDecision = withContext(Dispatchers.IO) {
        if (prefs.isKillSwitchEnabled()) {
            return@withContext AgentDecision("Kill-Switch চালু আছে। সব এআই কাজ বন্ধ।", "NONE", "")
        }

        val apiKey = prefs.getApiKey()
        if (apiKey.isBlank()) {
            return@withContext AgentDecision("Settings থেকে আগে API Key সেট করুন।", "NONE", "")
        }

        val systemPrompt = """
            You are Jarvis, an Android device assistant. Respond strictly in JSON format:
            {"reply": "natural response in user's language", "action": "ACTION_TYPE", "target": "TARGET_VALUE"}
            Allowed ACTION_TYPE values:
            - NONE (just reply)
            - OPEN_APP (target = Android package name, e.g. com.whatsapp)
            - READ_FILE (target = full file path, e.g. /storage/emulated/0/Download/note.txt)
            - TAP (target = "x,y" coordinates)
            - TYPE_TEXT (target = text to type)
            - BACK (target = "")
            - HOME (target = "")
            Never access apps or files unless explicitly requested by the user.
        """.trimIndent()

        val userPrompt = """
            User Command: $userCommand
            Screen Content: $screenContent
            Recent Notifications: $notifications
        """.trimIndent()

        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(JSONObject().put("role", "user").put("content", userPrompt))
        }

        val payload = JSONObject().apply {
            put("model", prefs.getModelName())
            put("messages", messages)
            put("temperature", 0.2)
        }

        val request = Request.Builder()
            .url(prefs.getBaseUrl())
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    return@withContext AgentDecision("API Error (${response.code}):$body", "NONE", "")
                }
                val root = JSONObject(body)
                val content = root.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                    .trim()
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()

                val parsed = JSONObject(content)
                AgentDecision(
                    reply = parsed.optString("reply", "Done."),
                    action = parsed.optString("action", "NONE"),
                    target = parsed.optString("target", "")
                )
            }
        } catch (e: Exception) {
            AgentDecision("Error: ${e.localizedMessage}", "NONE", "")
        }
    }
}