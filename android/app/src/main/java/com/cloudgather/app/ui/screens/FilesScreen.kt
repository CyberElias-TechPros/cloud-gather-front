package com.cloudgather.app.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudgather.app.data.*
import com.cloudgather.app.transfer.TransferStore
import com.cloudgather.app.transfer.TransferWorker
import com.cloudgather.app.ui.*
import kotlinx.coroutines.launch

/**
 * File manager. Folders live on an in-screen stack, so the system back gesture
 * walks back up the tree instead of leaving the app.
 */
@Composable
fun FilesScreen(vm: AppViewModel) {
    var stack by rememberSaveable { mutableStateOf(listOf<String>()) }
    val folder = stack.lastOrNull()
    BackHandler(enabled = stack.size > 1) { stack = stack.dropLast(1) }
    FolderView(vm, folder, onOpen = { stack = stack + it })
}

@Composable
private fun FolderView(vm: AppViewModel, folder: String?, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remote(vm, "/files?limit=100" + (folder?.let { "&parent=${Uri.encode(it)}" } ?: ""))
    val downloader = rememberDownloader(vm)
    var form by remember { mutableStateOf<Form?>(null) }
    var menuFor by remember { mutableStateOf<CloudFile?>(null) }
    val busy by vm.busy.collectAsStateWithLifecycle()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            enqueueUploads(vm, context, uris, folder)
            vm.say("Uploading ${uris.size} file${if (uris.size == 1) "" else "s"} in the background.")
            state.retry++
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(if (folder == null) "Files" else "Folder") },
            actions = {
                IconButton(onClick = { picker.launch(arrayOf("*/*")) }) { Icon(Icons.Outlined.UploadFile, "Upload") }
                IconButton(onClick = {
                    form = Form("New folder", listOf(Field("name", "Folder name"))) { body ->
                        vm.task {
                            vm.api.post("/folders", json("name" to body.getString("name"), "parent_folder_id" to folder))
                            state.retry++
                        }
                    }
                }) { Icon(Icons.Outlined.CreateNewFolder, "New folder") }
                IconButton(onClick = { state.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") }
            },
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        RemoteContent(state) { data ->
            val files = data.rows("files").map(CloudFile::from).sortedWith(compareByDescending<CloudFile> { it.folder }.thenBy { it.name.lowercase() })
            if (files.isEmpty()) {
                EmptyState("This folder is empty", "Upload a document or create a folder to get started.", Icons.Outlined.FolderOpen) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Upload files") }
                        OutlinedButton(onClick = {
                            form = Form("New folder", listOf(Field("name", "Folder name"))) { body ->
                                vm.task {
                                    vm.api.post("/folders", json("name" to body.getString("name"), "parent_folder_id" to folder))
                                    state.retry++
                                }
                            }
                        }) { Text("New folder") }
                    }
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Text(
                            "${files.count { !it.folder }} files · ${files.count { it.folder }} folders",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(files, key = { it.id }) { file ->
                        FileRow(
                            file,
                            onClick = {
                                if (file.folder) onOpen(file.id)
                                else scope.launch {
                                    runCatching { preview(context, vm.api, file) }.onFailure { vm.say(it.message ?: "Could not open this file.") }
                                }
                            },
                            onMenu = { menuFor = file },
                        )
                    }
                }
            }
        }
    }

    form?.let { FormDialog(it) { form = null } }

    menuFor?.let { file ->
        FileActionsSheet(
            vm, file,
            onDismiss = { menuFor = null },
            onRefresh = { state.retry++ },
            onDownload = { downloader.second(file) },
            onForm = { form = it },
        )
    }
}

