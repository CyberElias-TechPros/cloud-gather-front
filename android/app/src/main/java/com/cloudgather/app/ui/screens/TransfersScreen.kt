package com.cloudgather.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.cloudgather.app.data.AppViewModel
import com.cloudgather.app.data.formatBytes
import com.cloudgather.app.data.relativeTime
import com.cloudgather.app.ui.*
import kotlinx.coroutines.delay

/**
 * Live transfer queue backed by WorkManager plus the durable local index.
 * A transfer that was queued before the app died still appears here.
 */
@Composable
fun TransfersScreen(vm: AppViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var work by remember { mutableStateOf(listOf<WorkInfo>()) }
    var entries by remember { mutableStateOf(vm.transfers.all(vm.vault.owner ?: "")) }
    LaunchedEffect(Unit) {
        while (true) {
            work = WorkManager.getInstance(context).getWorkInfosByTag("transfer").get().toList()
            entries = vm.transfers.all(vm.vault.owner ?: "")
            delay(1500)
        }
    }
    val state = remote(vm, "/files/stats")

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Activity") },
            actions = {
                val resumable = remember(work) { work.count { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING } }
                if (resumable > 0) {
                    TextButton(onClick = { WorkManager.getInstance(context).cancelAllWorkByTag("transfer") }) { Text("Stop all") }
                }
            },
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            val active = work.filter { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
            val finished = work.filter { it.state.isFinished }
            if (active.isEmpty() && entries.isEmpty()) {
                item {
                    EmptyState(
                        "No transfers running",
                        "Uploads and downloads run in the background — even if you close the app — and resume where they stopped.",
                        Icons.Outlined.SwapVert,
                    )
                }
            }
            if (active.isNotEmpty()) {
                item { SectionTitle("In progress", "${active.size} queued") }
                items(active, key = { it.id.toString() }) { info ->
                    val name = info.progress.getString("name") ?: info.outputData.getString("name")
                    val percent = info.progress.getInt("percent", 0)
                    Card(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CloudUpload, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(name ?: "Transfer", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                    Text(
                                        if (info.state == WorkInfo.State.ENQUEUED) "Waiting for a connection…" else "$percent%",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (info.state == WorkInfo.State.RUNNING && info.progress.getBoolean("resumed", false)) StatusPill("Resumed", "success")
                                IconButton(onClick = { WorkManager.getInstance(context).cancelWorkById(info.id) }) {
                                    Icon(Icons.Outlined.Close, "Cancel")
                                }
                            }
                            LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            if (finished.isNotEmpty()) {
                item { SectionTitle("Finished", "Most recent first") }
                items(finished.sortedByDescending { it.runAttemptCount }.take(30), key = { it.id.toString() }) { info ->
                    val error = if (info.state == WorkInfo.State.FAILED) info.outputData.getString("error") else null
                    ListItem(
                        headlineContent = { Text(info.state.name.lowercase().replaceFirstChar(Char::uppercase)) },
                        supportingContent = {
                            Text(
                                when (info.state) {
                                    WorkInfo.State.FAILED -> error ?: "The transfer failed. Try again."
                                    WorkInfo.State.CANCELLED -> "Cancelled"
                                    else -> "Completed"
                                },
                                maxLines = 3,
                            )
                        },
                        leadingContent = {
                            Icon(
                                when (info.state) {
                                    WorkInfo.State.FAILED -> Icons.Outlined.ErrorOutline
                                    WorkInfo.State.CANCELLED -> Icons.Outlined.Cancel
                                    else -> Icons.Outlined.CheckCircle
                                },
                                null,
                                tint = when (info.state) {
                                    WorkInfo.State.FAILED -> MaterialTheme.colorScheme.error
                                    WorkInfo.State.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.tertiary
                                },
                            )
                        },
                        trailingContent = {
                            TextButton(onClick = { WorkManager.getInstance(context).pruneWork() }) { Text("Clear") }
                        },
                    )
                }
            }
            if (entries.isNotEmpty()) {
                item { SectionTitle("Queued from this device", "Survives restarts") }
                items(entries, key = { it.id }) { entry ->
                    ListItem(
                        headlineContent = { Text(entry.name, maxLines = 1) },
                        supportingContent = { Text("${entry.kind.replaceFirstChar(Char::uppercase)} · queued ${relativeTime(java.time.Instant.ofEpochMilli(entry.createdAt).toString())}") },
                        leadingContent = { Icon(if (entry.kind == "download") Icons.Outlined.Download else Icons.Outlined.Upload, null) },
                        trailingContent = {
                            IconButton(onClick = { vm.transfers.remove(entry.id); entries = vm.transfers.all(vm.vault.owner ?: "") }) {
                                Icon(Icons.Outlined.DeleteSweep, "Remove")
                            }
                        },
                    )
                }
            }
            item {
                RemoteContent(state) { data ->
                    val used = data.optLong("total_size", data.optLong("used"))
                    val count = data.optInt("file_count", data.optInt("files"))
                    InfoCard("Account storage", "${formatBytes(used)} across $count files", leading = Icons.Outlined.PieChart)
                }
            }
        }
    }
}
