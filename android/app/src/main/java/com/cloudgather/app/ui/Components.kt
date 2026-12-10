package com.cloudgather.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudgather.app.data.*
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

fun Modifier.clickableCompat(onClick: () -> Unit): Modifier = this.then(Modifier.clickable(onClick = onClick))

fun browser(context: Context, url: String) {
    val uri = Uri.parse(url)
    require(uri.scheme == "https") { "This link is not secure." }
    CustomTabsIntent.Builder().setShowTitle(true).setUrlBarHidingEnabled(true).build().launchUrl(context, uri)
}

fun shareText(context: Context, text: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share with"))
}

/* ------------------------------------------------------------------ state */

class RemoteState {
    var data by mutableStateOf<JSONObject?>(null)
    var loading by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    var retry by mutableIntStateOf(0)
}

@Composable
fun remote(vm: AppViewModel, path: String): RemoteState {
    val result = remember(path) { RemoteState() }
    val revision by vm.revision.collectAsStateWithLifecycle()
    val owner by vm.user.collectAsStateWithLifecycle()
    LaunchedEffect(path, revision, result.retry, owner?.text("id")) {
        result.loading = true
        result.error = null
        try {
            result.data = vm.api.call(path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result.error = e.message ?: "Unable to connect. Try again."
            if (e is ApiException && e.status == 401) vm.clearSession()
        } finally {
            result.loading = false
        }
    }
    return result
}

@Composable
fun RemoteContent(state: RemoteState, content: @Composable (JSONObject) -> Unit) {
    when {
        state.loading && state.data == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Loading…", style = MaterialTheme.typography.bodyMedium)
            }
        }
        state.error != null -> ErrorState(state.error!!) { state.retry++ }
        state.data != null -> content(state.data!!)
    }
}

/**
 * Lazy-list variant of [RemoteContent].
 *
 * `LazyColumn` content is a `LazyListScope` DSL, not a composable, so screens
 * cannot call [RemoteContent] there. This emits real list items instead and
 * hands the lambda a `LazyListScope` receiver so callers keep writing `item {}`.
 */
fun LazyListScope.remoteItems(
    state: RemoteState,
    content: LazyListScope.(JSONObject) -> Unit,
) {
    when {
        state.loading && state.data == null -> item {
            Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        state.error != null -> item { ErrorState(state.error!!) { state.retry++ } }
        state.data != null -> content(state.data!!)
    }
}

@Composable
fun ErrorState(message: String, onRetry: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.CloudOff, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.error)
        Text("Couldn’t refresh", style = MaterialTheme.typography.titleLarge)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) Button(onClick = onRetry) { Icon(Icons.Outlined.Refresh, null); Spacer(Modifier.width(8.dp)); Text("Try again") }
        // Never silently show stale data as current data.
    }
}

@Composable
fun EmptyState(
    title: String = "Nothing here yet",
    description: String = "Your files will appear here.",
    icon: ImageVector = Icons.Outlined.CloudQueue,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.invoke()
    }
}

@Composable
fun SectionTitle(title: String, description: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing?.invoke()
    }
}

/* ------------------------------------------------------------------- file */

