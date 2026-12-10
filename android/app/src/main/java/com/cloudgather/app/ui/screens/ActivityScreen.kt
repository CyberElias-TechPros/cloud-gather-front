package com.cloudgather.app.ui.screens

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
fun ActivityScreen(vm: AppViewModel) {
    val state = remote(vm, "/activity?limit=100")
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Activity") },
            actions = { IconButton(onClick = { state.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") } },
        )
        RemoteContent(state) { data ->
            val rows = data.rows("activity").map(ActivityItem::from)
            if (items.isEmpty()) {
                EmptyState("No activity yet", "Sign-ins, uploads and sharing events appear here for your review.", Icons.Outlined.History)
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(rows, key = { it.id }) { item ->
                        ListItem(
                            headlineContent = { Text(item.action.replace('.', ' ').replaceFirstChar(Char::uppercase), maxLines = 1) },
                            supportingContent = {
                                Text(
                                    listOfNotNull(
                                        item.target.takeIf { it.isNotBlank() },
                                        item.ip.takeIf { it.isNotBlank() },
                                        relativeTime(item.createdAt),
                                    ).joinToString(" · "),
                                    maxLines = 2,
                                )
                            },
                            leadingContent = {
                                Icon(
                                    when {
                                        item.action.startsWith("user.login") -> Icons.Outlined.Login
                                        item.action.startsWith("user") -> Icons.Outlined.Person
                                        item.action.startsWith("file") -> Icons.Outlined.Description
                                        item.action.startsWith("share") || item.action.startsWith("link") -> Icons.Outlined.Share
                                        item.action.startsWith("provider") -> Icons.Outlined.Cloud
                                        item.action.startsWith("billing") -> Icons.Outlined.CreditCard
                                        else -> Icons.Outlined.Timeline
                                    },
                                    null,
                                    tint = if (item.severity == "critical") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
