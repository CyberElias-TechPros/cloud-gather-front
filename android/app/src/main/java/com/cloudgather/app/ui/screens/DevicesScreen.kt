package com.cloudgather.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*

/**
 * Devices registered for push notifications. FCM delivery itself is opt-in
 * and requires a Firebase project; without one the screen still manages the
 * registered devices and explains exactly what is missing.
 */
@Composable
fun DevicesScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val state = remote(vm, "/devices")
    val integrations = remote(vm, "/integrations")
    var pushAllowed by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var showRegister by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<DeviceRecord?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pushAllowed = granted
        if (granted) showRegister = true else vm.say("Notifications stay off until you allow them in system settings.")
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Devices & notifications") },
            actions = { IconButton(onClick = { state.retry++; integrations.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") } },
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item {
                val pushReady = integrations.data?.optJSONObject("integrations")?.optBoolean("push") == true
                InfoCard(
                    if (pushReady) "Push notifications are available" else "Push notifications aren't configured",
                    if (pushReady) "Register this phone to receive security and sharing alerts even when the app is closed."
                    else "This server has no FCM key, so no push messages can be delivered. Everything else in the app still works.",
                    leading = if (pushReady) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                    containerColor = if (pushReady) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                )
            }
            item { SectionTitle("Registered devices", "Each device keeps its own token") }

            // Read the rows here (a plain LazyListScope call), then emit items.
            when {
                state.data == null && state.loading -> item {
                    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.error != null -> item { ErrorState(state.error!!) { state.retry++ } }
                else -> {
                    val devices = state.data?.rows("devices").orEmpty().map(DeviceRecord::from)
                    if (devices.isEmpty()) {
                        item { EmptyState("No devices yet", "Register this phone to receive alerts on your lock screen.", Icons.Outlined.Smartphone) }
                    }
                    devices.forEach { device ->
                        item(key = device.id) {
                            ListItem(
                                headlineContent = { Text(device.name) },
                                supportingContent = {
                                    Text(
                                        listOfNotNull(
                                            "Android",
                                            device.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                                            if (device.push) "push on" else "push off",
                                            device.lastSeen.takeIf { it.isNotBlank() }?.let { "seen ${relativeTime(it)}" },
                                        ).joinToString(" · "),
                                    )
                                },
                                leadingContent = { Icon(Icons.Outlined.Smartphone, null) },
                                trailingContent = {
                                    IconButton(onClick = { confirmRemove = device }) { Icon(Icons.Outlined.PhonelinkErase, "Remove") }
                                },
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        if (pushAllowed) showRegister = true
                        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else showRegister = true
                    },
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Register this device") }
            }

            item {
                OutlinedButton(
                    onClick = {
                        vm.task {
                            val result = vm.api.post("/devices/test")
                            vm.say("Test notification queued for ${result.optInt("sent", 0)} device(s).")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) { Icon(Icons.Outlined.Campaign, null); Spacer(Modifier.width(8.dp)); Text("Send a test notification") }
            }

            item {
                SectionTitle("How push works here", null)
            }
            item {
                Text(
                    "CloudGather stores a push token per device, never a phone number or hardware identifier. " +
                        "Tokens are removed when you sign out or delete the device here. Notifications can be muted per category in Preferences.",
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showRegister) {
        val form = Form(
            "Register this device",
            listOf(
                Field("device_name", "Device name", "${Build.MANUFACTURER} ${Build.MODEL}".trim()),
                Field("token", "Push token", hint = "Paste the FCM registration token issued to this app"),
            ),
            message = "The token is sent over HTTPS and stored against your account only.",
        ) { body ->
            showRegister = false
            vm.task {
                vm.api.post(
                    "/devices",
                    json(
                        "token" to body.getString("token"),
                        "device_name" to body.getString("device_name"),
                        "app_version" to com.cloudgather.app.BuildConfig.VERSION_NAME,
                    ),
                )
                vm.say("Device registered.")
                state.retry++
            }
        }
        FormDialog(form) { showRegister = false }
    }

    confirmRemove?.let { device ->
        ConfirmDialog(
            "Remove ${device.name}?",
            "This device stops receiving notifications immediately. You can register it again at any time.",
            "Remove device",
            onConfirm = {
                vm.task {
                    vm.api.delete("/devices/${android.net.Uri.encode(device.id)}")
                    state.retry++
                }
            },
            onDismiss = { confirmRemove = null },
        )
    }
}
