package app.kiln.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.core.chat.ProcessingLocation
import app.kiln.data.ProviderEntity
import kotlinx.coroutines.launch

/** LAN and cloud providers (OpenAI-compatible). Keys go to the Keystore-backed store, never into chat. */
@Composable
fun ProvidersPanel(app: KilnApp) {
    val scope = rememberCoroutineScope()
    val providers by remember { app.providers.providers }.collectAsState(emptyList())
    var editing by remember { mutableStateOf<ProviderEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }

    Text("Providers", style = MaterialTheme.typography.titleMedium)
    EmptyNote("OpenAI-compatible servers: llama-server, Ollama, LM Studio and vLLM on your network (LAN), or a cloud API. " +
        "A chat uses a provider only if you pick it for that chat and the setting above allows its location.")
    providers.forEach { p ->
        Panel("${if (p.location == "lan") "LAN" else "Cloud"} · ${p.name}") {
            FactRow("URL", p.baseUrl)
            FactRow("Model", p.model)
            FactRow("API key", if (app.providers.hasKey(p.id)) "stored (encrypted)" else "none")
            if (p.dailyRequestLimit > 0 || p.dailyTokenLimit > 0)
                FactRow("Daily limits", listOfNotNull(p.dailyRequestLimit.takeIf { it > 0 }?.let { "$it requests" }, p.dailyTokenLimit.takeIf { it > 0 }?.let { "$it tokens" }).joinToString(", "))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = p.enabled, onCheckedChange = { v -> scope.launch { app.db.providers().upsert(p.copy(enabled = v)) } })
                Text(if (p.enabled) "Enabled" else "Disabled")
                OutlinedButton(onClick = {
                    testResult = "Testing ${p.name}…"
                    scope.launch { testResult = runCatching { app.providers.test(p) }.getOrElse { "Failed: ${it.message}" } }
                }) { Text("Test") }
                TextButton(onClick = { editing = p }) { Text("Edit") }
                TextButton(onClick = { scope.launch { app.providers.delete(p) } }) { Text("Delete") }
            }
        }
    }
    OutlinedButton(onClick = { adding = true }) { Text("Add provider") }

    testResult?.let { AlertDialog(onDismissRequest = { testResult = null }, confirmButton = { TextButton({ testResult = null }) { Text("OK") } }, title = { Text("Connection test") }, text = { Text(it) }) }
    if (adding || editing != null) ProviderDialog(app, editing) { adding = false; editing = null }
}

@Composable
private fun ProviderDialog(app: KilnApp, existing: ProviderEntity?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var lan by remember { mutableStateOf(existing?.location != "cloud") }
    var url by remember { mutableStateOf(existing?.baseUrl ?: "http://192.168.1.10:8080/v1") }
    var model by remember { mutableStateOf(existing?.model ?: "") }
    var key by remember { mutableStateOf("") }
    var clearKey by remember { mutableStateOf(false) }
    var reqLimit by remember { mutableStateOf(existing?.dailyRequestLimit?.toString() ?: "0") }
    var tokLimit by remember { mutableStateOf(existing?.dailyTokenLimit?.toString() ?: "0") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (existing == null) "Add provider" else "Edit provider") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(lan, { lan = true }, { Text("LAN") })
                    FilterChip(!lan, { lan = false }, { Text("Cloud (https only)") })
                }
                OutlinedTextField(url, { url = it.take(300) }, label = { Text("Base URL (ends in /v1)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(model, { model = it.take(200) }, label = { Text("Model id") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(key, { key = it }, label = { Text(if (existing != null && app.providers.hasKey(existing.id)) "API key (leave blank to keep)" else "API key (optional)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (existing != null && app.providers.hasKey(existing.id)) Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(clearKey, { clearKey = it }); Text("  Remove stored key")
                }
                OutlinedTextField(reqLimit, { reqLimit = it.filter(Char::isDigit).take(7) }, label = { Text("Daily request limit (0 = none)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(tokLimit, { tokLimit = it.filter(Char::isDigit).take(10) }, label = { Text("Daily token limit (0 = none)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                EmptyNote("The key is encrypted with an Android Keystore key and sent only to this URL, in the Authorization header.")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    runCatching {
                        app.providers.save(existing, name, if (lan) ProcessingLocation.Lan else ProcessingLocation.Cloud, url, model,
                            apiKey = if (clearKey) null else key, dailyRequests = reqLimit.toIntOrNull() ?: 0,
                            dailyTokens = tokLimit.toLongOrNull() ?: 0, enabled = existing?.enabled ?: true)
                    }.onSuccess { onDone() }.onFailure { error = it.message }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}
