package com.modelping.app.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// =========================== Модели данных ===========================

data class Provider(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val baseUrl: String,
    val apiKey: String = "",
    val enabled: Boolean = true,
    val customModels: String = "",
    val models: List<String> = emptyList()
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("baseUrl", baseUrl)
        put("apiKey", apiKey); put("enabled", enabled); put("customModels", customModels)
        put("models", JSONArray().apply { models.forEach { put(it) } })
    }
    companion object {
        fun fromJson(o: JSONObject) = Provider(
            id = o.optString("id", UUID.randomUUID().toString()),
            name = o.optString("name"),
            baseUrl = o.optString("baseUrl"),
            apiKey = o.optString("apiKey"),
            enabled = o.optBoolean("enabled", true),
            customModels = o.optString("customModels"),
            models = o.optJSONArray("models")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { m -> m.isNotBlank() } } } ?: emptyList()
        )
    }
}

data class FetchResult(val models: List<String> = emptyList(), val error: String? = null)

data class ModelInfo(
    val id: String,
    val providerId: String,
    val providerName: String,
    val isFavorite: Boolean = false,
    val lastResult: ProbeResult? = null
)

data class ProbeResult(
    val modelId: String,
    val providerId: String,
    val providerName: String,
    val status: String, // OK, WARN, FAIL
    val ttftMs: Long?,
    val tokPerSec: Double?,
    val totalTokens: Int?,
    val markersFound: Int,
    val error: String?,
    val timestamp: Long,
    val fatal: Boolean = false
)

data class AppSettings(
    val intervalMinutes: Int = 30,
    val autoProbe: Boolean = true,
    val stressTokens: Int = 5000,
    val testTimeoutSec: Int = 600,
    val pauseSecBetweenModels: Int = 2,
    val maxTokensCap: Int = 8192
)

// =========================== ProbeEngine ===========================

class ProbeEngine {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val state = MutableStateFlow(AppState())

    data class AppState(
        val isProbing: Boolean = false,
        val probingModel: String? = null,
        val completed: Int = 0,
        val total: Int = 0,
        val logs: List<String> = emptyList()
    )

    private fun log(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val line = "[$time] $msg"
        state.update { it.copy(logs = (it.logs + line).takeLast(200)) }
        android.util.Log.d("ProbeEngine", msg)
    }

