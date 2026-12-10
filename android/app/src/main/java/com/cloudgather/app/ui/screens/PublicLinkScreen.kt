package com.cloudgather.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudgather.app.data.AppViewModel
import com.cloudgather.app.data.json
import com.cloudgather.app.data.text
import com.cloudgather.app.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Opens a public link someone shared with you. Works signed-out: the link
 * token is the credential, so the screen never attaches a session bearer.
 * A password-protected link exchanges its password for a short-lived access
 * token bound to that link only.
 */
@Composable
fun PublicLinkScreen(vm: AppViewModel, token: String) {
    var meta by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var access by remember { mutableStateOf<String?>(null) }
    var needsPassword by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val path = remember(token) { "/public/links/${Uri.encode(token)}" }
    val signedIn by vm.user.collectAsStateWithLifecycle()

    LaunchedEffect(path, retry) {
        loading = true
        error = null
        try {
            val result = vm.api.call(path, authenticated = false)
            meta = result
            needsPassword = result.optJSONObject("link")?.optBoolean("requires_password") ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "This link could not be opened."
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Shared item") })
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { CircularProgressIndicator() }
            error != null -> {
                ErrorState(error!!) { retry++ }
            }
            meta != null -> {
                val link = meta!!.optJSONObject("link") ?: JSONObject()
                val file = meta!!.optJSONObject("file") ?: JSONObject()
                val owner = meta!!.optJSONObject("owner") ?: JSONObject()
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    InfoCard(
                        file.text("filename", "Shared file"),
                        "Shared by ${owner.text("display_name", "a CloudGather user")}",
                        leading = Icons.Outlined.Share,
                    )
                    if (needsPassword && access == null) {
                        Text("This link is password protected.")
                        OutlinedTextField(
                            password, { password = it }, label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(), singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            enabled = password.isNotBlank() && !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        val result = vm.api.call("$path/unlock", "POST", json("password" to password), authenticated = false)
                                        access = result.optString("access_token").takeIf { it.isNotBlank() }
                                        if (access == null) {
                                            error = "This link did not return access. Ask the owner for a new link."
                                        } else {
                                            // The unlock response carries the full file
                                            // record the metadata call withheld.
                                            result.optJSONObject("file")?.let { unlocked ->
                                                meta = meta?.apply { put("file", unlocked) }
                                            }
                                            needsPassword = false
                                        }
                                        password = ""
                                    } catch (e: Exception) {
                                        error = e.message ?: "That password is incorrect."
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Unlock") }
                    } else {
                        val allowDownload = link.optBoolean("allow_download", true)
                        val remaining = if (link.isNull("downloads_remaining")) null else link.optInt("downloads_remaining")
                        val folder = file.optBoolean("is_folder")
                        Text(
                            listOfNotNull(
                                if (folder) "Folder" else file.optString("size").let { if (it.isBlank()) "" else com.cloudgather.app.data.formatBytes(it.toLongOrNull() ?: 0L) },
                                file.optString("mime_type").takeIf { it.isNotBlank() && !folder },
                                remaining?.let { "$it downloads left" },
                                link.text("expires_at").takeIf { it.isNotBlank() }?.let { "expires ${com.cloudgather.app.data.prettyDate(it)}" },
                            ).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (link.text("note").isNotBlank()) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                Text(link.text("note"), Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (!folder && allowDownload) {
                            DownloadPublicButton(vm, path, access, file.text("filename", "shared-file")) { message -> error = message }
                        } else if (!allowDownload) {
                            Text("The owner disabled downloads for this link.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (folder) {
                            Text("Open this link on the web to browse the folder.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    SelectionContainer { Text("Link: ${vm.api.baseUrl.toString().removeSuffix("/api")}/s/$token", style = MaterialTheme.typography.bodySmall) }
                    if (signedIn == null) {
                        Text(
                            "Sign in to CloudGather to save shared files in your own account.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadPublicButton(vm: AppViewModel, path: String, access: String?, filename: String, onError: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val create = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val url = path + "/download" + (access?.let { "?access=${Uri.encode(it)}" } ?: "")
                    vm.api.execute(vm.api.request(url, authenticated = false)).use { response ->
                        vm.api.check(response)
                        val body = response.body ?: error("The file was empty.")
                        context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                            body.byteStream().use { input -> input.copyTo(output) }
                        } ?: error("Could not write to the chosen location.")
                    }
                    vm.say("Download complete.")
                } catch (e: Exception) {
                    onError(e.message ?: "Download failed.")
                }
            }
        }
    }
    val suggested = filename.map { if (it.isLetterOrDigit() || it in " ._-()[]") it else '_' }.joinToString("").trim().ifBlank { "shared-file" }
    Button(onClick = { create.launch(suggested) }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Download, null)
        Spacer(Modifier.width(8.dp))
        Text("Download")
    }
}
