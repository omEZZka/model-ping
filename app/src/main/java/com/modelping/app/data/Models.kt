package com.modelping.app.data

data class Provider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String = "",
    val enabled: Boolean = true,
    val customModels: List<String> = emptyList(),
)

data class ModelResult(
    val model: String,
    val latencyMs: Long? = null,
    val error: String? = null,
)

data class ProbeReport(
    val providerId: String,
    val models: List<String> = emptyList(),
    val results: List<ModelResult> = emptyList(),
    val error: String? = null,
    val rateLimitedUntil: Long? = null,
    val lastRunAt: Long? = null,
)

data class PingUiState(
    val providers: List<Provider> = emptyList(),
    val selectedId: String? = null,
    val reports: Map<String, ProbeReport> = emptyMap(),
    val running: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val lastRunAt: Long? = null,
    val nextRunAt: Long? = null,
    val message: String? = null,
)

class HttpException(
    val code: Int,
    message: String,
    val retryAfterMs: Long? = null,
) : java.io.IOException(message)

fun defaultProviders(): List<Provider> = listOf(
    Provider("openai", "OpenAI", "https://api.openai.com/v1"),
    Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1"),
    Provider("groq", "Groq", "https://api.groq.com/openai/v1"),
    Provider("together", "Together AI", "https://api.together.xyz/v1"),
    Provider("fireworks", "Fireworks AI", "https://api.fireworks.ai/inference/v1"),
    Provider("mistral", "Mistral AI", "https://api.mistral.ai/v1"),
    Provider("deepseek", "DeepSeek", "https://api.deepseek.com/v1"),
)

fun sortResults(results: List<ModelResult>): List<ModelResult> = results.sortedWith(
    compareBy<ModelResult> { it.latencyMs == null }
        .thenBy { it.latencyMs ?: Long.MAX_VALUE }
        .thenBy { it.model.lowercase() },
)

fun selectBatch(models: List<String>, max: Int, offset: Int): List<String> {
    if (models.isEmpty() || max <= 0) return emptyList()
    if (models.size <= max) return models
    val start = ((offset * max % models.size) + models.size) % models.size
    return List(max.coerceAtMost(models.size)) { models[(start + it) % models.size] }
}

fun endpoint(baseUrl: String, path: String): String =
    baseUrl.trim().trimEnd('/') + "/" + path.trimStart('/')