    suspend fun probeModel(
        provider: Provider,
        modelId: String,
        settings: AppSettings
    ): ProbeResult {
        val test = StressTest.create(settings.stressTokens)
        val reqJson = JSONObject().apply {
            put("model", modelId)
            put("messages", JSONArray().apply {
                put(JSONObject().apply { put("role", "user"); put("content", test.prompt) })
            })
            put("max_tokens", minOf(settings.maxTokensCap, settings.stressTokens + 100))
            put("temperature", 0.7)
            put("stream", true)
            put("stream_options", JSONObject().apply { put("include_usage", true) })
        }
        val url = provider.baseUrl.trimEnd('/') + "/chat/completions"
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${provider.apiKey}")
            .post(reqJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val startTime = System.nanoTime()
        return withContext(Dispatchers.IO) {
            val call = client.newCall(request)
            call.timeout().timeout(settings.testTimeoutSec * 1000L, TimeUnit.MILLISECONDS)
            try {
                val response = call.execute()
                if (!response.isSuccessful) {
                    val errBody = response.body?.string()?.take(300) ?: ""
                    response.close()
                    return@withContext ProbeResult(
                        modelId, provider.id, provider.name, "FAIL",
                        null, null, null, 0,
                        "HTTP ${response.code}: ${errBody.ifBlank { response.message }}",
                        System.currentTimeMillis(),
                        fatal = response.code in setOf(401, 402, 403, 429),
                    )
                }
                val respBody = response.body ?: run {
                    response.close()
                    return@withContext ProbeResult(modelId, provider.id, provider.name, "FAIL", null, null, null, 0, "Пустое тело ответа", System.currentTimeMillis())
                }
                val reader = BufferedReader(InputStreamReader(respBody.byteStream()))
                val sb = StringBuilder()
                var rawAll = ""
                var firstTokenTime: Long? = null
                var lastTokenTime: Long? = null
                var tokenCount = 0
                var usageTokens: Int? = null
                var finishReason: String? = null

                var line: String?
                var sawSse = false
                while (reader.readLine().also { line = it } != null) {
                    val l = line!!
                    rawAll = (if (rawAll.isBlank()) "" else rawAll) + l
                    if (!l.startsWith("data:")) continue
                    val data = l.substring(5).trim()
                    sawSse = true
                    if (data == "[DONE]") break
                    try {
                        val json = JSONObject(data)
                        json.optJSONObject("usage")?.let { u ->
                            usageTokens = u.optInt("completion_tokens", 0).takeIf { it > 0 }
                        }
                        val choices = json.optJSONArray("choices") ?: continue
                        if (choices.length() == 0) continue
                        val choice = choices.getJSONObject(0)
                        choice.optString("finish_reason").takeIf { it != "null" && it.isNotEmpty() }?.let { finishReason = it }
                        val content = choice.optJSONObject("delta")?.optString("content")
                            ?: choice.optJSONObject("message")?.optString("content") ?: ""
                        if (content.isNotEmpty()) {
                            val now = System.nanoTime()
                            if (firstTokenTime == null) firstTokenTime = now
                            lastTokenTime = now
                            tokenCount++
                            sb.append(content)
                        }
                    } catch (_: Exception) {}
                }
                response.close()

                if (!sawSse && sb.isEmpty() && rawAll.isNotBlank()) {
                    // Провайдер проигнорировал stream и вернул обычный JSON
                    try {
                        val json = JSONObject(rawAll)
                        json.optJSONObject("usage")?.let { u -> usageTokens = u.optInt("completion_tokens", 0).takeIf { it > 0 } }
                        val choices = json.optJSONArray("choices")
                        if (choices != null && choices.length() > 0) {
                            val c = choices.getJSONObject(0)
                            c.optString("finish_reason").takeIf { it.isNotEmpty() && it != "null" }?.let { finishReason = it }
                            sb.append(c.optJSONObject("message")?.optString("content") ?: "")
                        }
                    } catch (_: Exception) {}
                }

                val text = sb.toString()
                val totalTimeMs = (System.nanoTime() - startTime) / 1_000_000
                val ttftMs = firstTokenTime?.let { (it - startTime) / 1_000_000L }
                val actualTokens = usageTokens ?: estimateTokens(text)
                val genTimeMs = if (firstTokenTime != null && lastTokenTime != null)
                    (lastTokenTime!! - firstTokenTime!!) / 1_000_000L else 0L
                val tokPerSec = if (genTimeMs > 100 && actualTokens > 0)
                    (actualTokens * 1000.0 / genTimeMs) else null

                val check = test.check(text, actualTokens, finishReason)
                val status = when {
                    check.markersOk && check.finished -> "OK"
                    check.tokensOk -> "WARN"
                    else -> "FAIL"
                }
                val error = when {
                    !check.markersOk -> "MARKERS_MISSING (${check.found}/3)"
                    !check.finished -> "NOT_FINISHED ($finishReason)"
                    check.tokensOk && !check.finished -> "TRUNCATED ~$actualTokens"
                    else -> null
                }
                ProbeResult(
                    modelId, provider.id, provider.name, status,
                    ttftMs?.coerceAtLeast(0), tokPerSec, actualTokens,
                    check.found, error, System.currentTimeMillis()
                )
            } catch (e: Exception) {
                call.cancel()
                ProbeResult(
                    modelId, provider.id, provider.name, "FAIL",
                    null, null, null, 0, e.message?.take(200) ?: "NETWORK_ERROR",
                    System.currentTimeMillis(),
                    fatal = e is java.net.UnknownHostException && false,
                )
            }
        }
    }

    suspend fun probeAll(
        providers: List<Provider>,
        favorites: Set<String>, // "providerId::modelId"
        settings: AppSettings,
        onResult: (ProbeResult) -> Unit,
        onProgress: (done: Int, total: Int, current: String?) -> Unit = { _, _, _ -> },
    ) {
        val targets = mutableListOf<Pair<Provider, String>>()
        for (p in providers.filter { it.enabled && it.apiKey.isNotBlank() }) {
            val favModels = favorites.filter { it.startsWith("${p.id}::") }
                .map { it.substringAfter("::") }
            for (m in favModels.distinct()) targets.add(p to m)
        }
        state.update { it.copy(isProbing = true, completed = 0, total = targets.size) }
        log("Начинаем прозвон: ${targets.size} моделей")
        var done = 0
        var skipProvider: String? = null
        for ((provider, modelId) in targets) {
            if (skipProvider == provider.id) {
                done++
                onProgress(done, targets.size, null)
                continue
            }
            val current = "$modelId @ ${provider.name}"
            state.update { it.copy(probingModel = current) }
            onProgress(done, targets.size, current)
            log("Тестируем $modelId @ ${provider.name}...")
            val result = probeModel(provider, modelId, settings)
            onResult(result)
            log("  → ${result.status} ttft=${result.ttftMs}ms tok/s=${result.tokPerSec?.let{"%.1f".format(it)}} tokens=${result.totalTokens} markers=${result.markersFound}/3 ${result.error ?: ""}")
            if (result.fatal) {
                skipProvider = provider.id
                log("  ! Останавливаю ${provider.name}: ${result.error ?: "критическая ошибка"}")
            }
            done++
            state.update { it.copy(completed = done) }
            onProgress(done, targets.size, null)
            if (done < targets.size) delay(settings.pauseSecBetweenModels * 1000L)
        }
        state.update { it.copy(isProbing = false, probingModel = null) }
        log("Прозвон завершён")
    }

    suspend fun fetchModels(provider: Provider): FetchResult = withContext(Dispatchers.IO) {
        if (provider.apiKey.isBlank()) return@withContext FetchResult(error = "API key не задан")
        val url = provider.baseUrl.trimEnd('/') + "/models"
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${provider.apiKey}")
            .build()
        try {
            val response = client.newCall(request).execute()
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                response.close()
                return@withContext FetchResult(error = "HTTP ${response.code}: ${body.take(200).ifBlank { response.message }}")
            }
            response.close()
            val parsed = try {
                when (val root = org.json.JSONTokener(body).nextValue()) {
                    is JSONArray -> root
                    is JSONObject -> root.optJSONArray("data") ?: root.optJSONArray("models") ?: JSONArray()
                    else -> JSONArray()
                }
            } catch (e: Exception) {
                return@withContext FetchResult(error = "Ошибка разбора ответа: ${e.message}")
            }
            val models = buildList {
                for (i in 0 until parsed.length()) {
                    when (val item = parsed.opt(i)) {
                        is JSONObject -> item.optString("id").takeIf { it.isNotBlank() }?.let { add(it) }
                        is String -> item.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }.distinct().sorted()
            if (models.isEmpty()) FetchResult(error = "Ответ /models пуст") else FetchResult(models)
        } catch (e: Exception) {
            FetchResult(error = e.message?.take(200) ?: "Сетевая ошибка")
        }
    }

    private fun estimateTokens(text: String): Int = (text.length / 3).coerceAtLeast(0)
}

class StressTest(val prompt: String, val markers: List<String>, val expectedTokens: Int = 5000) {
    fun check(text: String, tokens: Int, finishReason: String?): MarkerCheck {
        val found = markers.count { text.contains(it) }
        val startOk = markers.getOrNull(0)?.let { idx -> text.indexOf(idx).let { it in 0..200 } } ?: false
        val midOk = markers.getOrNull(1)?.let { idx ->
            val p = text.indexOf(idx); p > text.length / 4 && p < text.length * 3 / 4
        } ?: false
        val endOk = markers.getOrNull(2)?.let { idx ->
            val tail = if (text.length > 200) text.substring(text.length - 200) else text
            tail.contains(idx)
        } ?: false
        val finished = finishReason == "stop" || finishReason == "end_turn"
        return MarkerCheck(
            markersOk = found == 3 && startOk && midOk && endOk,
            found = found,
            tokensOk = tokens >= (expectedTokens * 0.8).toInt(),
            finished = finished
        )
    }

    data class MarkerCheck(val markersOk: Boolean, val found: Int, val tokensOk: Boolean, val finished: Boolean)

    companion object {
        fun create(stressTokens: Int): StressTest {
            val seed = (1000..9999).random()
            val start = "START-$seed"
            val mid = "MARK-$seed-OK"
            val end = "END-$seed"
            val prompt = """
СТРОГО следуй инструкциям, это автоматический тест контекста:

1. Ответ начни РОВНО с маркера «$start» (без кавычек и без пояснений до него).
2. Дальше напиши связный художественный рассказ примерно на $stressTokens токенов (5000 токенов — это около 3800 слов, пиши длинно, много абзацев, диалогов и описаний).
3. Ровно в середине рассказа (примерно после половины текста) вставь отдельным абзацем маркер «$mid».
4. Рассказ должен закончиться ровно маркером «$end» в самом конце ответа, без ничего после него.
5. Не сокращай текст, не пиши вывод/резюме в конце, не извиняйся за объём.
""".trim()
            return StressTest(prompt, listOf(start, mid, end), stressTokens)
        }
    }
}
