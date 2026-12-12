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
    var selectedProviderId by remember { mutableStateOf(state.providers.firstOrNull()?.id ?: "") }
    LaunchedEffect(state.providers) {
        if (selectedProviderId.isBlank() || state.providers.none { it.id == selectedProviderId }) {
            selectedProviderId = state.providers.firstOrNull()?.id ?: ""
        }
    }
    val provider = state.providers.find { it.id == selectedProviderId }
    LaunchedEffect(selectedProviderId) {
        val p = provider ?: return@LaunchedEffect
        if (p.models.isEmpty() && p.apiKey.isNotBlank()) vm.fetchModels(p)
    }
    val results = state.results.associateBy { "${it.providerId}::${it.modelId}" }
    var menuOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Модели", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("★ — избранное. Только избранные попадают в виджет и прозваниваются автоматически.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))

        Box {
            OutlinedButton(onClick = { menuOpen = true }, Modifier.fillMaxWidth()) { Text(provider?.name ?: "Выберите провайдера") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                state.providers.forEach { p ->
                    DropdownMenuItem(text = { Text(p.name) }, onClick = { selectedProviderId = p.id; menuOpen = false })
                }
            }
        }
        state.message?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall,
                color = if (msg.startsWith("Не удалось")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.runNow() },
                modifier = Modifier.weight(1f)
            ) { Text(if (state.probingModel != null) "Прозвон идёт…" else "Прозвонить сейчас") }
            OutlinedButton(
                onClick = { scope.launch { provider?.let { vm.fetchModels(it) } } },
                enabled = provider != null
            ) { Text("Обновить список") }
        }
        Spacer(Modifier.height(12.dp))

        val models = state.models.filter { it.providerId == selectedProviderId }
        if (models.isEmpty()) {
            Text("Нажмите «Обновить список» — модели подтянутся из /models. Либо добавьте вручную в настройках провайдера.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(models) { m ->
                    val r = results["${m.providerId}::${m.id}"]
                    val favKey = "${m.providerId}::${m.id}"
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { vm.toggleFavorite(favKey) }) {
                                Text(if (m.isFavorite) "★" else "☆", style = MaterialTheme.typography.titleLarge, color = if (m.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(m.id, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (r != null) {
                                    val color = when (r.status) { "OK" -> MaterialTheme.colorScheme.primary; "WARN" -> MaterialTheme.colorScheme.tertiary; else -> MaterialTheme.colorScheme.error }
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

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    val s = state.settings
    var interval by remember(s.intervalMinutes) { mutableIntStateOf(s.intervalMinutes) }
    var auto by remember(s.autoProbe) { mutableStateOf(s.autoProbe) }
    var tokens by remember(s.stressTokens) { mutableIntStateOf(s.stressTokens) }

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
                Button(onClick = { vm.saveSettings(s.copy(autoProbe = auto, intervalMinutes = interval, stressTokens = tokens)); vm.scheduleAuto() }, Modifier.fillMaxWidth()) { Text("Сохранить и применить") }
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
