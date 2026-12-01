package com.modelping.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.modelping.app.data.ApiClient
import com.modelping.app.data.ModelResult
import com.modelping.app.data.PingUiState
import com.modelping.app.data.ProbeReport
import com.modelping.app.data.Provider
import com.modelping.app.data.ProviderStore
import com.modelping.app.data.selectBatch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

class MainViewModel(private val store: ProviderStore) : ViewModel() {
    private val api = ApiClient()
    private val providers: List<Provider> get() = state.value.providers
    private val reports: Map<String, ProbeReport> get() = state.value.reports
    private val _state = MutableStateFlow(PingUiState())
    val state: StateFlow<PingUiState> = _state.asStateFlow()
    private var timer: Job? = null
    private var runJob: Job? = null
    private var runCount = 0

    init {
        val savedProviders = store.loadProviders()
        val savedReports = store.loadReports()
        val selected = store.loadSelected()?.takeIf { id -> savedProviders.any { it.id == id } }
            ?: savedProviders.firstOrNull()?.id
        _state.value = PingUiState(
            providers = savedProviders,
            selectedId = selected,
            reports = savedReports,
            lastRunAt = savedReports.values.mapNotNull { it.lastRunAt }.maxOrNull(),
        )
    }

    fun startAutoProbe() {
        if (timer != null) return
        timer = viewModelScope.launch {
            probe()
            while (true) {
                delay(INTERVAL_MS)
                probe()
            }
        }
    }

    fun refresh() {
        if (runJob?.isActive == true) return
        timer?.cancel()
        timer = null
        startAutoProbe()
    }

    private fun probe() {
        if (runJob?.isActive == true) return
        val now = System.currentTimeMillis()
        val targets = providers.filter { provider ->
            provider.enabled && provider.baseUrl.isNotBlank() && provider.apiKey.isNotBlank() &&
                (reports[provider.id]?.rateLimitedUntil ?: 0) <= now
        }
        if (targets.isEmpty()) {
            val pausedUntil = providers.mapNotNull { reports[it.id]?.rateLimitedUntil }.filter { it > now }.minOrNull()
            _state.update {
                it.copy(
                    running = false,
                    message = if (pausedUntil != null) "Прозвон приостановлен до ${timeOf(pausedUntil)}" else "Добавьте base URL и API key хотя бы одному провайдеру",
                    nextRunAt = pausedUntil ?: (now + INTERVAL_MS),
                )
            }
            return
        }

        runJob = viewModelScope.launch {
            _state.update { it.copy(running = true, completed = 0, total = 0, message = null, nextRunAt = null) }
            val updated = reports.toMutableMap()
            for (provider in targets) {
                val existing = updated[provider.id]
                val known = (existing?.models.orEmpty() + provider.customModels)
                    .distinctBy { it.lowercase() }
                val offset = runCount
                val finished = api.probe(
                    provider = provider,
                    knownModels = known,
                    batchSize = MAX_MODELS_PER_RUN,
                    pauseMs = PAUSE_MS,
                    offset = offset,
                    onModels = { models ->
                        val count = selectBatch(models, MAX_MODELS_PER_RUN, offset).size
                        _state.update { state ->
                            val previous = state.reports[provider.id] ?: ProbeReport(provider.id)
                            state.copy(
                                total = count,
                                reports = state.reports + (provider.id to previous.copy(models = models)),
                            )
                        }
                    },
                    onResult = { result ->
                        _state.update { state ->
                            val previous = state.reports[provider.id] ?: ProbeReport(provider.id)
                            val nextResults = (previous.results.filterNot { it.model.equals(result.model, true) } + result)
                            state.copy(
                                completed = state.completed + 1,
                                reports = state.reports + (provider.id to previous.copy(results = nextResults)),
                            )
                        }
                    },
                )
                val merged = finished.copy(
                    results = if (finished.results.isEmpty()) existing?.results.orEmpty() else finished.results,
                    lastRunAt = System.currentTimeMillis(),
                )
                updated[provider.id] = merged
                _state.update { it.copy(reports = it.reports + (provider.id to merged)) }
            }
            runCount++
            store.saveReports(updated)
            val end = System.currentTimeMillis()
            _state.update {
                it.copy(running = false, lastRunAt = end, nextRunAt = end + INTERVAL_MS, completed = 0, total = 0)
            }
        }.also { job -> job.invokeOnCompletion { runJob = null } }
    }

    fun newId(): String = store.newId()

    fun select(id: String) {
        store.saveSelected(id)
        _state.update { it.copy(selectedId = id) }
    }

    fun saveProvider(provider: Provider) {
        val clean = provider.copy(
            name = provider.name.trim(),
            baseUrl = provider.baseUrl.trim(),
            apiKey = provider.apiKey.trim(),
            customModels = provider.customModels.map { it.trim() }.filter { it.isNotBlank() }.distinct(),
        )
        val next = if (providers.any { it.id == clean.id }) {
            providers.map { if (it.id == clean.id) clean else it }
        } else {
            providers + clean
        }
        store.saveProviders(next)
        _state.update { it.copy(providers = next, selectedId = clean.id, message = null) }
        if (clean.enabled && clean.apiKey.isNotBlank()) refresh()
    }

    fun deleteProvider(id: String) {
        val next = providers.filterNot { it.id == id }
        store.saveProviders(next)
        val nextReports = reports - id
        store.saveReports(nextReports)
        _state.update {
            it.copy(
                providers = next,
                selectedId = next.firstOrNull()?.id,
                reports = nextReports,
            )
        }
    }

    fun toggleProvider(id: String) {
        val next = providers.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        store.saveProviders(next)
        _state.update { it.copy(providers = next) }
    }

    fun clearResults(id: String) {
        val nextReports = reports - id
        store.saveReports(nextReports)
        _state.update { it.copy(reports = nextReports) }
    }

    override fun onCleared() {
        timer?.cancel()
        runJob?.cancel()
        super.onCleared()
    }

    companion object {
        const val INTERVAL_MS = 5 * 60 * 1000L
        const val MAX_MODELS_PER_RUN = 50
        const val PAUSE_MS = 350L

        fun factory(store: ProviderStore): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(store) as T
        }
    }
}

internal fun timeOf(timestamp: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(timestamp))
