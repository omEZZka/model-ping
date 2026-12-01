package com.modelping.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class ApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()
        .apply {
            dispatcher.maxRequests = 16
            dispatcher.maxRequestsPerHost = 8
        }

    suspend fun listModels(provider: Provider): List<String> = withContext(Dispatchers.IO) {
        val request = request(provider, endpoint(provider.baseUrl, "models")).get().build()
        val body = execute(request)
        val data = JSONObject(body).optJSONArray("data")
            ?: throw IOException("Ответ /models не содержит массив data")
        buildList {
            for (index in 0 until data.length()) {
                val id = data.optJSONObject(index)?.optString("id")?.trim().orEmpty()
                if (id.isNotEmpty()) add(id)
            }
        }.distinct().sortedBy { it.lowercase() }
    }

    suspend fun probeModel(provider: Provider, model: String): ModelResult {
        val payload = JSONObject()
            .put("model", model)
            .put("messages", org.json.JSONArray().put(JSONObject().put("role", "user").put("content", "7+12")))
            .put("max_tokens", 32)
            .put("temperature", 0)
            .put("stream", false)
            .toString()
        val request = request(provider, endpoint(provider.baseUrl, "chat/completions"))
            .post(payload.toRequestBody(JSON_TYPE))
            .build()
        val start = System.nanoTime()
        return try {
            val body = execute(request)
            val elapsed = (System.nanoTime() - start) / 1_000_000
            val json = JSONObject(body)
            val answer = json.optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content")?.trim().orEmpty()
            ModelResult(model, elapsed, answer = answer.take(160))
        } catch (error: Exception) {
            ModelResult(model, error = friendlyError(error, provider.apiKey))
        }
    }

    suspend fun probe(
        provider: Provider,
        onModelsFound: (Int) -> Unit = {},
        onModelFinished: () -> Unit = {},
    ): ProbeReport {
        return try {
            val models = listModels(provider)
            if (models.isEmpty()) return ProbeReport(provider.id, error = "Провайдер вернул пустой список моделей")
            onModelsFound(models.size)
            val results = coroutineScope {
                models.map { model ->
                    async(Dispatchers.IO) {
                        try {
                            probeModel(provider, model)
                        } finally {
                            onModelFinished()
                        }
                    }
                }.awaitAll()
            }
            ProbeReport(provider.id, sortResults(results))
        } catch (error: Exception) {
            ProbeReport(provider.id, error = friendlyError(error, provider.apiKey))
        }
    }

    private fun request(provider: Provider, url: String): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${provider.apiKey}")
        .header("Accept", "application/json")
        .header("User-Agent", "ModelPing/1.0")

    private suspend fun execute(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(error))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val body = it.body?.string().orEmpty()
                    if (!it.isSuccessful) {
                        val message = try {
                            val json = JSONObject(body)
                            val error = json.opt("error")
                            when (error) {
                                is JSONObject -> error.optString("message")
                                is String -> error
                                else -> json.optString("message")
                            }
                        } catch (_: Exception) { "" }
                        val text = message.ifBlank { body.take(180) }.ifBlank { it.message }
                        continuation.resumeWith(Result.failure(IOException("HTTP ${it.code}: $text")))
                    } else if (continuation.isActive) {
                        continuation.resume(body)
                    }
                }
            }
        })
    }

    private companion object {
        val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

internal fun friendlyError(error: Throwable, apiKey: String): String {
    val message = when (error) {
        is java.net.SocketTimeoutException -> "Таймаут запроса"
        is java.net.UnknownHostException -> "Не удалось найти сервер. Проверьте base URL"
        is javax.net.ssl.SSLException -> "Ошибка TLS. Проверьте адрес и сертификат"
        else -> error.message?.take(240) ?: "Ошибка запроса"
    }
    return if (apiKey.isNotEmpty()) message.replace(apiKey, "[ключ скрыт]") else message
}
