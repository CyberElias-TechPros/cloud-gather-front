package com.cloudgather.app.data

import android.app.Application
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.cloudgather.app.CloudGatherApplication
import com.cloudgather.app.transfer.TransferStore
import com.cloudgather.app.transfer.TransferWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Activity-scoped session owner. Screens own their own resource state and
 * cancellation; this object owns exactly the things that must be shared:
 * configuration, the signed-in user, transient messages and the OAuth vault
 * handoff.
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CloudGatherApplication
    val api = app.api
    val vault = app.vault
    val prefs = app.prefs
    val transfers = app.transfers

    private val _user = MutableStateFlow<JSONObject?>(null)
    val user = _user.asStateFlow()
    private val _starting = MutableStateFlow(true)
    val starting = _starting.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice = _notice.asStateFlow()
    private val _challenge = MutableStateFlow<String?>(null)
    val challenge = _challenge.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _incoming = MutableStateFlow<List<Uri>>(emptyList())
    val incoming = _incoming.asStateFlow()
    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()
    private val _unread = MutableStateFlow(0)
    val unread = _unread.asStateFlow()
    private val _maintenance = MutableStateFlow<String?>(null)
    val maintenance = _maintenance.asStateFlow()
    private val _appearance = MutableStateFlow(app.prefs.theme)
    val appearance = _appearance.asStateFlow()
    private val _dynamicColor = MutableStateFlow(app.prefs.dynamicColor)
    val dynamicColor = _dynamicColor.asStateFlow()

    var config: AppConfig = AppConfig.from(JSONObject())
        private set

    init {
        restore()
    }

    fun restore() = task {
        _starting.value = true
        try {
            config = AppConfig.from(api.call("/config", authenticated = false))
            _maintenance.value = if (config.maintenanceMode) config.maintenanceMessage else null
            if (vault.token != null) {
                val me = api.call("/auth/me")
                _user.value = me.getJSONObject("user")
                _unread.value = me.optInt("unread_notifications")
            }
        } catch (e: ApiException) {
            if (e.status == 401) clearSession() else throw e
        } catch (e: Exception) {
            // Offline first launch: keep any existing session, surface a notice.
            _notice.value = e.message ?: "Could not reach the server."
        } finally {
            _starting.value = false
        }
    }

    fun clearError() {
        _error.value = null
    }

    fun clearNotice() {
        _notice.value = null
    }

    fun say(message: String) {
        _notice.value = message
    }

    fun refresh() {
        _revision.value++
        viewModelScope.launch { refreshUnread() }
    }

    fun setUnread(count: Int) {
        _unread.value = count
    }

    suspend fun refreshUnread() {
        runCatching { api.get("/notifications/unread-count").optInt("unread") }.onSuccess { _unread.value = it }
    }

    fun incoming(uris: List<Uri>) {
        _incoming.value = uris
    }

    fun dismissIncoming() {
        _incoming.value = emptyList()
    }

    fun setAppearance(theme: String) {
        app.prefs.theme = theme
        _appearance.value = theme
    }

    fun setDynamicColor(enabled: Boolean) {
        app.prefs.dynamicColor = enabled
        _dynamicColor.value = enabled
    }

    /**
     * Queues files shared into the app from another application. URI grants
     * only live for this process, so the transfer is enqueued immediately; if
     * the user is signed out the intent is held until sign-in completes.
     */
    fun enqueueIncoming(uris: List<Uri>) {
        val owner = vault.owner
        if (owner == null) {
            _incoming.value = uris
            return
        }
        val context = app.applicationContext
        uris.take(50).forEach { uri ->
            if (uri.scheme != "content") return@forEach
            val entry = app.transfers.newId()
            val name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "shared-file"
            app.transfers.add(
                TransferStore.Entry(entry, owner, "upload", name, uri.toString(), null, null, null, System.currentTimeMillis())
            )
            TransferWorker.enqueueUpload(context, uri, name, entry = entry)
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        _incoming.value = emptyList()
        if (uris.isNotEmpty()) say("Uploading ${uris.size} shared file${if (uris.size == 1) "" else "s"}…")
        refresh()
    }

    /**
     * Re-queues transfers that were persisted but never handed off (for example
     * a share received while signed out).
     */
    fun resumeStoredTransfers(): Boolean {
        val owner = vault.owner ?: return false
        val entries = app.transfers.all(owner).filter { it.uri.startsWith("content://") }
        if (entries.isEmpty()) return false
        entries.forEach { entry ->
            if (entry.kind == "download") {
                val path = entry.path
                if (path != null) {
                    TransferWorker.enqueueDownload(app, Uri.parse(entry.uri), entry.name, path, entry = entry.id)
                }
            } else {
                TransferWorker.enqueueUpload(app, Uri.parse(entry.uri), entry.name, parent = entry.parent, entry = entry.id)
            }
        }
        return true
    }

    fun task(block: suspend () -> Unit) = viewModelScope.launch {
        _busy.value = true
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ApiException && e.status == 401) clearSession()
            _error.value = e.message ?: "Something went wrong. Please try again."
        } finally {
            _busy.value = false
        }
    }

    private fun adopt(payload: JSONObject) {
        if (payload.flag("mfa_required")) {
            _challenge.value = payload.getString("challenge")
            return
        }
        val user = payload.getJSONObject("user")
        vault.adopt(payload, user.getString("id"))
        _user.value = user
        _challenge.value = null
        if (_incoming.value.isNotEmpty()) enqueueIncoming(_incoming.value)
        refresh()
    }

    fun authenticate(email: String, password: String, name: String?, code: String?) = task {
        val pending = _challenge.value
        if (pending != null) {
            adopt(api.call("/auth/mfa/verify", "POST", json("challenge" to pending, "code" to code), false))
        } else {
            require(email.contains('@') && password.isNotEmpty()) { "Enter your email and password." }
            adopt(
                api.call(
                    if (name == null) "/auth/login" else "/auth/register", "POST",
                    json(
                        "email" to email.trim(), "password" to password, "displayName" to name,
                        "timezone" to java.util.TimeZone.getDefault().id,
                    ), false,
                )
            )
        }
    }

    fun resetChallenge() {
        _challenge.value = null
    }

    fun signOut() = task {
        try {
            api.call("/auth/logout", "POST")
        } finally {
            clearSession()
        }
    }

    fun clearSession() {
        WorkManager.getInstance(app).cancelAllWorkByTag("transfer")
        // Revoke server-side in the background; local state is cleared at once
        // so a dead network can never trap the user in the signed-in shell.
        if (vault.owner != null && vault.token != null) {
            viewModelScope.launch { runCatching { api.call("/auth/logout", "POST") } }
        }
        vault.clear()
        _user.value = null
        _challenge.value = null
        _unread.value = 0
        app.cacheDir.resolve("catalogue").deleteRecursively()
        app.cacheDir.resolve("previews").deleteRecursively()
        app.filesDir.resolve("transfers").deleteRecursively()
        app.transfers.clear()
    }

    fun refreshProfile() = task {
        _user.value = api.call("/auth/me").getJSONObject("user")
        refresh()
    }

    /** Applies a partial profile update and refreshes the cached user. */
    fun patchProfile(body: JSONObject) = task {
        val result = api.call("/profile", "PATCH", body)
        _user.value = result.getJSONObject("user")
        refresh()
    }

    private fun random() = ByteArray(32).also { SecureRandom().nextBytes(it) }.let {
        Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    fun social(provider: String, launch: (String) -> Unit) = task {
        val verifier = random()
        val state = random()
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        vault.put("oauth_verifier", verifier)
        vault.put("oauth_state", state)
        val start = api.call("/mobile/oauth/start", "POST", json("challenge" to challenge, "state" to state), false)
        val target = Uri.encode(start.getString("redirect"))
        launch(api.call("/auth/oauth/$provider?redirect=$target", authenticated = false).getString("url"))
    }

    /** Passwordless recovery: emails a single-use link, then completes a bound flow. */
    fun requestLoginReminder(email: String, done: () -> Unit) = task {
        require(email.contains('@')) { "Enter the email address on your account." }
        api.post("/auth/login-reminder", json("email" to email.trim(), "challenge" to random(), "state" to random()), authenticated = false)
        done()
    }

    fun redeemLoginReminder(token: String, launch: (String) -> Unit) = task {
        val verifier = random()
        val state = random()
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        vault.put("oauth_verifier", verifier)
        vault.put("oauth_state", state)
        val result = api.call(
            "/auth/login-reminder/start", "POST",
            json("token" to token.trim(), "challenge" to challenge, "state" to state), false,
        )
        // The server returns cloudgather://oauth?code=…&state=… — redeem it locally.
        val redirect = result.optString("redirect")
        if (redirect.isNotBlank()) callback(Uri.parse(redirect)) else launch(redirect)
    }

    fun connectOAuth(provider: String, launch: (String) -> Unit) = task {
        val state = random()
        vault.put("provider_state", state)
        val target = Uri.encode("cloudgather://providers?state=$state")
        launch(api.call("/providers/${Uri.encode(provider)}/oauth?redirect=$target").getString("url"))
    }

    fun callback(uri: Uri) = task {
        require(uri.scheme == "cloudgather") { "Unrecognized return link." }
        when (uri.host) {
            "oauth" -> {
                val state = vault.get("oauth_state")
                require(state != null && uri.getQueryParameter("state") == state) { "This sign-in request is not yours. Start sign-in again." }
                val verifier = vault.get("oauth_verifier") ?: error("Sign-in expired. Please try again.")
                val payload = api.call(
                    "/mobile/oauth/exchange", "POST",
                    json("code" to uri.getQueryParameter("code"), "verifier" to verifier), false,
                )
                vault.remove("oauth_verifier")
                vault.remove("oauth_state")
                adopt(payload)
            }

            "providers" -> {
                val state = vault.get("provider_state")
                require(state != null && uri.getQueryParameter("state") == state) { "Connection request expired." }
                vault.remove("provider_state")
                require(uri.getQueryParameter("connect") == "success") { uri.getQueryParameter("message") ?: "Provider connection failed." }
                refresh()
            }

            "link" -> {
                // cloudgather://link/s/<token> or /l/<token> from a share sheet;
                // the web dialog uses /s/<token> too, so both hosts agree.
                val token = uri.lastPathSegment ?: error("This link is incomplete.")
                vault.put("pending_public_link", token)
                refresh()
            }

            else -> error("Unrecognized return link.")
        }
    }

    fun takePendingPublicLink(): String? {
        val token = vault.get("pending_public_link") ?: return null
        vault.remove("pending_public_link")
        return token
    }
}
