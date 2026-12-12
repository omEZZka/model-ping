package com.modelping.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.modelping.app.MainViewModel
import com.modelping.app.data.ModelInfo
import com.modelping.app.data.Provider
import kotlinx.coroutines.launch

@Composable
fun ProvidersScreen(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    var showDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Provider?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Провайдеры", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Button(onClick = { editing = null; showDialog = true }) { Text("+ Добавить") }
        }
        Spacer(Modifier.height(8.dp))
        Text("Для каждого укажите Base URL и API key. Модели подтягиваются автоматически.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.message?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall,
                color = if (msg.startsWith("Не удалось")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.providers) { p ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, fontWeight = FontWeight.SemiBold)
                                Text(p.baseUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (p.apiKey.isBlank()) "Ключ не задан" else "Ключ: ••••••••", style = MaterialTheme.typography.bodySmall)
                                if (p.customModels.isNotBlank()) Text("Ручные модели: ${p.customModels.split(",").size}", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = p.enabled, onCheckedChange = { vm.toggleProvider(p.id) })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { editing = p; showDialog = true }) { Text("Изменить") }
                            TextButton(onClick = { vm.deleteProvider(p.id) }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        ProviderDialog(
            initial = editing,
            onDismiss = { showDialog = false },
            onSave = { p -> vm.saveProvider(p); showDialog = false }
        )
    }
}