fun fileIcon(mime: String, folder: Boolean): ImageVector = when {
    folder -> Icons.Outlined.Folder
    mime.startsWith("image/") -> Icons.Outlined.Image
    mime.startsWith("video/") -> Icons.Outlined.Movie
    mime.startsWith("audio/") -> Icons.Outlined.AudioFile
    mime == "application/pdf" -> Icons.Outlined.PictureAsPdf
    mime.startsWith("text/") -> Icons.Outlined.Description
    mime.contains("zip") || mime.contains("compressed") || mime.contains("tar") -> Icons.Outlined.FolderZip
    mime.contains("spreadsheet") || mime.contains("excel") || mime.contains("csv") -> Icons.Outlined.TableChart
    mime.contains("presentation") || mime.contains("powerpoint") -> Icons.Outlined.Slideshow
    mime.contains("word") || mime.contains("document") -> Icons.Outlined.Article
    else -> Icons.Outlined.InsertDriveFile
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FileRow(
    file: CloudFile,
    onClick: () -> Unit,
    onMenu: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean? = null,
) {
    ListItem(
        headlineContent = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium) },
        supportingContent = {
            val meta = if (file.folder) "Folder · ${file.provider}" else "${formatBytes(file.size)} · ${file.provider}"
            Text(listOf(meta, relativeTime(file.updated)).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = {
            if (selected != null) {
                Checkbox(checked = selected, onCheckedChange = { onClick() })
            } else {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (file.folder) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(fileIcon(file.mime, file.folder), null, Modifier.size(24.dp), tint = if (file.folder) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (file.starred) Icon(Icons.Outlined.Star, "Starred", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Outlined.MoreVert, "File actions") }
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            ),
    )
}

/* ------------------------------------------------------------------- forms */

/** Explicit typed native fields: API payloads are never entered as raw JSON. */
data class Field(
    val key: String,
    val label: String,
    val value: String = "",
    val type: String = "text",
    val required: Boolean = true,
    val hint: String? = null,
)

data class Form(
    val title: String,
    val fields: List<Field>,
    val message: String? = null,
    val confirm: String = "Save",
    val destructive: Boolean = false,
    val submit: (JSONObject) -> Unit,
)

@Composable
fun FormDialog(form: Form, onDismiss: () -> Unit) {
    val values = remember(form) { form.fields.associate { it.key to mutableStateOf(it.value) } }
    var validation by remember(form) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(if (form.destructive) Icons.Outlined.Warning else Icons.Outlined.EditNote, null) },
        title = { Text(form.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                form.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                form.fields.forEach { field ->
                    val value = values.getValue(field.key)
                    if (field.type == "boolean") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { value.value = (value.value != "true").toString() }) {
                            Checkbox(checked = value.value == "true", onCheckedChange = { value.value = it.toString() })
                            Text(field.label, Modifier.padding(start = 4.dp))
                        }
                    } else {
                        OutlinedTextField(
                            value.value, { value.value = it },
                            label = { Text(field.label) },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = if (field.type == "multiline") 3 else 1,
                            maxLines = if (field.type == "multiline") 8 else 1,
                            singleLine = field.type != "multiline",
                            visualTransformation = if (field.type == "password") PasswordVisualTransformation() else VisualTransformation.None,
                            keyboardOptions = KeyboardOptions(autoCorrect = field.type == "text", keyboardType = when (field.type) {
                                "password" -> KeyboardType.Password
                                "number" -> KeyboardType.Number
                                "email" -> KeyboardType.Email
                                "phone" -> KeyboardType.Phone
                                "url" -> KeyboardType.Uri
                                else -> KeyboardType.Text
                            }),
                            supportingText = field.hint?.let { { Text(it) } },
                        )
                    }
                }
                validation?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val body = JSONObject()
                    form.fields.forEach { field ->
                        val value = values.getValue(field.key).value
                        require(!field.required || value.isNotBlank()) { "${field.label} is required." }
                        if (value.isNotBlank() || field.required || field.type == "list" || field.type == "multiline") {
                            body.put(field.key, when (field.type) {
                                "number" -> value.toLongOrNull() ?: error("${field.label} must be a whole number.")
                                "boolean" -> value == "true"
                                "list" -> org.json.JSONArray(value.split(',').map { it.trim() }.filter { it.isNotEmpty() })
                                else -> value
                            })
                        }
                    }
                    form.submit(body)
                    onDismiss()
                } catch (e: Exception) {
                    validation = e.message
                }
            }) { Text(form.confirm, color = if (form.destructive) MaterialTheme.colorScheme.error else Color.Unspecified) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A single confirmation sheet with a destructive emphasis. */
@Composable
fun ConfirmDialog(
    title: String,
    message: String? = null,
    confirm: String = "Confirm",
    destructive: Boolean = true,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(if (destructive) Icons.Outlined.Warning else Icons.Outlined.HelpOutline, null) },
        title = { Text(title) },
        text = message?.let { { Text(it) } },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirm, color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Copyable one-time secrets (API keys, recovery codes, share URLs). */
@Composable
fun RevealDialog(title: String, value: String, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SelectionContainer {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp)) {
                        Text(value, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText(title, value))
                onDismiss()
            }) { Text("Copy") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
fun InfoCard(
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    leading: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
) {
    Card(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { Icon(leading, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            trailing?.invoke()
        }
    }
}

@Composable
fun StatCard(value: String, label: String, modifier: Modifier = Modifier, accent: Color = MaterialTheme.colorScheme.primary) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = accent)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun StatusPill(label: String, tone: String = "info") {
    val colors = MaterialTheme.colorScheme
    val (background, foreground) = when (tone) {
        "success" -> colors.tertiaryContainer to colors.onTertiaryContainer
        "warning" -> colors.secondaryContainer to colors.onSecondaryContainer
        "error" -> colors.errorContainer to colors.onErrorContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    Box(Modifier.clip(CircleShape).background(background).padding(horizontal = 10.dp, vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = foreground)
    }
}

@Composable
fun LabelledProgress(used: Long, limit: Long, modifier: Modifier = Modifier) {
    val fraction = if (limit > 0) (used.toDouble() / limit).coerceIn(0.0, 1.0).toFloat() else 0f
    val color = when {
        fraction > 0.95 -> MaterialTheme.colorScheme.error
        fraction > 0.8 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    LinearProgressIndicator(
        progress = { fraction }, modifier = modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
        color = color, trackColor = MaterialTheme.colorScheme.surfaceVariant,
    )
}

@Composable
fun SnackMessages(vm: AppViewModel, host: SnackbarHostState) {
    val error by vm.error.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    LaunchedEffect(error) {
        error?.let {
            host.showSnackbar(it)
            vm.clearError()
        }
    }
    LaunchedEffect(notice) {
        notice?.let {
            host.showSnackbar(it)
            vm.clearNotice()
        }
    }
}

@Composable
fun BusyBar(vm: AppViewModel) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    AnimatedVisibility(visible = busy) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
}
