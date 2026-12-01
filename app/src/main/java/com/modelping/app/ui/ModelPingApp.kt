package com.modelping.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.modelping.app.MainViewModel
import com.modelping.app.data.ModelResult
import com.modelping.app.data.Provider
import com.modelping.app.data.ProbeReport
import com.modelping.app.data.sortResults
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPingApp(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<Provider?>(null) }
    var deleting by remember { mutableStateOf<Provider?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ModelPing", fontWeight = FontWeight.Bold)
                        Text(
                            if (state.running) "Прозвон ${state.completed}/${state.total}"
                            else state.lastRunAt?.let { "Последний прозвон: ${timeOf(it)}" } ?: "Ожидание первого прозвона",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.typography.bodySmall.color.copy(alpha = 0.7f),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Провайдеры") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Модели") })
            }
            if (tab == 0) {
                ProvidersTab(
                    state = state,
                    onEdit = { editing = it },
                    onAdd = { editing = Provider(viewModel.newId(), "", "", "") },
                    onDelete = { deleting = it },
                    onToggle = viewModel::toggleProvider,
                )
            } else {
                ResultsTab(
                    state = state,
                    selectedId = state.selectedId,
                    onSelect = viewModel::select,
                    onRefresh = viewModel::refresh,
                )
            }
        }
    }

    editing?.let { provider ->
        ProviderDialog(provider, onSave = { viewModel.saveProvider(it); editing = null }, onClose = { editing = null })
    }
    deleting?.let { provider ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить ${provider.name}?") },
            text = { Text("Провайдер и его результаты будут удалены") },
            confirmButton = { TextButton(onClick = { viewModel.deleteProvider(provider.id); deleting = null }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun ProvidersTab(
    state: com.modelping.app.data.PingUiState,
    onEdit: (Provider) -> Unit,
    onAdd: () -> Unit,
    onDelete: (Provider) -> Unit,
    onToggle: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        state.message?.let { message ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) { Text(message, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer) }
        }
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Добавить провайдера") }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            itemsIndexed(state.providers, key = { _, p -> p.id }) { _, provider ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(provider.name, fontWeight = FontWeight.SemiBold)
                            Text(provider.baseUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (provider.apiKey.isBlank()) "Без ключа" else "Ключ: ${provider.apiKey.take(4)}...${provider.apiKey.takeLast(4)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = provider.enabled, onCheckedChange = { onToggle(provider.id) })
                        Spacer(Modifier.width(4.dp))
                        TextButton(onClick = { onEdit(provider) }) { Text("Изменить") }
                        TextButton(onClick = { onDelete(provider) }) { Text("Удалить") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderDialog(provider: Provider, onSave: (Provider) -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf(provider.name) }
    var baseUrl by remember { mutableStateOf(provider.baseUrl) }
    var apiKey by remember { mutableStateOf(provider.apiKey) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (provider.name.isBlank()) "Новый провайдер" else "Провайдер") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, placeholder = { Text("https://api.example.com/v1") }, singleLine = true)
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API key") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(provider.copy(name = name, baseUrl = baseUrl, apiKey = apiKey)) }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

@Composable
private fun ResultsTab(
    state: com.modelping.app.data.PingUiState,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(state.nextRunAt) {
        while (true) { delay(1000); tick++ }
    }
    val selected = state.providers.find { it.id == selectedId }
    val report = selected?.let { state.reports[it.id] }
    val results = remember(report) { sortResults(report?.results.orEmpty()) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.padding(12.dp)) {
                Box {
                    OutlinedButton(onClick = { menuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(selected?.name ?: "Выберите провайдера")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, modifier = Modifier.fillMaxWidth()) {
                        state.providers.forEach { provider ->
                            DropdownMenuItem(text = { Text("${provider.name} — ${provider.baseUrl}") }, onClick = { onSelect(provider.id); menuOpen = false })
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    val status = when {
                        state.running -> if (state.total > 0) "Проверяется моделей: ${state.completed}/${state.total}" else "Получение списка моделей…"
                        report?.error != null -> report.error
                        report != null -> "${results.size} моделей · успешно ${results.count { it.error == null }}"
                        else -> "Нажмите «Обновить» для прозвона"
                    }
                    Text(status, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onRefresh, enabled = !state.running) { Text("Обновить") }
                }
                val next = state.nextRunAt
                if (next != null && !state.running) {
                    Text("Следующий прозвон через ${formatCountdown(next - System.currentTimeMillis())}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (selected?.apiKey.isNullOrBlank()) {
            Text("Добавьте API key в меню «Провайдеры»", Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.error)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            itemsIndexed(results, key = { _, result -> result.model }) { index, result ->
                ResultRow(index + 1, result)
            }
            report?.error?.let { error ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                        Text(error, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(rank: Int, result: ModelResult) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Text(rank.toString(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(result.model, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                if (result.error != null) {
                    Text(result.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else {
                    result.answer?.let { answer -> Text("Ответ: $answer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                result.latencyMs?.let { "${it} мс" } ?: "—",
                fontWeight = FontWeight.Bold,
                color = if (result.error == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun formatCountdown(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

private fun timeOf(timestamp: Long): String {
    val formatter = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
    return formatter.format(java.util.Date(timestamp))
}
