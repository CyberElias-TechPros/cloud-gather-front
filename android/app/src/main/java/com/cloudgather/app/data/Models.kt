package com.cloudgather.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

fun json(vararg entries: Pair<String, Any?>) = JSONObject().apply {
    entries.forEach { (key, value) ->
        put(
            key, when (value) {
                null -> JSONObject.NULL
                is List<*> -> JSONArray(value)
                else -> value
            }
        )
    }
}

fun JSONObject.text(key: String, fallback: String = ""): String =
    if (isNull(key)) fallback else optString(key, fallback)

fun JSONObject.flag(key: String): Boolean = opt(key) == true || opt(key) == 1 || opt(key) == 1L

fun JSONObject.rows(key: String): List<JSONObject> = optJSONArray(key)?.let { a ->
    (0 until a.length()).mapNotNull { a.optJSONObject(it) }
} ?: emptyList()

fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { a ->
    (0 until a.length()).map { a.getString(it) }
} ?: emptyList()

/** ISO timestamps and `datetime()` strings alike, rendered for humans. */
fun prettyDate(value: String): String {
    if (value.isBlank()) return ""
    return runCatching {
        val normalized = if (value.contains('T')) value else value.replace(' ', 'T') + "Z"
        val parsed = java.time.Instant.parse(normalized)
        val formatter = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
            .withZone(java.time.ZoneId.systemDefault())
        formatter.format(parsed)
    }.getOrDefault(value)
}

fun relativeTime(value: String): String {
    if (value.isBlank()) return ""
    return runCatching {
        val normalized = if (value.contains('T')) value else value.replace(' ', 'T') + "Z"
        val then = java.time.Instant.parse(normalized)
        val seconds = java.time.Duration.between(then, java.time.Instant.now()).seconds
        when {
            seconds < 60 -> "just now"
            seconds < 3600 -> "${seconds / 60} min ago"
            seconds < 86_400 -> "${seconds / 3600} h ago"
            seconds < 604_800 -> "${seconds / 86_400} d ago"
            else -> prettyDate(value).substringBefore(',')
        }
    }.getOrDefault(prettyDate(value))
}

data class CloudFile(
    val id: String,
    val name: String,
    val size: Long,
    val folder: Boolean,
    val starred: Boolean,
    val mime: String,
    val provider: String,
    val updated: String,
    val raw: JSONObject,
) {
    val previewable: Boolean get() = !folder && (mime.startsWith("image/") || mime.startsWith("text/") || mime == "application/pdf")
    val category: String get() = raw.text("category", if (folder) "folder" else "other")
    val transferable: Boolean get() = !folder && raw.has("storage_key")

    companion object {
        fun from(o: JSONObject) = CloudFile(
            o.text("id"), o.text("filename"), o.optLong("size"),
            o.flag("is_folder"), o.flag("is_starred"), o.text("mime_type", "application/octet-stream"),
            o.text("provider_name", "CloudGather"), o.text("updated_at"), o
        )
    }
}

/** One live entry inside a connected provider (Google Drive, Dropbox…). */
data class ProviderEntry(
    val id: String,
    val name: String,
    val folder: Boolean,
    val size: Long,
    val mime: String?,
    val modified: String?,
    val webUrl: String?,
) {
    companion object {
        fun from(o: JSONObject) = ProviderEntry(
            o.text("id"), o.text("name"), o.flag("isFolder") || o.flag("is_folder"),
            o.optLong("size"), o.optString("mimeType", o.optString("mime_type")).takeIf { it.isNotBlank() },
            o.optString("modifiedTime", o.optString("modified_at")).takeIf { it.isNotBlank() },
            o.optString("webUrl", o.optString("web_url")).takeIf { it.isNotBlank() },
        )
    }
}

