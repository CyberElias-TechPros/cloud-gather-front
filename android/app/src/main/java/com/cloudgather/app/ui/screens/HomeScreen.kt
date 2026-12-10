package com.cloudgather.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*
import org.json.JSONObject

@Composable
fun HomeScreen(vm: AppViewModel, go: (String) -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val unread by vm.unread.collectAsStateWithLifecycle()
    val state = remote(vm, "/dashboard")

    RemoteContent(state) { data ->
        val entitlements = data.optJSONObject("entitlements") ?: JSONObject()
        val limits = entitlements.optJSONObject("limits") ?: JSONObject()
        val usage = entitlements.optJSONObject("usage") ?: JSONObject()
        val plan = entitlements.text("plan", "free")
        val used = usage.optLong("storageBytes")
        val limit = limits.optLong("storageBytes")
        val recent = (data.rows("recent_files") + data.rows("recent")).map(CloudFile::from)
        val serverUser = data.optJSONObject("user") ?: user ?: JSONObject()
        val name = serverUser.text("display_name", serverUser.text("email").substringBefore('@'))
        val hour = java.time.LocalTime.now().hour
        val greeting = when {
            hour < 12 -> "Good morning"
            hour < 18 -> "Good afternoon"
            else -> "Good evening"
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("$greeting,", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(name.ifBlank { "there" }, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { go(Routes.NOTIFICATIONS) }) {
                        if (unread > 0) {
                            BadgedBox(badge = { Badge { Text(if (unread > 99) "99+" else "$unread") } }) { Icon(Icons.Outlined.Notifications, "Notifications") }
                        } else Icon(Icons.Outlined.Notifications, "Notifications")
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Your storage", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                Text(
                                    if (limit > 0) "${formatBytes(used)} of ${formatBytes(limit)}" else formatBytes(used),
                                    style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            StatusPill(plan.replaceFirstChar(Char::uppercase) + " plan", if (plan == "free") "info" else "success")
                        }
                        LabelledProgress(used, limit)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { go(Routes.STORAGE) }, modifier = Modifier.weight(1f)) { Text("Storage") }
                            FilledTonalButton(onClick = { go(Routes.BILLING) }, modifier = Modifier.weight(1f)) {
                                Text(if (plan == "free") "Upgrade" else "Plan")
                            }
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickAction("Upload", Icons.Outlined.UploadFile, Modifier.weight(1f)) { go(Destination.Files.route) }
                    QuickAction("Folder", Icons.Outlined.CreateNewFolder, Modifier.weight(1f)) { go(Destination.Files.route) }
                    QuickAction("Shares", Icons.Outlined.Share, Modifier.weight(1f)) { go(Routes.SHARED) }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickAction("Providers", Icons.Outlined.CloudSync, Modifier.weight(1f)) { go(Routes.PROVIDERS) }
                    QuickAction("Trash", Icons.Outlined.Delete, Modifier.weight(1f)) { go(Routes.TRASH) }
                    QuickAction("Devices", Icons.Outlined.Smartphone, Modifier.weight(1f)) { go(Routes.DEVICES) }
                }
            }

            if (recent.isNotEmpty()) {
                item {
                    SectionTitle("Recent files", "Jump back in") {
                        TextButton(onClick = { go(Destination.Files.route) }) { Text("See all") }
                    }
                }
                items(recent.take(8), key = { it.id }) { file ->
                    FileRow(file, onClick = { go(Destination.Files.route) })
                }
            }

            if (usage.optInt("providerCount") == 0) {
                item {
                    InfoCard(
                        "Connect your clouds",
                        "Link Google Drive, Dropbox, OneDrive and more. Browse and import everything from one place.",
                        onClick = { go(Routes.PROVIDERS) }, leading = Icons.Outlined.AddLink,
                    )
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun QuickAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(
        modifier.clickable(onClick = onClick), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
