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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Unified search over the account's own index *and* live provider entries.
 * Query text is debounced and cancellable; a slow provider never blocks local
 * results from showing.
 */
@Composable
fun SearchScreen(vm: AppViewModel) {
    var query by rememberSaveable { mutableStateOf(vm.prefs.lastSearch) }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloader = rememberDownloader(vm)
    var saved by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        if (query.trim().length < 2) {
            result = null
            loading = false
            return@LaunchedEffect
        }
        delay(350)
        loading = true
        error = null
        try {
            result = vm.api.get("/search?limit=50&q=${Uri.encode(query.trim())}")
            vm.prefs.lastSearch = query.trim()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Search failed."
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            query, { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Search files, folders and connected clouds") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Clear") }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
        )
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        when {
            query.trim().length < 2 -> EmptyState(
                "Search everything",
                "Look across your files and every connected cloud at once. Type at least two characters.",
                Icons.Outlined.ManageSearch,
            )
            error != null -> ErrorState(error!!)
            result != null -> {
                val files = result!!.rows("files").map(CloudFile::from)
                val remote = result!!.rows("provider_files").map(ProviderEntry::from)
                if (files.isEmpty() && remote.isEmpty()) {
                    EmptyState("No matches", "Nothing matched “${query.trim()}”. Try a different name or a shorter term.", Icons.Outlined.SearchOff)
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        if (files.isNotEmpty()) {
                            item { SectionTitle("In CloudGather", "${files.size} result${if (files.size == 1) "" else "s"}") }
                            items(files, key = { it.id }) { file ->
                                FileRow(
                                    file,
                                    onClick = {
                                        scope.launch {
                                            runCatching { preview(context, vm.api, file) }.onFailure { vm.say(it.message ?: "Could not open this file.") }
                                        }
                                    },
                                    onMenu = { downloader.second(file) },
                                )
                            }
                        }
                        if (remote.isNotEmpty()) {
                            item { SectionTitle("In connected clouds", "${remote.size} live result${if (remote.size == 1) "" else "s"}") }
                            items(remote, key = { it.id }) { entry ->
                                ListItem(
                                    headlineContent = { Text(entry.name, maxLines = 1) },
                                    supportingContent = { Text(if (entry.folder) "Folder" else formatBytes(entry.size), maxLines = 1) },
                                    leadingContent = { Icon(fileIcon(entry.mime ?: "", entry.folder), null) },
                                    trailingContent = {
                                        TextButton(onClick = {
                                            entry.webUrl?.let { if (it.startsWith("https://")) browser(context, it) else vm.say("That cloud returned an insecure link, so it was blocked.") }
                                        }) { Text("Open") }
                                    },
                                )
                            }
                        }
                        if (files.size > 3) {
                            item {
                                OutlinedButton(
                                    onClick = {
                                        vm.task {
                                            vm.api.post("/saved-searches", json("query" to query.trim().take(200)))
                                            saved = true
                                            vm.say("Search saved.")
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    enabled = !saved,
                                ) { Icon(Icons.Outlined.BookmarkAdd, null); Spacer(Modifier.width(8.dp)); Text(if (saved) "Saved" else "Save this search") }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Saved searches list, exposed from the Search screen's overflow. */
@Composable
fun SavedSearchesSheet(vm: AppViewModel, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val state = remote(vm, "/saved-searches")
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            SectionTitle("Saved searches", "Tap to run")
            RemoteContent(state) { data ->
                val searches = data.rows("searches")
                if (searches.isEmpty()) EmptyState("No saved searches", "Save a search to run it again in one tap.", Icons.Outlined.BookmarkBorder)
                searches.forEach { search ->
                    ListItem(
                        headlineContent = { Text(search.text("query")) },
                        leadingContent = { Icon(Icons.Outlined.Bookmark, null) },
                        trailingContent = {
                            IconButton(onClick = {
                                vm.task { vm.api.delete("/saved-searches/${Uri.encode(search.text("id"))}"); state.retry++ }
                            }) { Icon(Icons.Outlined.Delete, "Delete") }
                        },
                        modifier = Modifier.clickable { onPick(search.text("query")); onDismiss() },
                    )
                }
            }
        }
    }
}
