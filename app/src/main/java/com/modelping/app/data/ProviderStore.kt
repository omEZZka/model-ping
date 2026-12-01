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
        // Keeps existing providers readable if the device key store was restored.
        context.getSharedPreferences("providers", Context.MODE_PRIVATE)
    }

    fun load(): List<Provider> {
        val raw = prefs.getString(KEY_PROVIDERS, null) ?: return defaultProviders()
        return try {
            val json = JSONArray(raw)
            buildList {
                for (index in 0 until json.length()) {
                    val item = json.getJSONObject(index)
                    val id = item.optString("id")
                    val name = item.optString("name").trim()
                    val baseUrl = item.optString("baseUrl").trim()
                    if (id.isNotBlank() && name.isNotBlank() && baseUrl.isNotBlank()) {
                        add(Provider(id, name, baseUrl, item.optString("apiKey"), item.optBoolean("enabled", true)))
                    }
                }
            }
        } catch (_: Exception) {
            defaultProviders()
        }
    }

    fun save(providers: List<Provider>) {
        val json = JSONArray()
        providers.forEach { provider ->
            json.put(JSONObject().apply {
                put("id", provider.id)
                put("name", provider.name)
                put("baseUrl", provider.baseUrl)
                put("apiKey", provider.apiKey)
                put("enabled", provider.enabled)
            })
        }
        prefs.edit().putString(KEY_PROVIDERS, json.toString()).apply()
    }

    fun newId(): String = UUID.randomUUID().toString()

    private companion object {
        const val KEY_PROVIDERS = "providers_v1"
    }
}
