package com.cloudgather.app.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*

/**
 * Live, read-only browse of one connected cloud. OAuth tokens never leave the
 * server; this screen only receives provider-neutral entry metadata.
 */
@Composable
fun ProviderBrowseScreen(
    vm: AppViewModel,
    providerId: String,
    initialFolder: String?,
    onImported: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val path = remember { mutableStateListOf<Pair<String, String>>() } // id to name
    val folder = path.lastOrNull()?.first ?: initialFolder
    val state = remote(vm, "/providers/${Uri.encode(providerId)}/browse" + (folder?.let { "?folder=${Uri.encode(it)}" } ?: ""))
    var menuFor by remember { mutableStateOf<ProviderEntry?>(null) }
    var importing by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = path.isNotEmpty()) { path.removeAt(path.lastIndex) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(path.lastOrNull()?.second ?: "Browse provider") },
            navigationIcon = {
                IconButton(onClick = { if (path.isEmpty()) onBack() else path.removeAt(path.lastIndex) }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
                }
            },
            actions = { IconButton(onClick = { state.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") } },
        )
        RemoteContent(state) { data ->
            val entries = (data.rows("entries") + data.rows("files")).map(ProviderEntry::from)
                .sortedWith(compareByDescending<ProviderEntry> { it.folder }.thenBy { it.name.lowercase() })
            if (entries.isEmpty()) {
                EmptyState("Empty folder", "This folder has no items. Go back and choose another.", Icons.Outlined.FolderOpen)
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (importing != null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    items(entries, key = { it.id }) { entry ->
                        ListItem(
                            headlineContent = { Text(entry.name, maxLines = 1) },
                            supportingContent = { Text(if (entry.folder) "Folder" else formatBytes(entry.size), maxLines = 1) },
                            leadingContent = { Icon(fileIcon(entry.mime ?: "", entry.folder), null) },
                            trailingContent = {
                                if (importing == entry.id) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                else IconButton(onClick = { menuFor = entry }) { Icon(Icons.Outlined.MoreVert, "Actions") }
                            },
                            modifier = Modifier.clickable {
                                if (entry.folder) path.add(entry.id to entry.name) else menuFor = entry
                            },
                        )
                    }
                }
            }
        }
    }

    menuFor?.let { entry ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(entry.name, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2)
                SheetAction("Add to CloudGather (linked)", Icons.Outlined.CloudDownload) {
                    menuFor = null
                    importing = entry.id
                    vm.task {
                        vm.api.post(
                            "/providers/${Uri.encode(providerId)}/import",
                            json(
                                "remote_id" to entry.id, "name" to entry.name, "is_folder" to entry.folder,
                                "mime_type" to entry.mime, "size" to entry.size, "copy" to false,
                            ),
                        )
                        vm.say("${entry.name} is now in CloudGather. Original stays in the cloud.")
                        importing = null
                        onImported()
                    }
                }
                if (!entry.folder) {
                    SheetAction("Download a copy", Icons.Outlined.Download) {
                        menuFor = null
                        importing = entry.id
                        vm.task {
                            vm.api.post(
                                "/providers/${Uri.encode(providerId)}/import",
                                json("remote_id" to entry.id, "name" to entry.name, "mime_type" to entry.mime, "size" to entry.size, "copy" to true),
                            )
                            vm.say("Copied ${entry.name} into CloudGather storage.")
                            importing = null
                            onImported()
                        }
                    }
                }
                if (entry.webUrl != null) {
                    SheetAction("Open original in browser", Icons.Outlined.OpenInNew) {
                        menuFor = null
                        val url = entry.webUrl
                        if (url != null && url.startsWith("https://")) browser(context, url)
                        else vm.say("The provider did not return a secure link.")
                    }
                }
            }
        }
    }
}
