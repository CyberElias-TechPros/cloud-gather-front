package com.cloudgather.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

@Composable
fun ProfileScreen(vm: AppViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val profile = user ?: org.json.JSONObject()
    var name by remember(profile) { mutableStateOf(profile.text("display_name")) }
    var timezone by remember(profile) { mutableStateOf(profile.text("timezone", java.util.TimeZone.getDefault().id)) }
    var website by remember(profile) { mutableStateOf(profile.text("website")) }
    var bio by remember(profile) { mutableStateOf(profile.text("bio")) }
    var company by remember(profile) { mutableStateOf(profile.text("company")) }
    var job by remember(profile) { mutableStateOf(profile.text("job_title")) }
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }

    val avatar = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.task {
            val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                ?: error("Could not read that image.")
            require(bytes.size <= 2 * 1024 * 1024) { "Avatar images are limited to 2 MB." }
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            require(mime.startsWith("image/")) { "Choose an image file." }
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", "avatar.${mime.substringAfter('/')}", bytes.toRequestBody(mime.toMediaType()))
                .build()
            vm.api.execute(vm.api.request("/profile/avatar", "POST", body)).use { vm.api.check(it) }
            vm.say("Avatar updated.")
            vm.refreshProfile()
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Profile") })
        val scroll = androidx.compose.foundation.rememberScrollState()
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                FilledTonalButton(onClick = { avatar.launch(arrayOf("image/*")) }) {
                    Icon(Icons.Outlined.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text("Change avatar")
                }
                Spacer(Modifier.width(8.dp))
                if (profile.text("avatar_url").isNotBlank()) {
                    TextButton(onClick = {
                        vm.task { vm.api.delete("/profile/avatar"); vm.refreshProfile() }
                    }) { Text("Remove") }
                }
            }
            OutlinedTextField(name, { name = it }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(profile.text("email"), { }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth(), enabled = false, singleLine = true,
                supportingText = { Text("Contact support to change your sign-in address.") })
            OutlinedTextField(job, { job = it }, label = { Text("Job title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(company, { company = it }, label = { Text("Company") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(website, { website = it }, label = { Text("Website") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(timezone, { timezone = it }, label = { Text("Timezone") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(bio, { bio = it }, label = { Text("Bio") }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6)
            Button(
                onClick = {
                    vm.task {
                        vm.api.patch(
                            "/profile",
                            json(
                                "display_name" to name, "job_title" to job, "company" to company,
                                "website" to website, "timezone" to timezone, "bio" to bio,
                            ),
                        )
                        vm.say("Profile saved.")
                        vm.refreshProfile()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save profile") }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            InfoCard(
                "Delete my account",
                "Your account is scheduled for deletion with a grace period. Sign in again to cancel.",
                leading = Icons.Outlined.PersonRemove,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                onClick = { confirmDelete = true },
            )
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            "Delete your account?",
            "Files, shares and connections are removed after the grace period. You can cancel by signing in again before then.",
            "Schedule deletion",
            onConfirm = {
                vm.task {
                    val result = vm.api.delete("/account")
                    vm.say("Account scheduled for deletion on ${prettyDate(result.optString("purge_at"))}.")
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}
