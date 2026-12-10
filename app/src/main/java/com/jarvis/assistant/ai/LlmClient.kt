package com.jarvis.assistant.ai

import com.jarvis.assistant.security.SecurePrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class JarvisDecision(
    val reply: String,
    val action: String = "NONE",
    val target: String = ""
)

class LlmClient(private val prefs: SecurePrefsManager) {

    companion object {
        fun detectEndpoint(apiKey: String): Pair<String, String> {
            val key = apiKey.trim()
            return when {
                key.startsWith("gsk_") -> "Groq" to "https://api.groq.com/openai/v1/chat/completions"
                key.startsWith("AIza") -> "Google Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
                key.startsWith("github_pat_") || key.startsWith("ghp_") -> "GitHub Models" to "https://models.inference.ai.azure.com/chat/completions"
                key.startsWith("xai-") -> "xAI Grok" to "https://api.x.ai/v1/chat/completions"
                key.startsWith("sk-or-") -> "OpenRouter" to "https://openrouter.ai/api/v1/chat/completions"
                else -> "OpenAI" to "https://api.openai.com/v1/chat/completions"
            }
        }
    }

    suspend fun decideAction(
        userCommand: String,
        screenContext: String,
        recentNotifications: String
    ): JarvisDecision = withContext(Dispatchers.IO) {
        val entries = prefs.getApiEntries()
        if (entries.isEmpty()) {
            return@withContext JarvisDecision("Settings থেকে অন্তত একটি API Key ও Model Name যোগ করুন।")
        }

        val systemPrompt = """
            তুমি Jarvis, একটি স্মার্ট বাংলা ভয়েস ও অটোমেশন অ্যাসিস্ট্যান্ট। সবসময় সংক্ষিপ্ত, স্পষ্ট ও স্বাভাবিক বাংলায় উত্তর দেবে।
            শুধুমাত্র নিচের JSON ফরম্যাটে উত্তর দাও (বাইরে কোনো লেখা রাখবে না):
            {"reply": "তোমার বাংলা উত্তর", "action": "NONE | OPEN_APP | READ_FILE | TAP | TYPE_TEXT | BACK | HOME", "target": ""}
            
            বর্তমান ফোনের স্ক্রিনের লেখা:
            ${screenContext.take(1500)}
            
            সাম্প্রতিক নোটিফিকেশনসমূহ:
            ${recentNotifications.take(1000)}
        """.trimIndent()

        var lastError = "Unknown Error"

        for ((index, entry) in entries.withIndex()) {
            val (providerName, endpointUrl) = detectEndpoint(entry.apiKey)
            try {
                val url = URL(endpointUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 25000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer ${entry.apiKey}")
                }

                val payload = JSONObject().apply {
                    put("model", entry.modelName)
                    put("temperature", 0.5)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", userCommand)
                        })
                    })
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val responseBody = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }

                if (code in 200..299) {
                    val root = JSONObject(responseBody)
                    val content = root.getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                        .trim()

                    return@withContext parseJarvisJson(content)
                } else {
                    lastError = "API #${index + 1} ($providerName -${entry.modelName}) Error $code:$responseBody"
                }
            } catch (e: Exception) {
                lastError = "API #${index + 1} ($providerName) Failed:${e.message}"
            }
        }

        JarvisDecision("সবগুলো API চেষ্টা করা হয়েছে কিন্তু কাজ করেনি।\n$lastError")
    }

    private fun parseJarvisJson(raw: String): JarvisDecision {
        return try {
            val clean = raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val start = clean.indexOf('{')
            val end = clean.lastIndexOf('}')
            if (start != -1 && end != -1 && end > start) {
                val obj = JSONObject(clean.substring(start, end + 1))
                JarvisDecision(
                    reply = obj.optString("reply", clean),
                    action = obj.optString("action", "NONE"),
                    target = obj.optString("target", "")
                )
            } else {
                JarvisDecision(clean)
            }
        } catch (_: Exception) {
            JarvisDecision(raw)
        }
    }
}
