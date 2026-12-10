package com.cloudgather.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*

@Composable
fun TrashScreen(vm: AppViewModel) {
    val state = remote(vm, "/trash?limit=100")
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmPurge by remember { mutableStateOf<CloudFile?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Trash") },
            actions = {
                IconButton(onClick = { state.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") }
                IconButton(onClick = { confirmEmpty = true }) { Icon(Icons.Outlined.DeleteForever, "Empty trash") }
            },
        )
        RemoteContent(state) { data ->
            val files = data.rows("files").map(CloudFile::from)
            val bytes = data.optLong("bytes")
            if (files.isEmpty()) {
                EmptyState("Trash is empty", "Deleted files are kept here for a limited time so you can restore them.", Icons.Outlined.DeleteSweep)
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Text(
                            "${files.size} items · ${formatBytes(bytes)} · automatically purged after " +
                                "${vm.config.trashRetentionDays} days",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(files, key = { it.id }) { file ->
                        ListItem(
                            headlineContent = { Text(file.name, maxLines = 1) },
                            supportingContent = {
                                Text(
                                    listOf(
                                        if (file.folder) "Folder" else formatBytes(file.size),
                                        file.raw.text("deleted_at").takeIf { it.isNotBlank() }?.let { "deleted ${relativeTime(it)}" } ?: "",
                                        file.raw.text("purge_at").takeIf { it.isNotBlank() }?.let { "purge ${prettyDate(it)}" } ?: "",
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    maxLines = 2,
                                )
                            },
                            leadingContent = { Icon(fileIcon(file.mime, file.folder), null) },
                            trailingContent = {
                                Row {
                                    IconButton(onClick = {
                                        vm.task {
                                            vm.api.post("/trash/${Uri.encode(file.id)}/restore")
                                            vm.say("Restored ${file.name}.")
                                            state.retry++
                                        }
                                    }) { Icon(Icons.Outlined.Restore, "Restore") }
                                    IconButton(onClick = { confirmPurge = file }) {
                                        Icon(Icons.Outlined.DeleteForever, "Delete permanently", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (confirmEmpty) {
        ConfirmDialog(
            "Empty the trash?",
            "Everything in the trash is permanently deleted. This cannot be undone.",
            "Delete everything",
            onConfirm = {
                vm.task {
                    val result = vm.api.post("/trash/empty")
                    vm.say("Permanently deleted ${result.optInt("removed")} items.")
                    state.retry++
                }
            },
            onDismiss = { confirmEmpty = false },
        )
    }
    confirmPurge?.let { file ->
        ConfirmDialog(
            "Delete “${file.name}” forever?",
            "This bypasses the trash and cannot be undone.",
            "Delete forever",
            onConfirm = {
                vm.task {
                    vm.api.post("/files/bulk", json("ids" to listOf(file.id), "action" to "purge"))
                    state.retry++
                }
            },
            onDismiss = { confirmPurge = null },
        )
    }
}
