package com.cloudgather.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudgather.app.BuildConfig
import com.cloudgather.app.data.*
import com.cloudgather.app.ui.*
import org.json.JSONObject

@Composable
fun AccountScreen(vm: AppViewModel, go: (String) -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val unread by vm.unread.collectAsStateWithLifecycle()
    var confirmSignOut by remember { mutableStateOf(false) }
    val profile = user ?: JSONObject()
    val name = profile.text("display_name", profile.text("email").substringBefore('@'))
    val role = profile.text("role", "user")
    val plan = profile.text("plan", "free")

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.size(64.dp).clip(CircleShape), color = MaterialTheme.colorScheme.primaryContainer) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        name.take(1).uppercase().ifBlank { "?" },
                        style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(name.ifBlank { "Account" }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(profile.text("email"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    StatusPill(plan.replaceFirstChar(Char::uppercase), if (plan == "free") "info" else "success")
                    if (role == "admin") StatusPill("Admin", "warning")
                    if (!profile.flag("email_verified")) StatusPill("Verify email", "warning")
                }
            }
            IconButton(onClick = { go(Routes.PROFILE) }) { Icon(Icons.Outlined.Edit, "Edit profile") }
        }

        if (!profile.flag("email_verified")) {
            Spacer(Modifier.height(12.dp))
            InfoCard(
                "Verify your email",
                "Confirm ${profile.text("email")} to secure account recovery and notifications.",
                leading = Icons.Outlined.MarkEmailUnread,
                onClick = {
                    vm.task {
                        vm.api.post("/auth/email/verify/send")
                        vm.say("Verification email sent.")
                    }
                },
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionTitle("Files & sharing")
        MenuItem(if (unread > 0) "Notifications · $unread new" else "Notifications", Icons.Outlined.Notifications, if (unread > 0) "warning" else null) { go(Routes.NOTIFICATIONS) }
        MenuItem("Shared by me & with me", Icons.Outlined.Share) { go(Routes.SHARED) }
        MenuItem("Connected clouds", Icons.Outlined.CloudSync) { go(Routes.PROVIDERS) }
        MenuItem("Trash", Icons.Outlined.Delete) { go(Routes.TRASH) }
        MenuItem("Storage & usage", Icons.Outlined.PieChart) { go(Routes.STORAGE) }

        Spacer(Modifier.height(16.dp))
        SectionTitle("Account")
        MenuItem("Plan & billing", Icons.Outlined.CreditCard) { go(Routes.BILLING) }
        MenuItem("Security", Icons.Outlined.Security) { go(Routes.SECURITY) }
        MenuItem("Devices & notifications", Icons.Outlined.Smartphone) { go(Routes.DEVICES) }
        MenuItem("Appearance & preferences", Icons.Outlined.Tune) { go(Routes.PREFERENCES) }
        MenuItem("Activity log", Icons.Outlined.History) { go(Routes.ACTIVITY) }
        MenuItem("API keys", Icons.Outlined.VpnKey) { go(Routes.API_KEYS) }
        if (role == "admin") MenuItem("Admin console", Icons.Outlined.AdminPanelSettings, "warning") { go(Routes.ADMIN) }

        Spacer(Modifier.height(16.dp))
        SectionTitle("More")
        MenuItem("Help & feedback", Icons.Outlined.HelpOutline) { go(Routes.HELP) }
        MenuItem("Blog", Icons.Outlined.Article) { go(Routes.BLOG) }
        MenuItem("Contact support", Icons.Outlined.MailOutline) { go(Routes.CONTACT) }

        Spacer(Modifier.height(20.dp))
        OutlinedButton(
            onClick = { confirmSignOut = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Icon(Icons.Outlined.Logout, null)
            Spacer(Modifier.width(8.dp))
            Text("Sign out")
        }
        Text(
            "CloudGather ${BuildConfig.VERSION_NAME} · ${vm.config.environment}",
            Modifier.fillMaxWidth().padding(vertical = 16.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
    }

    if (confirmSignOut) {
        ConfirmDialog(
            title = "Sign out?",
            message = "Queued transfers for this account are cancelled and your encrypted session is removed from this device.",
            confirm = "Sign out",
            onConfirm = { vm.signOut() },
            onDismiss = { confirmSignOut = false },
        )
    }
}

@Composable
fun MenuItem(label: String, icon: ImageVector, tone: String? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = {
            Icon(
                icon, null,
                tint = when (tone) {
                    "warning" -> MaterialTheme.colorScheme.tertiary
                    "error" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.outline) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
