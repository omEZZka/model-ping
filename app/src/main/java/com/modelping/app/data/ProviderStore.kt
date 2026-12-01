package com.modelping.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class ProviderStore(context: Context) {
    private val prefs: SharedPreferences = try {
        EncryptedSharedPreferences.create(
            context,
            "providers",
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Exception) {
        context.getSharedPreferences("providers", Context.MODE_PRIVATE)
    }

    fun loadProviders(): List<Provider> {
        val raw = prefs.getString(KEY_PROVIDERS_V2, null) ?: prefs.getString(KEY_PROVIDERS_V1, null)
            ?: return defaultProviders()
        return try {
            val json = JSONArray(raw)
            buildList {
                for (index in 0 until json.length()) {
                    val item = json.getJSONObject(index)
                    val id = item.optString("id")
                    val name = item.optString("name").trim()
                    val baseUrl = item.optString("baseUrl").trim()
                    if (id.isNotBlank() && name.isNotBlank() && baseUrl.isNotBlank()) {
                        add(Provider(
                            id = id,
                            name = name,
                            baseUrl = baseUrl,
                            apiKey = item.optString("apiKey"),
                            enabled = item.optBoolean("enabled", true),
                            customModels = item.optJSONArray("customModels")?.strings().orEmpty(),
                        ))
                    }
                }
            }
        } catch (_: Exception) {
            defaultProviders()
        }
    }

    fun saveProviders(providers: List<Provider>) {
        val json = JSONArray()
        providers.forEach { provider ->
            json.put(JSONObject().apply {
                put("id", provider.id)
                put("name", provider.name)
                put("baseUrl", provider.baseUrl)
                put("apiKey", provider.apiKey)
                put("enabled", provider.enabled)
                put("customModels", JSONArray().apply { provider.customModels.forEach { model -> put(model) } })
            })
        }
        prefs.edit().putString(KEY_PROVIDERS_V2, json.toString()).apply()
    }

    fun loadReports(): Map<String, ProbeReport> {
        val raw = prefs.getString(KEY_REPORTS, null) ?: return emptyMap()
        return try {
            val json = JSONArray(raw)
            buildMap {
                for (index in 0 until json.length()) {
                    val item = json.getJSONObject(index)
                    val id = item.optString("providerId").trim()
                    if (id.isEmpty()) continue
                    val results = buildList {
                        item.optJSONArray("results")?.let { array ->
                            for (i in 0 until array.length()) {
                                val result = array.optJSONObject(i) ?: continue
                                val model = result.optString("model").trim()
                                if (model.isEmpty()) continue
                                add(ModelResult(
                                    model = model,
                                    latencyMs = result.optLong("latencyMs", -1).takeIf { it >= 0 },
                                    error = result.optString("error").ifBlank { null },
                                ))
                            }
                        }
                    }
                    put(id, ProbeReport(
                        providerId = id,
                        models = item.optJSONArray("models")?.strings().orEmpty(),
                        results = results,
                        error = item.optString("error").ifBlank { null },
                        rateLimitedUntil = item.optLong("rateLimitedUntil", 0).takeIf { it > 0 },
                        lastRunAt = item.optLong("lastRunAt", 0).takeIf { it > 0 },
                    ))
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveReports(reports: Map<String, ProbeReport>) {
        val json = JSONArray()
        reports.values.forEach { report ->
            json.put(JSONObject().apply {
                put("providerId", report.providerId)
                put("models", JSONArray().apply { report.models.forEach { model -> put(model) } })
                put("results", JSONArray().apply {
                    report.results.forEach { result ->
                        put(JSONObject().apply {
                            put("model", result.model)
                            result.latencyMs?.let { put("latencyMs", it) }
                            result.error?.let { put("error", it) }
                        })
                    }
                })
                report.error?.let { put("error", it) }
                report.rateLimitedUntil?.let { put("rateLimitedUntil", it) }
                report.lastRunAt?.let { put("lastRunAt", it) }
            })
        }
        prefs.edit().putString(KEY_REPORTS, json.toString()).apply()
    }

    fun loadSelected(): String? = prefs.getString(KEY_SELECTED, null)

    fun saveSelected(id: String) {
        prefs.edit().putString(KEY_SELECTED, id).apply()
    }

    fun newId(): String = UUID.randomUUID().toString()

    private fun JSONArray.strings(): List<String> = buildList {
        for (index in 0 until length()) {
            val value = optString(index).trim()
            if (value.isNotEmpty()) add(value)
        }
    }.distinct()

    private companion object {
        const val KEY_PROVIDERS_V1 = "providers_v1"
        const val KEY_PROVIDERS_V2 = "providers_v2"
        const val KEY_REPORTS = "reports_v1"
        const val KEY_SELECTED = "selected_v1"
    }
}
