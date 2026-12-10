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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*

/** Email shares (sent and received) plus public links, in one place. */
@Composable
fun SharesScreen(vm: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val sent = remote(vm, "/shares/sent")
    val received = remote(vm, "/shares/received")
    val links = remote(vm, "/links")
    val context = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Sharing") },
            actions = {
                IconButton(onClick = { sent.retry++; received.retry++; links.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") }
            },
        )
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Shared by me") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("With me") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Public links") })
        }
        when (tab) {
            0 -> RemoteContent(sent) { data ->
                val rows = data.rows("shares").map(ShareRecord::from)
                if (rows.isEmpty()) EmptyState("Nothing shared yet", "Share a file with a teammate by email and it appears here.", Icons.Outlined.Share)
                else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(rows, key = { it.id }) { share ->
                        ShareCard(vm, share, sent)
                    }
                }
            }
            1 -> RemoteContent(received) { data ->
                val rows = data.rows("shares").map(ShareRecord::from)
                if (rows.isEmpty()) EmptyState("Nothing shared with you", "Files other people share with your email address appear here.", Icons.Outlined.Inbox)
                else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(rows, key = { it.id }) { share ->
                        ShareCard(vm, share, received, receivedItem = true)
                    }
                }
            }
            else -> RemoteContent(links) { data ->
                val rows = data.rows("links").map(LinkRecord::from)
                if (rows.isEmpty()) EmptyState("No public links", "Create a link from any file's menu to share it without an account.", Icons.Outlined.Link)
                else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(rows, key = { it.id }) { link ->
                        ListItem(
                            headlineContent = { Text(link.label, maxLines = 1) },
                            supportingContent = {
                                Text(
                                    listOfNotNull(
                                        if (link.revokedAt.isNotBlank()) "Revoked" else "Active",
                                        "${link.downloads}${if (link.maxDownloads > 0) " of ${link.maxDownloads}" else ""} downloads",
                                        link.expiresAt.takeIf { it.isNotBlank() }?.let { "expires ${prettyDate(it)}" },
                                        if (link.passwordProtected) "password protected" else null,
                                    ).joinToString(" · "),
                                    maxLines = 2,
                                )
                            },
                            leadingContent = { Icon(Icons.Outlined.Link, null) },
                            trailingContent = {
                                Row {
                                    IconButton(onClick = { link.url.takeIf { it.isNotBlank() }?.let { shareText(context, it) } }) {
                                        Icon(Icons.Outlined.IosShare, "Share")
                                    }
                                    IconButton(onClick = {
                                        vm.task {
                                            vm.api.delete("/links/${Uri.encode(link.id)}")
                                            links.retry++
                                        }
                                    }) { Icon(Icons.Outlined.LinkOff, "Revoke") }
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
private fun ShareCard(vm: AppViewModel, share: ShareRecord, state: RemoteState, receivedItem: Boolean = false) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(share.filename, maxLines = 1) },
        supportingContent = {
            Text(
                listOfNotNull(
                    if (receivedItem) "from ${share.owner}" else share.recipient,
                    share.permission,
                    if (share.revokedAt.isNotBlank()) "revoked" else null,
                    share.expiresAt.takeIf { it.isNotBlank() }?.let { "expires ${prettyDate(it)}" },
                ).joinToString(" · "),
                maxLines = 2,
            )
        },
        leadingContent = { Icon(if (receivedItem) Icons.Outlined.Inbox else Icons.Outlined.Share, null) },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Actions") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Change permission") },
                        onClick = {
                            menu = false
                            vm.task {
                                vm.api.patch("/shares/${Uri.encode(share.id)}", json("permission" to if (share.permission == "view") "edit" else "view"))
                                state.retry++
                            }
                        },
                        leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Revoke access", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menu = false
                            vm.task {
                                vm.api.delete("/shares/${Uri.encode(share.id)}")
                                state.retry++
                            }
                        },
                        leadingIcon = { Icon(Icons.Outlined.Block, null) },
                    )
                }
            }
        },
    )
}