@Composable
private fun FileActionsSheet(
    vm: AppViewModel,
    file: CloudFile,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onDownload: () -> Unit,
    onForm: (Form) -> Unit,
) {
    var confirmTrash by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var showLink by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(file.name, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2)
            SheetAction(if (file.starred) "Remove star" else "Add star", Icons.Outlined.Star) {
                vm.task {
                    vm.api.post("/files/bulk", json("ids" to listOf(file.id), "action" to if (file.starred) "unstar" else "star"))
                    onRefresh()
                }
                onDismiss()
            }
            SheetAction("Rename", Icons.Outlined.DriveFileRenameOutline) {
                onForm(Form("Rename file", listOf(Field("name", "File name", file.name))) { body ->
                    vm.task {
                        vm.api.patch("/files/${Uri.encode(file.id)}", json("filename" to body.getString("name")))
                        onRefresh()
                    }
                })
                onDismiss()
            }
            if (!file.folder) {
                SheetAction("Download", Icons.Outlined.Download) {
                    onDownload()
                    onDismiss()
                }
                SheetAction("Share with people", Icons.Outlined.PersonAdd) {
                    showShare = true
                }
                SheetAction("Create public link", Icons.Outlined.Link) {
                    showLink = true
                }
                SheetAction("Details", Icons.Outlined.Info) {
                    showDetails = true
                }
            }
            SheetAction("Move to trash", Icons.Outlined.Delete, destructive = true) {
                confirmTrash = true
            }
        }
    }
    if (confirmTrash) {
        ConfirmDialog(
            title = "Move to trash?",
            message = "“${file.name}” is kept in the trash for a limited time before permanent deletion.",
            confirm = "Move to trash",
            onConfirm = {
                confirmTrash = false
                vm.task {
                    vm.api.post("/files/bulk", json("ids" to listOf(file.id), "action" to "trash"))
                    vm.say("Moved to trash.")
                    onRefresh()
                }
                onDismiss()
            },
            onDismiss = { confirmTrash = false },
        )
    }
    if (showShare) ShareDialog(vm, file) { showShare = false; onDismiss() }
    if (showLink) LinkDialog(vm, file) { showLink = false; onDismiss() }
    if (showDetails) {
        AlertDialog(
            onDismissRequest = { showDetails = false; onDismiss() },
            title = { Text("File details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailRow("Name", file.name)
                    DetailRow("Size", if (file.folder) "Folder" else formatBytes(file.size))
                    DetailRow("Type", file.mime)
                    DetailRow("Provider", file.provider)
                    DetailRow("Category", file.category)
                    DetailRow("Created", prettyDate(file.raw.text("created_at")))
                    DetailRow("Updated", prettyDate(file.updated))
                }
            },
            confirmButton = { TextButton(onClick = { showDetails = false; onDismiss() }) { Text("Close") } },
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1.6f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun SheetAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, destructive: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) },
        leadingContent = { Icon(icon, null, tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Grants access to another person; the API emails them a message. */
@Composable
fun ShareDialog(vm: AppViewModel, file: CloudFile, onDismiss: () -> Unit) {
    val form = Form(
        "Share “${file.name.take(40)}”",
        listOf(
            Field("email", "Recipient email", type = "email"),
            Field("permission", "Permission (view or edit)", "view"),
            Field("message", "Message (optional)", type = "multiline", required = false),
            Field("days", "Expires in days (optional)", type = "number", required = false, hint = "Leave blank to keep access until revoked"),
        ),
    ) { body ->
        vm.task {
            val expires = body.optString("days").takeIf { it.isNotBlank() && it != "null" }
                ?.let { java.time.Instant.now().plusSeconds(it.toLong() * 86_400).toString() }
            vm.api.post(
                "/files/${Uri.encode(file.id)}/shares",
                json(
                    "email" to body.getString("email"),
                    "permission" to body.optString("permission", "view"),
                    "message" to body.optString("message").takeIf { it.isNotBlank() },
                    "expires_at" to expires,
                ),
            )
            vm.say("Shared with ${body.getString("email")}.")
        }
    }
    FormDialog(form, onDismiss)
}

/** Creates a public link; the raw token is displayed exactly once. */
@Composable
fun LinkDialog(vm: AppViewModel, file: CloudFile, onDismiss: () -> Unit) {
    var reveal by remember { mutableStateOf<String?>(null) }
    val form = Form(
        "Public link",
        listOf(
            Field("max_downloads", "Download limit (optional)", type = "number", required = false),
            Field("days", "Expires in days (optional)", type = "number", required = false),
            Field("password", "Password (optional)", type = "password", required = false),
        ),
        message = "Anyone with the link can view this file. You can revoke it at any time.",
    ) { body ->
        vm.task {
            val result = vm.api.post(
                "/files/${Uri.encode(file.id)}/links",
                json(
                    "max_downloads" to body.optString("max_downloads").takeIf { it.isNotBlank() && it != "null" }?.toIntOrNull(),
                    "expires_at" to body.optString("days").takeIf { it.isNotBlank() && it != "null" }
                        ?.let { java.time.Instant.now().plusSeconds(it.toLong() * 86_400).toString() },
                    "password" to body.optString("password").takeIf { it.isNotBlank() },
                ),
            )
            reveal = result.optJSONObject("link")?.text("url")
        }
    }
    if (reveal == null) FormDialog(form, onDismiss) else {
        RevealDialog("Public link (shown once)", reveal!!) { reveal = null; onDismiss() }
    }
}

fun enqueueUploads(vm: AppViewModel, context: android.content.Context, uris: List<Uri>, folder: String?) {
    val owner = vm.vault.owner ?: return
    uris.take(50).forEach { uri ->
        val entry = vm.transfers.newId()
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "upload"
        vm.transfers.add(TransferStore.Entry(entry, owner, "upload", name, uri.toString(), null, folder, null, System.currentTimeMillis()))
        TransferWorker.enqueueUpload(context, uri, name, parent = folder, entry = entry)
        // Some providers only keep the grant for this process unless we claim it.
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
}
