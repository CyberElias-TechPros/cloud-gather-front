package com.cloudgather.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudgather.app.data.AppViewModel
import com.cloudgather.app.ui.BusyBar
import com.cloudgather.app.ui.browser

@Composable
fun SplashScreen() {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.primary) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Outlined.Cloud, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.height(16.dp))
            Text("CloudGather", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.height(24.dp))
            CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
fun MaintenanceScreen(message: String, onRetry: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Outlined.Build, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.height(16.dp))
            Text("We’ll be right back", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(message.ifBlank { "CloudGather is undergoing maintenance." }, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onRetry) { Text("Check again") }
        }
    }
}

@Composable
fun AuthScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val config = vm.config
    val challenge by vm.challenge.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf("login") } // login | register | forgot
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    var forgotDone by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            BusyBar(vm)
            Spacer(Modifier.height(32.dp))
            Icon(Icons.Outlined.Cloud, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
            Text("CloudGather", style = MaterialTheme.typography.headlineLarge)
            Text(
                when {
                    challenge != null -> "Two-factor verification"
                    mode == "register" -> "Create your account"
                    mode == "forgot" -> "Passwordless recovery"
                    else -> "All your clouds in one place."
                },
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (challenge != null) {
                OutlinedTextField(
                    code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("6-digit code") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                )
                Button(onClick = { vm.authenticate(email, password, null, code) }, enabled = code.length >= 6, modifier = Modifier.fillMaxWidth()) {
                    Text("Verify")
                }
                TextButton(onClick = { vm.resetChallenge() }, modifier = Modifier.fillMaxWidth()) { Text("Use a different account") }
            } else if (mode == "forgot") {
                if (forgotDone) {
                    Text("If an account matches that address, we’ve emailed a single-use sign-in link. Open it on this device to finish signing in.")
                    TextButton(onClick = { mode = "login"; forgotDone = false }) { Text("Back to sign in") }
                } else {
                    OutlinedTextField(email, { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                    Button(onClick = { vm.requestLoginReminder(email) { forgotDone = true } }, enabled = email.contains('@'), modifier = Modifier.fillMaxWidth()) {
                        Text("Email me a sign-in link")
                    }
                    TextButton(onClick = { mode = "login" }) { Text("Back to sign in") }
                    Text("Links expire quickly and work only once. We never reveal whether an address is registered.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                if (mode == "register") {
                    OutlinedTextField(name, { name = it }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
                OutlinedTextField(
                    email, { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                OutlinedTextField(
                    password, { password = it }, label = { Text("Password") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { reveal = !reveal }) { Icon(if (reveal) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null) }
                    },
                    supportingText = if (mode == "register") {{ Text("At least ${config.passwordMinLength.coerceAtLeast(8)} characters.") }} else null,
                )
                if (mode == "register" && !config.registrationEnabled) {
                    Text("New registrations are currently closed.", color = MaterialTheme.colorScheme.error)
                }
                if (mode == "register") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Checkbox(consent, { consent = it })
                        Text("I accept the Terms and Privacy Policy.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Button(
                    onClick = { vm.authenticate(email, password, if (mode == "register") name.ifBlank { email.substringBefore('@') } else null, null) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = email.contains('@') && password.length >= 8 && (mode != "register" || consent),
                ) { Text(if (mode == "register") "Create account" else "Sign in") }

                if (config.socialProviders.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("Or continue with", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    config.socialProviders.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { provider ->
                                OutlinedButton(
                                    onClick = { vm.social(provider) { browser(context, it) } },
                                    modifier = Modifier.weight(1f),
                                ) { Text(provider.replaceFirstChar(Char::uppercase)) }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                TextButton(onClick = { mode = "forgot" }, modifier = Modifier.fillMaxWidth()) { Text("Forgot password? Use a sign-in link") }
                TextButton(onClick = { mode = if (mode == "login") "register" else "login" }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (mode == "login") "Need an account? Sign up" else "Already registered? Sign in")
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "Signed in securely · ${config.environment} · v${config.version}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
        }
    }
}