data class ConnectedProvider(
    val id: String,
    val name: String,
    val provider: String,
    val email: String,
    val status: String,
    val used: Long,
    val total: Long,
    val lastSync: String,
    val error: String,
    val isDefault: Boolean,
    val priority: Int,
) {
    companion object {
        fun from(o: JSONObject) = ConnectedProvider(
            o.text("id"),
            o.text("display_name", o.text("provider_name")),
            o.text("provider_name"),
            o.text("provider_user_email"),
            o.text("status", "connected"),
            o.optLong("used_space"),
            o.optLong("total_space"),
            o.text("last_sync_at"),
            o.text("last_error"),
            o.flag("is_default"),
            o.optInt("priority", 0),
        )
    }
}

data class CatalogueProvider(
    val id: String,
    val name: String,
    val kind: String,
    val description: String,
    val available: Boolean,
    val configured: Boolean,
    val setupHint: String,
    val fields: List<CatalogueField>,
) {
    data class CatalogueField(val key: String, val label: String, val type: String, val required: Boolean, val hint: String)
    companion object {
        fun from(o: JSONObject) = CatalogueProvider(
            o.text("id"), o.text("name"), o.text("kind", "oauth"), o.text("description"),
            o.optBoolean("available", true), o.flag("configured"),
            o.text("setupHint", o.text("setup_hint")),
            o.rows("credentialFields").map {
                CatalogueField(it.text("key"), it.text("label"), it.text("type", "text"), it.flag("required"), it.text("hint"))
            },
        )
    }
}

data class ShareRecord(
    val id: String,
    val fileId: String,
    val filename: String,
    val owner: String,
    val recipient: String,
    val permission: String,
    val expiresAt: String,
    val revokedAt: String,
    val message: String,
    val raw: JSONObject,
) {
    val active: Boolean get() = revokedAt.isBlank()
    companion object {
        fun from(o: JSONObject) = ShareRecord(
            id = o.text("id"),
            fileId = o.text("file_id"),
            filename = o.text("filename", "Shared item"),
            owner = o.text("owner_email"),
            recipient = o.text("shared_with_email"),
            permission = o.text("permission_level", "view"),
            expiresAt = o.text("expires_at"),
            revokedAt = o.text("revoked_at"),
            message = o.text("message"),
            raw = o,
        )
    }
}

data class LinkRecord(
    val id: String,
    val fileId: String,
    val filename: String,
    val tokenPrefix: String,
    val url: String,
    val downloads: Int,
    val maxDownloads: Int,
    val views: Int,
    val expiresAt: String,
    val allowDownload: Boolean,
    val passwordProtected: Boolean,
    val revokedAt: String,
    val isFolder: Boolean,
    val size: Long,
    val raw: JSONObject,
) {
    val active: Boolean get() = revokedAt.isBlank()
    val label: String get() = filename.ifBlank { fileId.take(8) }
    companion object {
        fun from(o: JSONObject) = LinkRecord(
            id = o.text("id"),
            fileId = o.text("file_id"),
            filename = o.text("filename", "Shared item"),
            tokenPrefix = o.text("token_prefix"),
            url = o.text("url"),
            downloads = o.optInt("download_count"),
            maxDownloads = o.optInt("max_downloads"),
            views = o.optInt("view_count"),
            expiresAt = o.text("expires_at"),
            allowDownload = o.flag("allow_download"),
            passwordProtected = o.flag("has_password"),
            revokedAt = o.text("revoked_at"),
            isFolder = o.flag("is_folder"),
            size = o.optLong("size"),
            raw = o,
        )
    }
}

data class NotificationRecord(
    val id: String,
    val type: String,
    val title: String,
    val body: String,
    val link: String,
    val readAt: String,
    val createdAt: String,
) {
    val unread: Boolean get() = readAt.isBlank()
    companion object {
        fun from(o: JSONObject) = NotificationRecord(
            o.text("id"), o.text("type"), o.text("title"), o.text("body"), o.text("link"),
            o.text("read_at"), o.text("created_at"),
        )
    }
}

