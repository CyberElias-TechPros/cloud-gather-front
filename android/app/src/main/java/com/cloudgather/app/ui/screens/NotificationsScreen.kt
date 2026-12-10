package com.cloudgather.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*

@Composable
fun NotificationsScreen(vm: AppViewModel) {
    val state = remote(vm, "/notifications?limit=100")
    val context = LocalContext.current
    val unread by vm.unread.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(if (unread > 0) "Notifications · $unread new" else "Notifications") },
            actions = {
                if (unread > 0) {
                    TextButton(onClick = {
                        vm.task {
                            vm.api.post("/notifications/read-all")
                            vm.setUnread(0)
                            state.retry++
                        }
                    }) { Text("Mark all read") }
                }
                IconButton(onClick = { state.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") }
            },
        )
        RemoteContent(state) { data ->
            val rows = data.rows("notifications").map(NotificationRecord::from)
            if (items.isEmpty()) {
                EmptyState("No notifications", "Security alerts, sharing updates and storage warnings land here.", Icons.Outlined.NotificationsNone)
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(rows, key = { it.id }) { item ->
                        NotificationRow(
                            vm, item, state,
                            onClick = {
                                if (item.unread) {
                                    vm.task {
                                        vm.api.post("/notifications/${Uri.encode(item.id)}/read")
                                        state.retry++
                                        vm.refreshUnread()
                                    }
                                }
                                if (item.link.isNotBlank()) {
                                    val base = vm.api.baseUrl.toString().removeSuffix("/api").trimEnd('/')
                                    if (item.link.startsWith("https://") || item.link.startsWith("http://")) browser(context, item.link)
                                    else browser(context, base + (if (item.link.startsWith("/")) "" else "/") + item.link)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(vm: AppViewModel, item: NotificationRecord, state: RemoteState, onClick: () -> Unit) {
    val (icon, tint) = when {
        item.type.startsWith("security") -> Icons.Outlined.Security to MaterialTheme.colorScheme.tertiary
        item.type.startsWith("storage") -> Icons.Outlined.PieChart to MaterialTheme.colorScheme.primary
        item.type.startsWith("sharing") || item.type.startsWith("share") -> Icons.Outlined.Share to MaterialTheme.colorScheme.primary
        item.type.startsWith("billing") -> Icons.Outlined.CreditCard to MaterialTheme.colorScheme.secondary
        else -> Icons.Outlined.Notifications to MaterialTheme.colorScheme.onSurfaceVariant
    }
    ListItem(
        headlineContent = { Text(item.title, maxLines = 2) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (item.body.isNotBlank()) Text(item.body, maxLines = 3)
                Text(relativeTime(item.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        leadingContent = {
            BadgedBox(badge = { if (item.unread) Badge() }) { Icon(icon, null, tint = tint) }
        },
        trailingContent = {
            IconButton(onClick = { vm.task { vm.api.delete("/notifications/${Uri.encode(item.id)}"); state.retry++ } }) {
                Icon(Icons.Outlined.Close, "Dismiss")
            }
        },
        colors = if (item.unread) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)) else ListItemDefaults.colors(),
        modifier = Modifier.clickable(onClick = onClick),
    )
    HorizontalDivider()
}
