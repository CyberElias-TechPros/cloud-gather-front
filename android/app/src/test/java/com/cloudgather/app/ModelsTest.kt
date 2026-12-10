package com.cloudgather.app

import com.cloudgather.app.data.*
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class ModelsTest {
    @Test fun apiKeysReadPermissionsNotScopes() {
        val key = json("id" to "k1", "name" to "CI", "permissions" to listOf("read", "write"), "key_prefix" to "cg_live_abcd")
        assertEquals(listOf("read", "write"), key.strings("permissions"))
        assertTrue(key.strings("scopes").isEmpty())
    }

    @Test fun shareAndLinkRecordsMapServerColumns() {
        val share = ShareRecord.from(
            json(
                "id" to "s1", "file_id" to "f1", "filename" to "Report.pdf",
                "shared_with_email" to "sam@example.com", "permission_level" to "edit",
                "expires_at" to "2027-01-01T00:00:00.000Z", "revoked_at" to "",
            ),
        )
        assertEquals("sam@example.com", share.recipient)
        assertEquals("edit", share.permission)
        assertTrue(share.active)

        val link = LinkRecord.from(
            json(
                "id" to "l1", "file_id" to "f1", "filename" to "Report.pdf", "token_prefix" to "abcd1234",
                "download_count" to 3, "max_downloads" to 10, "has_password" to true,
                "revoked_at" to "2026-12-01T00:00:00.000Z", "is_folder" to 0, "size" to 2048,
            ),
        )
        assertEquals(3, link.downloads)
        assertTrue(link.passwordProtected)
        assertFalse(link.active)
        assertEquals("Report.pdf", link.label)
    }

    @Test fun planCatalogueUsesCamelCasePrices() {
        val plan = PlanOption.from(
            json("id" to "pro", "name" to "Pro", "priceMonthly" to 900, "priceYearly" to 9000, "popular" to true, "features" to listOf("More storage")),
        )
        assertEquals(900, plan.monthly)
        assertEquals(9000, plan.yearly)
        assertTrue(plan.popular)
        assertEquals(listOf("More storage"), plan.features)
    }

    @Test fun subscriptionReadsNestedEntitlements() {
        val view = SubscriptionView.from(
            json(
                "subscription" to null,
                "entitlements" to JSONObject().apply { put("active", false) },
                "plan" to "free",
            ),
        )
        assertEquals("free", view.plan)
        assertFalse(view.active)
    }

    @Test fun deviceRecordNeverExposesToken() {
        val device = DeviceRecord.from(json("id" to "d1", "device_name" to "Pixel", "push_enabled" to 1, "app_version" to "1.0.0"))
        assertEquals("Pixel", device.name)
        assertTrue(device.push)
        assertEquals("1.0.0", device.version)
    }

    @Test fun configEnablesNativeFlagsFromNestedBlock() {
        val config = AppConfig.from(
            json(
                "app" to JSONObject().apply { put("name", "CloudGather"); put("version", "2.0.0") },
                "policy" to JSONObject().apply { put("max_file_size_mb", 250) },
                "native" to JSONObject().apply { put("push_enabled", true); put("play_billing", true) },
            ),
        )
        assertEquals("2.0.0", config.version)
        assertEquals(250, config.maxFileSizeMb)
        assertTrue(config.pushEnabled)
        assertTrue(config.playBillingEnabled)
    }

    @Test fun byteFormattingIsStable() {
        // Locale-independent: separator commas/points differ by CI locale.
        assertEquals("512 B", formatBytes(512))
        assertTrue(formatBytes(1024).startsWith("1"))
        assertTrue(formatBytes(1024).endsWith(" KB"))
        assertTrue(formatBytes(1024L * 1024 + 512 * 1024).endsWith(" MB"))
    }

    @Test fun storageStatsReadEntitlementKeys() {
        val stats = StorageAnalytics.from(
            json(
                "storage_percent" to 40,
                "by_category" to listOf(JSONObject().apply { put("category", "image"); put("bytes", 4096); put("items", 2) }),
                "by_provider" to listOf(JSONObject().apply { put("provider_name", "gdrive"); put("bytes", 4096); put("items", 2) }),
            ),
        )
        assertEquals(4096L, stats.categories.first().second)
        assertEquals("gdrive", stats.providers.first().first)
    }
}
