package com.modelping.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.modelping.app.data.ApiClient
import com.modelping.app.data.PingUiState
import com.modelping.app.data.Provider
import com.modelping.app.data.ProviderStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainViewModel(private val store: ProviderStore) : ViewModel() {
    private val api = ApiClient()
    private val providers: List<Provider> get() = state.value.providers
    private val _state = MutableStateFlow(PingUiState())
    val state: StateFlow<PingUiState> = _state.asStateFlow()
    private var timer: Job? = null
    private var runJob: Job? = null

    init {
        val saved = store.load()
        _state.value = PingUiState(providers = saved, selectedId = saved.firstOrNull()?.id)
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
        timer = viewModelScope.launch {
            probe()
            while (true) {
                delay(INTERVAL_MS)
                probe()
            }
        }
    }

    private fun probe() {
        if (runJob?.isActive == true) return
        val targets = providers.filter { it.enabled && it.baseUrl.isNotBlank() && it.apiKey.isNotBlank() }
        if (targets.isEmpty()) {
            _state.update { it.copy(message = "Добавьте base URL и API key хотя бы одному провайдеру", running = false, nextRunAt = null) }
            return
        }
        runJob = viewModelScope.launch {
            _state.update { it.copy(running = true, completed = 0, total = 0, message = null, nextRunAt = null) }
            val reports = targets.map { provider ->
                api.probe(
                    provider,
                    onModelsFound = { count -> _state.update { it.copy(total = it.total + count) } },
                    onModelFinished = { _state.update { it.copy(completed = it.completed + 1) } },
                )
            }.associateBy { it.providerId }
            _state.update {
                it.copy(
                    reports = it.reports + reports,
                    running = false,
                    lastRunAt = System.currentTimeMillis(),
                    nextRunAt = System.currentTimeMillis() + INTERVAL_MS,
                    completed = 0,
                    total = 0,
                )
            }
        }.also { job -> job.invokeOnCompletion { runJob = null } }
    }

    fun newId(): String = store.newId()

    fun select(id: String) = _state.update { it.copy(selectedId = id) }

    fun saveProvider(provider: Provider) {
        val clean = provider.copy(name = provider.name.trim(), baseUrl = provider.baseUrl.trim(), apiKey = provider.apiKey.trim())
        val next = if (providers.any { it.id == clean.id }) providers.map { if (it.id == clean.id) clean else it } else providers + clean
        store.save(next)
        _state.update { it.copy(providers = next, selectedId = clean.id, message = null) }
        if (clean.enabled && clean.apiKey.isNotBlank()) refresh()
    }

    fun deleteProvider(id: String) {
        val next = providers.filterNot { it.id == id }
        store.save(next)
        _state.update { it.copy(providers = next, selectedId = next.firstOrNull()?.id, reports = it.reports - id) }
    }

    fun toggleProvider(id: String) {
        val next = providers.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        store.save(next)
        _state.update { it.copy(providers = next) }
    }

    override fun onCleared() {
        timer?.cancel()
        runJob?.cancel()
        super.onCleared()
    }

    companion object {
        const val INTERVAL_MS = 5 * 60 * 1000L

        fun factory(store: ProviderStore): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(store) as T
        }
    }
}