data class AppConfig(
    val name: String,
    val version: String,
    val environment: String,
    val registrationEnabled: Boolean,
    val requireEmailVerification: Boolean,
    val maintenanceMode: Boolean,
    val maintenanceMessage: String,
    val maxFileSizeMb: Int,
    val trashRetentionDays: Int,
    val allowPublicLinks: Boolean,
    val passwordMinLength: Int,
    val socialProviders: List<String>,
    val contactTopics: List<String>,
    val pushEnabled: Boolean,
    val playBillingEnabled: Boolean,
    val plans: List<Plan>,
    val raw: JSONObject,
) {
    data class Plan(val id: String, val name: String, val tagline: String, val monthly: Int, val yearly: Int, val features: List<String>, val purchasable: Boolean)
    companion object {
        fun from(o: JSONObject): AppConfig {
            val app = o.optJSONObject("app") ?: JSONObject()
            val policy = o.optJSONObject("policy") ?: JSONObject()
            val password = policy.optJSONObject("password") ?: JSONObject()
            val native = o.optJSONObject("native") ?: JSONObject()
            return AppConfig(
                app.text("name", "CloudGather"), app.text("version"), app.text("environment", "production"),
                policy.optBoolean("registration_enabled", true),
                policy.optBoolean("require_email_verification", false),
                policy.optBoolean("maintenance_mode", false),
                policy.text("maintenance_message"),
                policy.optInt("max_file_size_mb", 100),
                policy.optInt("trash_retention_days", 30),
                policy.optBoolean("allow_public_links", true),
                password.optInt("min_length", 10),
                o.strings("social_providers"),
                o.strings("contact_topics"),
                native.optBoolean("push_enabled", false) || (o.optJSONObject("capabilities")?.optBoolean("push") == true),
                native.optBoolean("play_billing", false) || (o.optJSONObject("capabilities")?.optBoolean("play_billing") == true),
                o.rows("plans").map {
                    Plan(
                        it.text("id"), it.text("name"), it.text("tagline"),
                        it.optInt("priceMonthly"), it.optInt("priceYearly"),
                        it.strings("features"), it.optBoolean("purchasable"),
                    )
                },
                o,
            )
        }
    }
}

fun formatBytes(value: Long): String {
    if (value < 1024) return "$value B"
    val units = listOf("KB", "MB", "GB", "TB", "PB")
    var size = value.toDouble() / 1024
    var unit = 0
    while (size >= 1024 && unit < units.lastIndex) {
        size /= 1024
        unit++
    }
    return String.format(Locale.getDefault(), "%.1f %s", size, units[unit])
}

fun formatMoney(minorUnits: Int, currency: String = "USD"): String {
    if (minorUnits < 0) return "Custom"
    if (minorUnits == 0) return "Free"
    return String.format(Locale.getDefault(), "%s %,.2f", currency.uppercase(), minorUnits / 100.0)
}

fun planIntervalLabel(monthly: Int, yearly: Int): String =
    if (monthly <= 0) "Free forever" else "${formatMoney(monthly)}/mo · ${formatMoney(yearly)}/yr"

/* ------------------------------------------------------- extended models */

data class ProviderCatalogue(
    val providers: List<CatalogueProvider>,
    val roadmap: List<RoadmapProvider>,
    val encryptionReady: Boolean,
) {
    data class RoadmapProvider(val id: String, val name: String, val status: String, val note: String)
    companion object {
        fun from(o: JSONObject) = ProviderCatalogue(
            o.rows("providers").map(CatalogueProvider::from),
            o.rows("roadmap").map { RoadmapProvider(it.text("id"), it.text("name"), it.text("status", "planned"), it.text("note")) },
            o.flag("encryption_ready"),
        )
    }
}

data class ActivityItem(
    val id: String, val action: String, val actor: String, val target: String,
    val createdAt: String, val ip: String, val severity: String, val raw: JSONObject,
) {
    companion object {
        fun from(o: JSONObject) = ActivityItem(
            o.text("id"), o.text("action"), o.text("actor_email", o.text("actor")), o.text("target"),
            o.text("created_at"), o.text("ip"), o.text("severity", "info"), o,
        )
    }
}

