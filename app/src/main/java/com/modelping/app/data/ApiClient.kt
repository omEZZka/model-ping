package com.modelping.app.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

class ApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()
        .apply {
            dispatcher.maxRequests = 4
            dispatcher.maxRequestsPerHost = 2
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
        }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
    }

    suspend fun probeModel(provider: Provider, model: String): ModelResult {
        val payload = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", PROMPT)))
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
            val choices = JSONObject(body).optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                ModelResult(model, elapsed, error = "Пустой ответ")
            } else {
                ModelResult(model, elapsed)
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (isCritical(error)) throw error
            ModelResult(model, error = friendlyError(error, provider.apiKey))
        }
    }

    suspend fun probe(
        provider: Provider,
        knownModels: List<String>,
        batchSize: Int,
        pauseMs: Long,
        offset: Int,
        onModels: (List<String>) -> Unit,
        onResult: (ModelResult) -> Unit,
    ): ProbeReport {
        var models = knownModels
        var note: String? = null
        try {
            val remote = listModels(provider)
            models = (remote + knownModels).distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (isCritical(error)) {
                return ProbeReport(
                    providerId = provider.id,
                    models = models,
                    error = stopReason(error),
                    rateLimitedUntil = System.currentTimeMillis() + cooldownFor(error),
                )
            }
            if (models.isEmpty()) return ProbeReport(provider.id, error = friendlyError(error, provider.apiKey))
            note = "Список не обновлён: ${friendlyError(error, provider.apiKey)}"
        }
        if (models.isEmpty()) return ProbeReport(provider.id, error = "Нет моделей для прозвона")

        models = models.sortedBy { it.lowercase() }
        onModels(models)
        val batch = selectBatch(models, batchSize, offset)
        val results = mutableListOf<ModelResult>()
        var consecutiveFailures = 0

        batch.forEachIndexed { index, model ->
            if (index > 0) delay(pauseMs + Random.nextLong(0, 120))
            val result = try {
                probeModel(provider, model)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                return ProbeReport(
                    providerId = provider.id,
                    models = models,
                    results = results + ModelResult(model, error = friendlyError(error, provider.apiKey)),
                    error = stopReason(error),
                    rateLimitedUntil = System.currentTimeMillis() + cooldownFor(error),
                )
            }
            results += result
            onResult(result)
            consecutiveFailures = if (result.error == null) 0 else consecutiveFailures + 1
            if (consecutiveFailures >= 3) {
                return ProbeReport(
                    providerId = provider.id,
                    models = models,
                    results = results,
                    error = "Прозвон остановлен: 3 ошибки подряд",
                    rateLimitedUntil = System.currentTimeMillis() + TWO_MINUTES,
                )
            }
        }
        return ProbeReport(provider.id, models, sortResults(results), note)
    }

    private fun request(provider: Provider, url: String): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${provider.apiKey}")
        .header("Accept", "application/json")
        .header("User-Agent", "ModelPing/1.1")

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
                            val value = json.opt("error")
                            when (value) {
                                is JSONObject -> value.optString("message")
                                is String -> value
                                else -> json.optString("message")
                            }
                        } catch (_: Exception) { "" }
                        val text = message.ifBlank { body.take(180) }.ifBlank { it.message }
                        val retryAfter = it.header("Retry-After")?.toLongOrNull()?.times(1000)
                        continuation.resumeWith(Result.failure(HttpException(it.code, "HTTP ${it.code}: $text", retryAfter)))
                    } else if (continuation.isActive) {
                        continuation.resume(body)
                    }
                }
            }
        })
    }

    private fun isCritical(error: Throwable): Boolean {
        if (error !is HttpException) return false
        if (error.code in setOf(401, 403, 402, 429)) return true
        val text = error.message.orEmpty()
        return listOf("rate limit", "too many requests", "quota", "лимит").any { text.contains(it, ignoreCase = true) }
    }

    private fun stopReason(error: Throwable): String = when {
        error is HttpException && error.code == 401 -> "Ключ отклонён (HTTP 401). Прозвон остановлен"
        error is HttpException && error.code == 403 -> "Доступ запрещён (HTTP 403). Прозвон остановлен"
        else -> "Лимит запросов. Прозвон остановлен до окончания паузы"
    }

    private fun cooldownFor(error: Throwable): Long = when {
        error is HttpException && error.code in setOf(401, 403) -> TEN_MINUTES
        else -> (error as? HttpException)?.retryAfterMs?.coerceIn(ONE_MINUTE, TEN_MINUTES) ?: ONE_MINUTE
    }

    private companion object {
        val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
        const val PROMPT = "напиши только ответ 12+9"
        const val ONE_MINUTE = 60_000L
        const val TWO_MINUTES = 120_000L
        const val TEN_MINUTES = 600_000L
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
