package com.cloudgather.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cloudgather.app.data.*
import com.cloudgather.app.transfer.CameraUploadWorker
import com.cloudgather.app.ui.*
import org.json.JSONObject

/**
 * Appearance, behaviour and notification preferences. Every switch maps to a
 * documented key: interface preferences use PATCH /preferences, while
 * server-owned notification toggles use PATCH /notifications/preferences.
 */
@Composable
fun PreferencesScreen(vm: AppViewModel) {
    val prefs = remote(vm, "/preferences")
    var theme by remember { mutableStateOf(vm.prefs.theme) }
    var dynamic by remember { mutableStateOf(vm.prefs.dynamicColor) }
    var cameraUpload by remember { mutableStateOf(vm.prefs.cameraUpload) }
    var compact by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Preferences") },
            actions = { IconButton(onClick = { prefs.retry++ }) { Icon(Icons.Outlined.Refresh, "Refresh") } },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            SectionTitle("Appearance", "Applies to this device only")
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system", "light", "dark").forEach { option ->
                        FilterChip(
                            selected = theme == option,
                            onClick = {
                                theme = option
                                vm.prefs.theme = option
                                vm.say("Appearance saved. Restart the app to apply it everywhere.")
                            },
                            label = { Text(option.replaceFirstChar(Char::uppercase)) },
                            leadingIcon = if (theme == option) {
                                { Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) }
                            } else {
                                null
                            },
                        )
                    }
                }
                SwitchRow("Dynamic colour", "Use the wallpaper palette on Android 12+", dynamic) {
                    dynamic = it
                    vm.prefs.dynamicColor = it
                    vm.say("Dynamic colour takes effect after a restart.")
                }
                SwitchRow("Compact file rows", "Show more files per screen", compact) {
                    compact = it
                    vm.task { vm.api.patch("/preferences", json("compact_rows" to it)) }
                }
            }

            SectionTitle("Uploads", null)
            SwitchRow(
                "Auto-upload camera photos",
                "New photos and videos upload over Wi-Fi only, at most 25 per run",
                cameraUpload,
            ) { enabled ->
                cameraUpload = enabled
                vm.prefs.cameraUpload = enabled
                val context = androidx.compose.ui.platform.LocalContext.current
                if (enabled) {
                    CameraUploadWorker.schedule(context)
                    vm.say("Camera backup is on. It runs on Wi-Fi only.")
                } else {
                    CameraUploadWorker.cancel(context)
                    vm.say("Camera backup is off.")
                }
            }

            SectionTitle("Notifications", "Email and in-app delivery")
            RemoteContent(prefs) { data ->
                val notifications = data.optJSONObject("notifications") ?: JSONObject()
                NotificationSwitch(vm, notifications, "emailSecurityAlerts", "Security alert emails", "Sign-ins, password and two-factor changes", prefs)
                NotificationSwitch(vm, notifications, "emailSharing", "Sharing emails", "New shares and link activity", prefs)
                NotificationSwitch(vm, notifications, "emailStorageAlerts", "Storage warning emails", "When you approach your plan limit", prefs)
                NotificationSwitch(vm, notifications, "emailBilling", "Billing receipts", "Payment confirmations and renewal reminders", prefs)
                NotificationSwitch(vm, notifications, "emailWeeklyDigest", "Weekly digest", "A short summary of account activity", prefs)
                NotificationSwitch(vm, notifications, "emailProductUpdates", "Product updates", "Occasional news about new features", prefs)
                NotificationSwitch(vm, notifications, "inAppAll", "In-app notifications", "Show alerts inside CloudGather", prefs)
            }

            SectionTitle("Sync & offline", null)
            InfoCard(
                "Use mobile data",
                "Transfers currently wait for any connection. Restrict to Wi-Fi in the Transfers screen when you need to.",
                leading = Icons.Outlined.SignalCellularAlt,
            )

            Spacer(Modifier.height(24.dp))
            Text(
                "Interface preferences live on your account and follow you across devices. Notification preferences are delivered by email and in-app; push requires a registered device.",
                Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SwitchRow(label: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = if (description.isBlank()) null else ({ Text(description) }),
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

@Composable
private fun NotificationSwitch(vm: AppViewModel, current: JSONObject, key: String, label: String, description: String, state: RemoteState) {
    var checked by remember(current, key) { mutableStateOf(current.opt(key) != false && current.opt(key) != 0) }
    SwitchRow(label, description, checked) { value ->
        checked = value
        vm.task {
            vm.api.patch("/notifications/preferences", json(key to value))
            state.retry++
        }
    }
}