@Composable
private fun ProviderDialog(initial: Provider?, onDismiss: () -> Unit, onSave: (Provider) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember { mutableStateOf(initial?.baseUrl ?: "") }
    var apiKey by remember { mutableStateOf(initial?.apiKey ?: "") }
    var customModels by remember { mutableStateOf(initial?.customModels ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый провайдер" else "Провайдер") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("Base URL") }, placeholder = { Text("https://api.example.com/v1") }, singleLine = true)
                OutlinedTextField(apiKey, { apiKey = it }, label = { Text("API key") }, singleLine = true)
                OutlinedTextField(customModels, { customModels = it }, label = { Text("Модели вручную (через запятую)") }, minLines = 2)
                Text("Если /models недоступен — укажите ID моделей вручную (например: gpt-4o-mini, claude-sonnet-4).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave((initial ?: Provider(name = "", baseUrl = "")).copy(name = name.trim(), baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), customModels = customModels.trim()))
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
fun ModelsScreen(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    var selectedProviderId by remember { mutableStateOf(ALL_PROVIDERS) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(ModelSort.NAME) }
    var menuOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }

    val provider = state.providers.find { it.id == selectedProviderId }
    LaunchedEffect(selectedProviderId) {
        val p = provider ?: return@LaunchedEffect
        if (p.models.isEmpty() && p.apiKey.isNotBlank()) vm.fetchModels(p)
    }

    val filtered = state.models
        .filter { selectedProviderId == ALL_PROVIDERS || it.providerId == selectedProviderId }
        .filter { query.isBlank() || it.id.contains(query, true) || it.providerName.contains(query, true) }
    val models = when (sort) {
        ModelSort.NAME -> filtered.sortedBy { it.id.lowercase() }
        ModelSort.PROVIDER -> filtered.sortedWith(compareBy({ it.providerName.lowercase() }, { it.id.lowercase() }))
        ModelSort.TTFT -> filtered.sortedWith(compareBy({ it.lastResult?.ttftMs == null }, { it.lastResult?.ttftMs ?: Long.MAX_VALUE }))
        ModelSort.SPEED -> filtered.sortedByDescending { it.lastResult?.tokPerSec ?: -1.0 }
        ModelSort.STATUS -> filtered.sortedWith(compareBy({ statusRank(it.lastResult?.status) }, { it.id.lowercase() }))
        ModelSort.FAVORITE -> filtered.sortedWith(compareByDescending<ModelInfo> { it.isFavorite }.thenBy { it.id.lowercase() })
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Модели", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("★ — избранное. Только избранные попадают в виджет и прозваниваются автоматически.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Поиск по модели или провайдеру") },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("×") }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { menuOpen = true }, Modifier.fillMaxWidth()) {
                    Text(provider?.name ?: "Все провайдеры", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Все провайдеры") }, onClick = { selectedProviderId = ALL_PROVIDERS; menuOpen = false })
                    state.providers.forEach { p ->
                        DropdownMenuItem(text = { Text(p.name) }, onClick = { selectedProviderId = p.id; menuOpen = false })
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { sortOpen = true }, Modifier.fillMaxWidth()) {
                    Text(sort.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    ModelSort.entries.forEach { mode ->
                        DropdownMenuItem(text = { Text(mode.label) }, onClick = { sort = mode; sortOpen = false })
                    }
                }
            }
        }

        state.message?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall,
                color = if (msg.startsWith("Не удалось")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.isProbing || state.probingModel != null) {
                Button(onClick = { vm.stopProbe() }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text("Остановить прозвон")
                }
            } else {
                Button(onClick = { vm.runNow() }, modifier = Modifier.weight(1f)) {
                    Text("Прозвонить сейчас")
                }
            }
            OutlinedButton(
                onClick = { scope.launch { provider?.let { vm.fetchModels(it) } } },
                enabled = provider != null
            ) { Text("Обновить") }
        }
        if (state.probingModel != null) {
            Text(
                "Прозвон: ${state.probingModel}${if (state.probeTotal > 0) " (${state.probeDone}/${state.probeTotal})" else ""}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("Показано ${models.size} · избранных ${state.favorites.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (models.isEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                if (query.isNotBlank()) "Ничего не найдено по запросу «$query»"
                else "Список пуст. Выберите провайдера и нажмите «Обновить» — модели подтянутся из /models. Можно добавить вручную в настройках провайдера.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                items(models, key = { "${it.providerId}::${it.id}" }) { m ->
                    val r = m.lastResult
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { vm.toggleFavorite("${m.providerId}::${m.id}") }) {
                                Text(if (m.isFavorite) "★" else "☆", style = MaterialTheme.typography.titleLarge,
                                    color = if (m.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(m.id, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Провайдер: ${m.providerName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (r != null) {
                                    val color = when (r.status) {
                                        "OK" -> MaterialTheme.colorScheme.primary
                                        "WARN" -> MaterialTheme.colorScheme.tertiary
                                        else -> MaterialTheme.colorScheme.error
                                    }
                                    Text(
                                        "${r.status} · TTFT ${r.ttftMs?.toString() ?: "—"} мс · ${r.tokPerSec?.let { "%.1f tok/s".format(it) } ?: "—"} · ${r.totalTokens ?: "—"} ток · маркеры ${r.markersFound}/3${r.error?.let { " · $it" } ?: ""}",
                                        style = MaterialTheme.typography.bodySmall, color = color
                                    )
                                } else {
                                    Text("ещё не тестировалась", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val ALL_PROVIDERS = "__all__"

private enum class ModelSort(val label: String) {
    NAME("Сортировка: имя"),
    PROVIDER("Сортировка: провайдер"),
    TTFT("Сортировка: TTFT"),
    SPEED("Сортировка: tok/s"),
    STATUS("Сортировка: статус"),
    FAVORITE("Сортировка: избранные"),
}

private fun statusRank(status: String?): Int = when (status) {
    "OK" -> 0
    "WARN" -> 1
    "FAIL" -> 2
    null -> 3
    else -> 4
}

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    val s = state.settings
    var interval by remember(s.intervalMinutes) { mutableIntStateOf(s.intervalMinutes) }
    var auto by remember(s.autoProbe) { mutableStateOf(s.autoProbe) }
    var tokens by remember(s.stressTokens) { mutableIntStateOf(s.stressTokens) }
    var timeout by remember(s.testTimeoutSec) { mutableIntStateOf(s.testTimeoutSec) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Настройки", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Автопрозвон по таймеру", fontWeight = FontWeight.Medium)
                    Switch(checked = auto, onCheckedChange = { auto = it; vm.saveSettings(s.copy(autoProbe = it, intervalMinutes = interval)) })
                }
                Text("Интервал: $interval мин (15–1440)", style = MaterialTheme.typography.bodySmall)
                Slider(value = interval.toFloat(), onValueChange = { interval = it.toInt() }, valueRange = 15f..1440f, steps = 20)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 60, 180, 360, 720, 1440).forEach { v ->
                        FilterChip(selected = interval == v, onClick = { interval = v }, label = { Text("$v") })
                    }
                }
                HorizontalDivider()
                Text("Тест: ~$tokens токенов, маркеры START/MID/END", style = MaterialTheme.typography.bodySmall)
                Slider(value = tokens.toFloat(), onValueChange = { tokens = it.toInt().coerceIn(1000, 16000) }, valueRange = 1000f..16000f, steps = 30)
                Text("Таймаут на модель: $timeout с", style = MaterialTheme.typography.bodySmall)
                Slider(value = timeout.toFloat(), onValueChange = { timeout = it.toInt() }, valueRange = 60f..1800f, steps = 57)
                Button(onClick = { vm.saveSettings(s.copy(autoProbe = auto, intervalMinutes = interval, stressTokens = tokens, testTimeoutSec = timeout)); vm.scheduleAuto() }, Modifier.fillMaxWidth()) { Text("Сохранить и применить") }
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Виджет", fontWeight = FontWeight.Medium)
                Text("Добавьте виджет ModelPing на рабочий стол — там только избранные модели в формате: Модель | Провайдер : TTFT | tok/s.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Логи прозвона", fontWeight = FontWeight.Medium)
                val logs = state.engineLogs
                if (logs.isEmpty()) Text("Логов пока нет", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else logs.takeLast(15).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
