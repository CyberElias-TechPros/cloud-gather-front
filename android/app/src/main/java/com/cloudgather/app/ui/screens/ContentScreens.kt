package com.cloudgather.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*
import org.json.JSONObject

/* --------------------------------------------------------------- blog */

@Composable
fun BlogScreen(vm: AppViewModel) {
    val state = remote(vm, "/blog?limit=24")
    var open by remember { mutableStateOf<JSONObject?>(null) }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Blog") },
            actions = { IconButton(onClick = { state.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") } },
        )
        RemoteContent(state) { data ->
            val posts = data.rows("posts")
            if (posts.isEmpty()) EmptyState("No posts yet", "Product news and guides will show up here.", Icons.Outlined.Article)
            else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(posts, key = { it.text("id", it.text("slug")) }) { post ->
                    ListItem(
                        headlineContent = { Text(post.text("title"), maxLines = 2) },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    post.text("category").takeIf { it.isNotBlank() },
                                    relativeTime(post.text("date", post.text("published_at", post.text("created_at")))),
                                ).joinToString(" · "),
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.Article, null) },
                        modifier = Modifier.clickable { open = post },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
    open?.let { post ->
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(post.text("title")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(post.text("excerpt"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        post.text("content").replace(Regex("<[^>]+>"), "").trim(),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val base = vm.api.baseUrl.toString().removeSuffix("/api").trimEnd('/')
                    open = null
                    browser(context, "$base/blog/${post.text("slug")}")
                }) { Text("Open in browser") }
            },
            dismissButton = { TextButton(onClick = { open = null }) { Text("Close") } },
        )
    }
}

/* ------------------------------------------------------------- contact */

@Composable
fun ContactScreen(vm: AppViewModel) {
    val topics = vm.config.contactTopics.ifEmpty { listOf("general", "support", "billing", "security") }
    var topic by remember { mutableStateOf(topics.first()) }
    var form by remember { mutableStateOf<Form?>(null) }
    val mine = remote(vm, "/contact/mine")

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Contact support") })
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            InfoCard(
                "We answer within one business day",
                "Include the file name or error code when reporting a problem. Security issues are prioritised.",
                leading = Icons.Outlined.SupportAgent,
            )
            Text("Topic", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                topics.take(4).forEach { option ->
                    FilterChip(
                        selected = topic == option,
                        onClick = { topic = option },
                        label = { Text(option.replaceFirstChar(Char::uppercase)) },
                    )
                }
            }
            Button(
                onClick = {
                    form = Form(
                        "Message about ${topic.replaceFirstChar(Char::uppercase)}",
                        listOf(
                            Field("subject", "Subject", hint = "A short summary"),
                            Field("message", "Message", type = "multiline", hint = "What happened, and what did you expect?"),
                        ),
                    ) { body ->
                        vm.task {
                            vm.api.post(
                                "/contact/mine",
                                json(
                                    "subject" to body.getString("subject").take(160),
                                    "message" to body.getString("message").take(4000),
                                    "topic" to topic,
                                ),
                            )
                            vm.say("Message sent. We'll reply by email.")
                            mine.retry++
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Icon(Icons.Outlined.Edit, null); Spacer(Modifier.width(8.dp)); Text("Write a message") }

            RemoteContent(mine) { data ->
                val tickets = data.rows("messages")
                if (tickets.isNotEmpty()) {
                    SectionTitle("Your recent messages", null)
                    tickets.take(10).forEach { ticket ->
                        InfoCard(
                            ticket.text("subject", "Message"),
                            listOfNotNull(
                                ticket.text("status").takeIf { it.isNotBlank() },
                                relativeTime(ticket.text("created_at")),
                            ).joinToString(" · "),
                            leading = Icons.Outlined.MailOutline,
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    form?.let { FormDialog(it) { form = null } }
}

/* ---------------------------------------------------------------- help */

@Composable
fun HelpScreen(vm: AppViewModel) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Help") })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InfoCard("Getting started", "Upload with the + button in Files; everything syncs across your devices.", leading = Icons.Outlined.RocketLaunch)
            InfoCard("Resumable uploads", "Close the app mid-upload — the transfer picks up exactly where it stopped.", leading = Icons.Outlined.CloudUpload)
            InfoCard("Connected clouds", "Browse Google Drive, Dropbox, OneDrive, Box, S3 and more from one place.", leading = Icons.Outlined.CloudSync)
            InfoCard("Sharing safely", "Public links can expire, limit downloads and require a password.", leading = Icons.Outlined.Lock)
            InfoCard("Billing", "Google Play purchases and web subscriptions both release the same entitlements.", leading = Icons.Outlined.CreditCard)
            InfoCard(
                "Something broken?", "Contact support and include the error message.",
                leading = Icons.Outlined.BugReport, onClick = { vm.say("Open Contact support from the Account tab.") },
            )
            HorizontalDivider()
            Text(
                "API version ${vm.config.version} · ${vm.config.environment}. Everything in the app is served by the same documented API as the website.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
