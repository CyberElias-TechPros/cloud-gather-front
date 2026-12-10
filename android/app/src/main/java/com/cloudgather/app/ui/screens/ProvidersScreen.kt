package com.cloudgather.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun ProvidersScreen(vm: AppViewModel, onBrowse: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connected = remote(vm, "/providers")
    val catalogue = remote(vm, "/providers/catalogue")
    var form by remember { mutableStateOf<Form?>(null) }
    var confirmRemove by remember { mutableStateOf<ConnectedProvider?>(null) }
    var connecting by remember { mutableStateOf<String?>(null) }
    val busy by vm.busy.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Connected clouds") },
            actions = { IconButton(onClick = { connected.retry++; catalogue.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") } },
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { SectionTitle("Your connections", "Storage you can browse and import from") }
            val rows = connected.data?.rows("providers")?.map(ConnectedProvider::from) ?: emptyList()
            if (rows.isEmpty() && !connected.loading) {
                item { EmptyState("No clouds connected", "Connect a provider to browse its files and import them into CloudGather.", Icons.Outlined.CloudOff) }
            }
            items(rows, key = { it.id }) { provider ->
                ProviderCard(
                    provider,
                    onOpen = { onBrowse(provider.id) },
                    onSync = {
                        vm.task {
                            val result = vm.api.post("/providers/${Uri.encode(provider.id)}/sync")
                            vm.say("Synced ${result.optInt("indexed")} items.")
                            connected.retry++
                        }
                    },
                    onDefault = {
                        vm.task {
                            vm.api.patch("/providers/${Uri.encode(provider.id)}", json("is_default" to true))
                            vm.say("${provider.name} is now your default upload target.")
                            connected.retry++
                        }
                    },
                    onRemove = { confirmRemove = provider },
                    onBrowse = { onBrowse(provider.id) },
                )
            }

            item {
                Spacer(Modifier.height(12.dp))
                SectionTitle("Add a cloud", "OAuth or credentials, whichever the provider supports")
            }
            remoteItems(catalogue) { data ->
                val providers = ProviderCatalogue.from(data).providers
                providers.forEach { provider ->
                    item(key = provider.id) {
                        ListItem(
                            headlineContent = { Text(provider.name) },
                            supportingContent = {
                                Text(
                                    when {
                                        !provider.configured -> provider.setupHint.ifBlank { "Not configured on this server" }
                                        provider.kind == "oauth" -> "One-tap sign in"
                                        else -> "Connect with account credentials"
                                    },
                                    maxLines = 2,
                                )
                            },
                            leadingContent = { Icon(Icons.Outlined.Cloud, null) },
                            trailingContent = {
                                if (connecting == provider.id) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                                else TextButton(
                                    onClick = {
                                        if (!provider.configured) {
                                            vm.say("${provider.name} isn't configured on this server.")
                                        } else if (provider.kind == "oauth") {
                                            connecting = provider.id
                                            vm.connectOAuth(provider.id) { url -> browser(context, url) }
                                            scope.launch {
                                                kotlinx.coroutines.delay(2000)
                                                connecting = null
                                            }
                                        } else {
                                            form = Form(
                                                "Connect ${provider.name}",
                                                provider.fields.map { Field(it.key, it.label, type = it.type, required = it.required, hint = it.hint) },
                                                message = "Credentials are encrypted before they are stored.",
                                            ) { body ->
                                                vm.task {
                                                    vm.api.post(
                                                        "/providers/connect",
                                                        json(
                                                            "provider" to provider.id,
                                                            "credentials" to JSONObject().also { obj -> provider.fields.forEach { obj.put(it.key, body.optString(it.key)) } },
                                                        ),
                                                    )
                                                    vm.say("${provider.name} connected.")
                                                    connected.retry++
                                                }
                                            }
                                        }
                                    },
                                    enabled = connecting == null,
                                ) { Text("Connect") }
                            },
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    form?.let { FormDialog(it) { form = null } }
    confirmRemove?.let { provider ->
        ConfirmDialog(
            title = "Disconnect ${provider.name}?",
            message = "Browsing and live search stop immediately. Files already imported into CloudGather are kept.",
            confirm = "Disconnect",
            onConfirm = {
                vm.task {
                    vm.api.delete("/providers/${Uri.encode(provider.id)}")
                    connected.retry++
                }
                confirmRemove = null
            },
            onDismiss = { confirmRemove = null },
        )
    }
}

@Composable
fun ProviderCard(
    provider: ConnectedProvider,
    onOpen: () -> Unit,
    onSync: () -> Unit,
    onDefault: () -> Unit,
    onRemove: () -> Unit,
    onBrowse: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable(onClick = onOpen),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Cloud, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(provider.name.ifBlank { provider.provider }, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOf(provider.email, provider.status, provider.lastSync.takeIf { it.isNotBlank() }?.let { "synced ${relativeTime(it)}" })
                            .filterNotNull().filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                    )
                }
                if (provider.isDefault) StatusPill("Default", "success")
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Actions") }
            }
            if (provider.total > 0) {
                LabelledProgress(provider.used, provider.total)
                Text("${formatBytes(provider.used)} of ${formatBytes(provider.total)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (provider.error.isNotBlank()) Text(provider.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onBrowse, modifier = Modifier.weight(1f)) { Icon(Icons.Outlined.FolderOpen, null); Spacer(Modifier.width(6.dp)); Text("Browse") }
                OutlinedButton(onClick = onSync, modifier = Modifier.weight(1f)) { Icon(Icons.Outlined.Sync, null); Spacer(Modifier.width(6.dp)); Text("Sync") }
            }
        }
    }
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        DropdownMenuItem(text = { Text("Make default upload target") }, onClick = { menu = false; onDefault() }, leadingIcon = { Icon(Icons.Outlined.Star, null) })
        DropdownMenuItem(text = { Text("Disconnect", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onRemove() }, leadingIcon = { Icon(Icons.Outlined.LinkOff, null) })
    }
}
