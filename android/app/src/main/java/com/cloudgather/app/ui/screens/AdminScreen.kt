package com.cloudgather.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*
import org.json.JSONObject

/**
 * Essential administrator tools on mobile: headline metrics, user search and
 * guardrails for plan/role/status, plus broadcast announcements and the cron
 * trigger. Destructive controls stay on the web console.
 */
@Composable
fun AdminScreen(vm: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val stats = remote(vm, "/admin/stats")
    var query by remember { mutableStateOf("") }
    var usersPath by remember { mutableStateOf("/admin/users?limit=50") }
    val users = remote(vm, usersPath)
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    var broadcast by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Admin") },
            actions = {
                IconButton(onClick = { vm.task { vm.api.post("/admin/cron/run"); vm.say("Maintenance task queued.") } }) {
                    Icon(Icons.Outlined.PlayArrow, "Run maintenance")
                }
                IconButton(onClick = { stats.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") }
            },
        )
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Overview") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Users") })
        }
        if (tab == 0) {
            RemoteContent(stats) { data ->
                val users = data.optInt("userCount", data.optInt("users"))
                val files = data.optInt("fileCount", data.optInt("files"))
                val providers = data.optInt("providerCount", data.optInt("providers"))
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatCard("$users", "Accounts", Modifier.weight(1f))
                            StatCard("$files", "Files", Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatCard("$providers", "Clouds", Modifier.weight(1f))
                            StatCard(formatBytes(data.optLong("storageBytes", data.optLong("storage_size"))), "Stored", Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
                        }
                    }
                    item {
                        InfoCard(
                            "System status", "Health, cron and maintenance controls stay available here.",
                            leading = Icons.Outlined.MonitorHeart,
                            onClick = { vm.task { vm.api.post("/admin/cron/run"); vm.say("Cron task queued.") } },
                        )
                    }
                    item {
                        InfoCard(
                            "Broadcast an announcement", "Send a banner to every account.",
                            leading = Icons.Outlined.Campaign, onClick = { broadcast = true },
                        )
                    }
                    item {
                        SectionTitle("Recent activity", "Latest system events")
                    }
                    items(data.rows("recentActivities").take(20), key = { it.text("id", it.toString().take(8)) }) { row ->
                        ListItem(
                            headlineContent = { Text(row.text("action").replace('.', ' ')) },
                            supportingContent = { Text(relativeTime(row.text("created_at"))) },
                            leadingContent = { Icon(Icons.Outlined.Timeline, null) },
                        )
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                OutlinedTextField(
                    query, { query = it },
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    label = { Text("Search users by email or name") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = {
                            usersPath = "/admin/users?limit=50" + (query.takeIf { it.isNotBlank() }?.let { "&search=${Uri.encode(it)}" } ?: "")
                        }) { Icon(Icons.Outlined.Search, "Search") }
                    },
                )
                RemoteContent(users) { data ->
                    val list = data.rows("users")
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(list, key = { it.text("id") }) { user ->
                            ListItem(
                                headlineContent = { Text(user.text("email"), maxLines = 1) },
                                supportingContent = {
                                    Text(
                                        listOf(
                                            user.text("role", "user"),
                                            user.text("plan", "free"),
                                            user.text("status", "active"),
                                        ).joinToString(" · "),
                                    )
                                },
                                leadingContent = { Icon(if (user.text("role") == "admin") Icons.Outlined.AdminPanelSettings else Icons.Outlined.Person, null) },
                                trailingContent = { TextButton(onClick = { selected = user }) { Text("Manage") } },
                            )
                        }
                    }
                }
            }
        }
    }

    selected?.let { user ->
        var role by remember(user) { mutableStateOf(user.text("role", "user")) }
        var status by remember(user) { mutableStateOf(user.text("status", "active")) }
        var plan by remember(user) { mutableStateOf(user.text("plan", "free")) }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(user.text("email"), maxLines = 1) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Role", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("user", "admin").forEach { option ->
                            FilterChip(selected = role == option, onClick = { role = option }, label = { Text(option) })
                        }
                    }
                    Text("Status", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("active", "suspended").forEach { option ->
                            FilterChip(selected = status == option, onClick = { status = option }, label = { Text(option) })
                        }
                    }
                    Text("Plan", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("free", "pro", "team", "enterprise").forEach { option ->
                            FilterChip(selected = plan == option, onClick = { plan = option }, label = { Text(option) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = user.text("id")
                    selected = null
                    vm.task {
                        vm.api.patch("/admin/users/${Uri.encode(id)}", json("role" to role, "status" to status, "plan" to plan))
                        vm.say("User updated.")
                        users.retry++
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val id = user.text("id")
                        selected = null
                        vm.task { vm.api.post("/admin/users/${Uri.encode(id)}/sessions/revoke"); vm.say("Sessions revoked.") }
                    }) { Text("Revoke sessions") }
                    TextButton(onClick = { selected = null }) { Text("Cancel") }
                }
            },
        )
    }

    if (broadcast) {
        FormDialog(
            Form(
                "Broadcast announcement",
                listOf(
                    Field("title", "Title"),
                    Field("body", "Message", type = "multiline"),
                    Field("published", "Publish immediately", "true", type = "boolean", required = false),
                ),
            ) { body ->
                vm.task {
                    vm.api.post(
                        "/admin/announcements",
                        json(
                            "title" to body.getString("title").take(120),
                            "body" to body.getString("body").take(1000),
                            "published" to (body.opt("published") == true),
                        ),
                    )
                    vm.say("Announcement created.")
                }
            },
        ) { broadcast = false }
    }
}