data class SessionItem(
    val id: String, val device: String, val ip: String, val location: String,
    val createdAt: String, val lastSeen: String, val current: Boolean, val browser: String,
) {
    companion object {
        fun from(o: JSONObject) = SessionItem(
            o.text("id"), o.text("device_name", "Unknown device"), o.text("ip_address", o.text("ip")),
            o.text("location"), o.text("created_at"), o.text("last_seen_at", o.text("last_used_at")),
            o.flag("current"), o.text("user_agent"),
        )
    }
}

data class PlanOption(
    val id: String, val name: String, val tagline: String, val monthly: Int, val yearly: Int,
    val features: List<String>, val popular: Boolean, val purchasable: Boolean,
) {
    companion object {
        fun from(o: JSONObject) = PlanOption(
            o.text("id"), o.text("name"), o.text("tagline"),
            o.optInt("priceMonthly", o.optInt("price_monthly")), o.optInt("priceYearly", o.optInt("price_yearly")),
            o.strings("features"), o.flag("popular"), o.flag("purchasable"),
        )
    }
}

data class SubscriptionView(
    val active: Boolean, val plan: String, val status: String, val interval: String,
    val renewsAt: String, val endsAt: String, val cancelAt: String, val store: String, val raw: JSONObject,
) {
    companion object {
        fun from(o: JSONObject): SubscriptionView {
            val subscription = o.optJSONObject("subscription") ?: JSONObject()
            val entitlements = o.optJSONObject("entitlements") ?: JSONObject()
            return SubscriptionView(
                active = subscription.optBoolean("active") || entitlements.optBoolean("active"),
                plan = subscription.text("plan_id", o.text("plan", "free")),
                status = subscription.text("status", "active"),
                interval = subscription.text("interval", "monthly"),
                renewsAt = subscription.text("current_period_end", subscription.text("renews_at")),
                endsAt = subscription.text("cancel_at", subscription.text("ends_at")),
                cancelAt = subscription.text("cancels_at"),
                store = subscription.text("store", subscription.text("provider", "web")),
                raw = o,
            )
        }
    }
}

data class StorageAnalytics(
    val used: Long, val quota: Long, val trash: Long, val files: Int, val folders: Int,
    val categories: List<Pair<String, Long>>, val providers: List<Pair<String, Long>>,
) {
    companion object {
        fun from(o: JSONObject): StorageAnalytics {
            val categories = o.rows("by_category").map {
                it.text("category", it.text("name", "other")) to it.optLong("bytes", it.optLong("size"))
            }
            val providerRows = o.rows("by_provider").map {
                it.text("provider_name", it.text("name", "CloudGather")) to it.optLong("bytes", it.optLong("used"))
            }
            return StorageAnalytics(
                used = o.optLong("used", o.optLong("total_size")),
                quota = o.optLong("quota", o.optLong("limit")),
                trash = o.optLong("trash_size", o.optLong("trash")),
                files = o.optInt("file_count", o.optInt("files")),
                folders = o.optInt("folder_count", o.optInt("folders")),
                categories = categories,
                providers = providerRows,
            )
        }
    }
}

data class IntegrationState(
    val flags: JSONObject, val playProducts: List<String>, val apiVersion: String,
) {
    companion object {
        fun from(o: JSONObject) = IntegrationState(
            o.optJSONObject("integrations") ?: JSONObject(),
            o.strings("play_products"),
            o.text("api_version"),
        )
    }
}

data class DeviceRecord(
    val id: String, val platform: String, val name: String, val version: String,
    val push: Boolean, val lastSeen: String, val registered: String,
) {
    companion object {
        fun from(o: JSONObject) = DeviceRecord(
            o.text("id"), o.text("platform"), o.text("device_name", "Android device"),
            o.text("app_version"), o.flag("push_enabled"), o.text("last_seen_at"), o.text("created_at"),
        )
    }
}
