package com.modelping.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

class Store(context: Context) {
    private val prefs: SharedPreferences = try {
        EncryptedSharedPreferences.create(
            context, "modelping",
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (_: Exception) {
        context.getSharedPreferences("modelping", Context.MODE_PRIVATE)
    }

    fun loadProviders(): List<Provider> {
        val raw = prefs.getString("providers", null) ?: run {
            val defaults = defaultProviders()
            saveProviders(defaults)
            return defaults
        }
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    add(Provider.fromJson(arr.getJSONObject(i)))
                }
            }
        } catch (_: Exception) { defaultProviders() }
    }

    fun saveProviders(list: List<Provider>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("providers", arr.toString()).apply()
    }

    fun loadFavorites(): Set<String> = prefs.getStringSet("favorites", emptySet()) ?: emptySet()
    fun saveFavorites(set: Set<String>) { prefs.edit().putStringSet("favorites", set).apply() }

    fun loadResults(): List<ProbeResult> {
        val raw = prefs.getString("results", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(ProbeResult(
                        modelId = o.optString("modelId"),
                        providerId = o.optString("providerId"),
                        providerName = o.optString("providerName"),
                        status = o.optString("status", "FAIL"),
                        ttftMs = o.optLong("ttftMs", -1).takeIf { it >= 0 },
                        tokPerSec = o.optDouble("tokPerSec", -1.0).takeIf { it >= 0 },
                        totalTokens = o.optInt("totalTokens", -1).takeIf { it >= 0 },
                        markersFound = o.optInt("markersFound", 0),
                        error = o.optString("error").ifBlank { null },
                        timestamp = o.optLong("timestamp", 0)
                    ))
                }
            }
        } catch (_: Exception) { emptyList() }
    }

    fun saveResults(list: List<ProbeResult>) {
        val arr = JSONArray()
        // Сохраняем только последние результаты по каждой модели
        val latest = list.groupBy { "${it.providerId}::${it.modelId}" }.mapNotNull { it.value.maxByOrNull { r -> r.timestamp } }
        latest.forEach { r ->
            arr.put(JSONObject().apply {
                put("modelId", r.modelId); put("providerId", r.providerId); put("providerName", r.providerName)
                put("status", r.status)
                r.ttftMs?.let { put("ttftMs", it) }
                r.tokPerSec?.let { put("tokPerSec", it) }
                r.totalTokens?.let { put("totalTokens", it) }
                put("markersFound", r.markersFound)
                r.error?.let { put("error", it) }
                put("timestamp", r.timestamp)
            })
        }
        prefs.edit().putString("results", arr.toString()).apply()
    }

    fun loadSettings(): AppSettings {
        val raw = prefs.getString("settings", null) ?: return AppSettings()
        return try {
            val o = JSONObject(raw)
            AppSettings(
                intervalMinutes = o.optInt("intervalMinutes", 30).coerceIn(15, 1440),
                autoProbe = o.optBoolean("autoProbe", true),
                stressTokens = o.optInt("stressTokens", 5000),
                testTimeoutSec = o.optInt("testTimeoutSec", 600),
                pauseSecBetweenModels = o.optInt("pauseSecBetweenModels", 2),
                maxTokensCap = o.optInt("maxTokensCap", 8192)
            )
        } catch (_: Exception) { AppSettings() }
    }

    fun saveSettings(s: AppSettings) {
        prefs.edit().putString("settings", JSONObject().apply {
            put("intervalMinutes", s.intervalMinutes)
            put("autoProbe", s.autoProbe)
            put("stressTokens", s.stressTokens)
            put("testTimeoutSec", s.testTimeoutSec)
            put("pauseSecBetweenModels", s.pauseSecBetweenModels)
            put("maxTokensCap", s.maxTokensCap)
        }.toString()).apply()
    }

    companion object {
        fun defaultProviders() = listOf(
            Provider(name = "OpenAI", baseUrl = "https://api.openai.com/v1"),
            Provider(name = "OpenRouter", baseUrl = "https://openrouter.ai/api/v1"),
            Provider(name = "Groq", baseUrl = "https://api.groq.com/openai/v1"),
            Provider(name = "Together", baseUrl = "https://api.together.xyz/v1"),
            Provider(name = "Fireworks", baseUrl = "https://api.fireworks.ai/inference/v1"),
            Provider(name = "Mistral", baseUrl = "https://api.mistral.ai/v1"),
            Provider(name = "DeepSeek", baseUrl = "https://api.deepseek.com/v1")
        )
    }
}
