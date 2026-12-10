package com.cloudgather.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*

@Composable
fun SecurityScreen(vm: AppViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val sessions = remote(vm, "/auth/sessions")
    val identities = remote(vm, "/auth/identities")
    var setup by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var disable2fa by remember { mutableStateOf(false) }
    var changePassword by remember { mutableStateOf(false) }
    var signOutAll by remember { mutableStateOf(false) }
    var revealCodes by remember { mutableStateOf<String?>(null) }
    val profile = user ?: org.json.JSONObject()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Security") })
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item {
                SectionTitle("Password", "Use a long, unique password")
                InfoCard(
                    "Change password",
                    "Changing it signs out every other session.",
                    leading = Icons.Outlined.Lock,
                    onClick = { changePassword = true },
                )
            }
            item {
                Spacer(Modifier.height(8.dp))
                SectionTitle("Two-factor authentication", "Time-based codes from any authenticator app")
                val enabled = profile.flag("two_factor_enabled")
                InfoCard(
                    if (enabled) "Authenticator is on" else "Authenticator is off",
                    if (enabled) "Codes are required at every new sign-in." else "Add a second step so a stolen password isn't enough.",
                    leading = Icons.Outlined.VerifiedUser,
                    onClick = {
                        if (enabled) disable2fa = true
                        else vm.task {
                            setup = vm.api.post("/auth/2fa/setup")
                        }
                    },
                )
                if (enabled) {
                    TextButton(onClick = {
                        vm.task {
                            val result = vm.api.post("/auth/2fa/recovery-codes")
                            revealCodes = result.optJSONArray("codes")?.let { array ->
                                (0 until array.length()).joinToString("\n") { array.getString(it) }
                            }
                        }
                    }) { Text("Regenerate recovery codes") }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                SectionTitle("Social sign-in", "Linked sign-in identities")
            }
            RemoteContent(identities) { data ->
                val list = data.rows("identities")
                if (list.isEmpty()) {
                    item {
                        Text(
                            "No social accounts linked. Sign in with Google, GitHub or Microsoft from the sign-in screen and we'll link them automatically.",
                            Modifier.padding(horizontal = 16.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(list, key = { it.text("id") }) { identity ->
                        ListItem(
                            headlineContent = { Text(identity.text("provider").replaceFirstChar(Char::uppercase)) },
                            supportingContent = { Text(identity.text("email", "linked")) },
                            leadingContent = { Icon(Icons.Outlined.Link, null) },
                            trailingContent = {
                                TextButton(onClick = {
                                    vm.task {
                                        vm.api.delete("/auth/identities/${Uri.encode(identity.text("id"))}")
                                        identities.retry++
                                    }
                                }) { Text("Unlink") }
                            },
                        )
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                SectionTitle("Active sessions", "${vm.config.environment} sign-ins across devices") {
                    TextButton(onClick = { signOutAll = true }) { Text("Sign out all") }
                }
            }
            RemoteContent(sessions) { data ->
                val list = data.rows("sessions").map(SessionItem::from)
                items(list, key = { it.id }) { session ->
                    ListItem(
                        headlineContent = { Text(session.device.ifBlank { session.browser.substringBefore(' ') }.ifBlank { "Unknown device" }, maxLines = 1) },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    session.location.takeIf { it.isNotBlank() } ?: session.ip.takeIf { it.isNotBlank() },
                                    session.lastSeen.takeIf { it.isNotBlank() }?.let { relativeTime(it) },
                                    if (session.current) "this device" else null,
                                ).joinToString(" · "),
                                maxLines = 2,
                            )
                        },
                        leadingContent = { Icon(if (session.current) Icons.Outlined.Smartphone else Icons.Outlined.DevicesOther, null) },
                        trailingContent = {
                            if (!session.current) {
                                TextButton(onClick = {
                                    vm.task {
                                        vm.api.delete("/auth/sessions/${Uri.encode(session.id)}")
                                        sessions.retry++
                                    }
                                }) { Text("Revoke") }
                            } else StatusPill("This device", "success")
                        },
                    )
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                SectionTitle("Danger zone")
                InfoCard(
                    "Sign out everywhere",
                    "Revokes every session except none — you'll sign in again on this phone.",
                    leading = Icons.Outlined.Logout,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    onClick = { signOutAll = true },
                )
            }
        }
    }

    if (changePassword) {
        FormDialog(
            Form(
                "Change password",
                listOf(
                    Field("currentPassword", "Current password", type = "password"),
                    Field("password", "New password", type = "password", hint = "At least ${vm.config.passwordMinLength} characters"),
                ),
                message = "All other sessions are revoked after the change.",
            ) { body ->
                vm.task {
                    vm.api.patch("/auth/password", json("currentPassword" to body.getString("currentPassword"), "password" to body.getString("password")))
                    vm.say("Password updated. All other sessions were signed out.")
                    sessions.retry++
                }
            },
        ) { changePassword = false }
    }

    setup?.let { payload ->
        var code by remember(payload) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { setup = null },
            icon = { Icon(Icons.Outlined.QrCode2, null) },
            title = { Text("Set up two-factor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. Add this secret to your authenticator app:")
                    SelectionContainerText(payload.text("secret"))
                    Text("2. Enter the 6-digit code it shows:")
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("Code") }, singleLine = true)
                    val uri = payload.text("otpauth_url", payload.text("uri"))
                    if (uri.isNotBlank()) Text(uri, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = code.length == 6, onClick = {
                    vm.task {
                        vm.api.post("/auth/2fa/enable", json("code" to code))
                        vm.say("Two-factor authentication is on.")
                        setup = null
                        vm.refreshProfile()
                    }
                }) { Text("Enable") }
            },
            dismissButton = { TextButton(onClick = { setup = null }) { Text("Cancel") } },
        )
    }

    if (disable2fa) {
        FormDialog(
            Form(
                "Turn off two-factor",
                listOf(Field("password", "Current password", type = "password")),
                message = "This makes your account easier to break into. Only do this if you've lost your authenticator.",
                confirm = "Turn off",
                destructive = true,
            ) { body ->
                vm.task {
                    vm.api.post("/auth/2fa/disable", json("password" to body.getString("password")))
                    vm.say("Two-factor authentication is off.")
                    vm.refreshProfile()
                }
            },
        ) { disable2fa = false }
    }

    if (signOutAll) {
        ConfirmDialog(
            "Sign out everywhere?",
            "Every session, including this phone, is revoked immediately.",
            "Sign out all",
            onConfirm = {
                vm.task {
                    runCatching { vm.api.post("/auth/logout-all") }
                    vm.clearSession()
                }
            },
            onDismiss = { signOutAll = false },
        )
    }
    revealCodes?.let { codes ->
        RevealDialog("Recovery codes — store them offline", codes) { revealCodes = null }
    }
}

@Composable
private fun SelectionContainerText(value: String) {
    androidx.compose.foundation.text.selection.SelectionContainer {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(value, Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
