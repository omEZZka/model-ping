package com.modelping.app

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.modelping.app.data.*
import com.modelping.app.work.Scheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppState(
    val message: String? = null,
    val providers: List<Provider> = emptyList(),
    val results: List<ProbeResult> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val settings: AppSettings = AppSettings(),
    val models: List<ModelInfo> = emptyList(),
    val engineLogs: List<String> = emptyList(),
    val isProbing: Boolean = false,
    val probingModel: String? = null,
    val probeDone: Int = 0,
    val probeTotal: Int = 0,
)

class MainViewModel(private val context: Context, private val engine: ProbeEngine) : ViewModel() {
    private val store = Store(context)
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    init {
        refresh()
        scheduleAuto()
        viewModelScope.launch {
            engine.state.collect { s ->
                _state.update {
                    it.copy(isProbing = s.isProbing, probingModel = s.probingModel, engineLogs = s.logs)
                }
            }
        }
        // Прогресс прозвона из WorkManager
        viewModelScope.launch {
            androidx.work.WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(Scheduler.UNIQUE_PROBE)
                .collect { infos -> applyWorkInfo(infos) }
        }
        viewModelScope.launch {
            androidx.work.WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(Scheduler.UNIQUE_AUTO)
                .collect { infos -> applyWorkInfo(infos) }
        }
        // Живое обновление результатов, пока воркер работает в фоне
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(4000)
                refresh()
            }
        }
    }

    private fun refresh() {
        val providers = store.loadProviders()
        val favorites = store.loadFavorites()
        val results = store.loadResults()
        val models = buildModelList(providers, favorites, results)
        _state.update {
            it.copy(
                providers = providers,
                results = results,
                favorites = favorites,
                settings = store.loadSettings(),
                models = models,
            )
        }
    }

    private fun buildModelList(
        providers: List<Provider>,
        favorites: Set<String>,
        results: List<ProbeResult>
    ): List<ModelInfo> {
        val known = results.associateBy { "${it.providerId}::${it.modelId}" }
        return providers.flatMap { p ->
            val measured = known.values.filter { it.providerId == p.id }.map { it.modelId }
            val custom = p.customModels.split(",").map { it.trim() }.filter { it.isNotBlank() }
            (p.models + measured + custom).distinct().map { modelId ->
                val key = "${p.id}::$modelId"
                ModelInfo(modelId, p.id, p.name, key in favorites, known[key])
            }
        }
    }

    fun saveProvider(p: Provider) {
        val list = store.loadProviders().filterNot { it.id == p.id } + p
        store.saveProviders(list)
        refresh()
        viewModelScope.launch { fetchModels(p) }
    }

    fun deleteProvider(id: String) {
        store.saveProviders(store.loadProviders().filterNot { it.id == id })
        store.saveFavorites(store.loadFavorites().filterNot { it.startsWith("$id::") }.toSet())
        refresh()
    }

    fun toggleProvider(id: String) {
        val list = store.loadProviders().map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        store.saveProviders(list)
        refresh()
    }

    fun toggleFavorite(key: String) {
        val fav = store.loadFavorites()
        store.saveFavorites(if (key in fav) fav - key else fav + key)
        refresh()
    }

    fun fetchModels(p: Provider) {
        viewModelScope.launch {
            _state.update { it.copy(message = "Загружаю /models с ${p.name}…") }
            val res = engine.fetchModels(p)
            val err = res.error
            if (err != null) {
                _state.update { it.copy(message = "Не удалось получить модели: $err") }
            } else {
                store.saveProviders(store.loadProviders().map { if (it.id == p.id) it.copy(models = res.models) else it })
                _state.update { it.copy(message = "Загружено моделей: ${res.models.size}") }
                refresh()
            }
        }
    }

    fun runNow() {
        val s = store.loadSettings()
        Scheduler.runNow(context, s.intervalMinutes, s.autoProbe)
        _state.update { it.copy(probingModel = "запуск…") }
    }

    fun stopProbe() {
        Scheduler.cancelAll(context)
        _state.update { it.copy(probingModel = null, isProbing = false) }
    }

    private fun applyWorkInfo(infos: List<androidx.work.WorkInfo>) {
        val running = infos.firstOrNull { it.state == androidx.work.WorkInfo.State.RUNNING }
            ?: infos.firstOrNull { it.state == androidx.work.WorkInfo.State.ENQUEUED }
        if (running == null) {
            _state.update { it.copy(isProbing = false, probingModel = null) }
            return
        }
        val progress = running.progress
        val current = progress.getString("current")?.takeIf { it.isNotBlank() }
        _state.update {
            it.copy(
                isProbing = running.state == androidx.work.WorkInfo.State.RUNNING,
                probingModel = current,
                probeDone = progress.getInt("done", 0),
                probeTotal = progress.getInt("total", 0),
            )
        }
    }

    fun saveSettings(s: AppSettings) {
        store.saveSettings(s)
        refresh()
    }

    fun scheduleAuto() {
        val s = store.loadSettings()
        Scheduler.scheduleAuto(context, s.intervalMinutes, s.autoProbe)
    }

    class Factory(private val ctx: Context, private val engine: ProbeEngine) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(c: Class<T>) = MainViewModel(ctx.applicationContext, engine) as T
    }
}
