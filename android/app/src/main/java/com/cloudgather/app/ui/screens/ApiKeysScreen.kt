package com.cloudgather.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*
import org.json.JSONObject

@Composable
fun ApiKeysScreen(vm: AppViewModel) {
    val state = remote(vm, "/api-keys")
    var reveal by remember { mutableStateOf<Pair<String, String>?>(null) }
    var create by remember { mutableStateOf(false) }
    var confirmRevoke by remember { mutableStateOf<JSONObject?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("API keys") },
            actions = {
                IconButton(onClick = { state.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") }
                IconButton(onClick = { create = true }) { Icon(Icons.Outlined.Add, "New key") }
            },
        )
        RemoteContent(state) { data ->
            val keys = data.rows("keys")
            val limits = data.optJSONObject("limits") ?: JSONObject()
            if (keys.isEmpty()) {
                EmptyState(
                    "No API keys",
                    "Keys let scripts and integrations talk to your account without your password. " +
                        "Up to ${limits.optInt("max_keys", 0)} on your plan.",
                    Icons.Outlined.VpnKey,
                ) { Button(onClick = { create = true }) { Text("Create a key") } }
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Text(
                            "${keys.size} key(s) · ${limits.optInt("rate_limit_per_minute", 0)} requests/min per key",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(keys, key = { it.text("id") }) { key ->
                        ListItem(
                            headlineContent = { Text(key.text("name", "API key"), maxLines = 1) },
                            supportingContent = {
                                Text(
                                    listOfNotNull(
                                        key.text("key_prefix").takeIf { it.isNotBlank() }?.let { "$it…" },
                                        key.strings("permissions").joinToString(", ").ifBlank { "no scopes" },
                                        key.text("last_used_at").takeIf { it.isNotBlank() }?.let { "used ${relativeTime(it)}" } ?: "never used",
                                        if (key.text("revoked_at").isNotBlank()) "revoked" else null,
                                    ).joinToString(" · "),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingContent = { Icon(Icons.Outlined.VpnKey, null) },
                            trailingContent = {
                                Row {
                                    TextButton(onClick = {
                                        vm.task {
                                            val result = vm.api.post("/api-keys/${Uri.encode(key.text("id"))}/rotate")
                                            val token = result.optJSONObject("key")?.text("key")
                                            if (!token.isNullOrBlank()) reveal = key.text("name", "API key") to token
                                            state.retry++
                                        }
                                    }) { Text("Rotate") }
                                    IconButton(onClick = { confirmRevoke = key }) {
                                        Icon(Icons.Outlined.Delete, "Revoke", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (create) {
        val scopes = remember(state.data) {
            state.data?.strings("scopes")?.takeIf { it.isNotEmpty() } ?: listOf("read", "write", "share")
        }
        val chosen = remember { mutableStateListOf("read") }
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { create = false },
            icon = { Icon(Icons.Outlined.VpnKey, null) },
            title = { Text("Create an API key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Key name") }, singleLine = true)
                    Text("Scopes", style = MaterialTheme.typography.labelLarge)
                    scopes.forEach { scope ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = scope in chosen,
                                onCheckedChange = { checked -> if (checked) chosen.add(scope) else chosen.remove(scope) },
                            )
                            Text(scope)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && chosen.isNotEmpty(), onClick = {
                    create = false
                    vm.task {
                        val result = vm.api.post("/api-keys", json("name" to name.take(80), "permissions" to chosen.toList()))
                        val token = result.optJSONObject("key")?.text("key")
                        if (!token.isNullOrBlank()) reveal = name to token
                        vm.say("API key created. Copy it now — it is never shown again.")
                        state.retry++
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { create = false }) { Text("Cancel") } },
        )
    }

    confirmRevoke?.let { key ->
        ConfirmDialog(
            "Delete “${key.text("name", "API key")}”?",
            "Any integration using this key starts failing immediately. This cannot be undone.",
            "Delete key",
            onConfirm = { vm.task { vm.api.delete("/api-keys/${Uri.encode(key.text("id"))}"); state.retry++ } },
            onDismiss = { confirmRevoke = null },
        )
    }

    reveal?.let { (name, token) ->
        RevealDialog("New secret for “$name” — copy it now", token) { reveal = null }
    }
}
