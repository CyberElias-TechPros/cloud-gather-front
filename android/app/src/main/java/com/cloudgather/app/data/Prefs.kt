package com.cloudgather.app.data

import android.content.Context

/** Small, non-sensitive preferences: appearance, onboarding flags, device id. */
class Prefs(context: Context) {
    private val prefs = context.getSharedPreferences("cloudgather_prefs", Context.MODE_PRIVATE)

    var theme: String
        get() = prefs.getString("theme", "system") ?: "system"
        set(value) = prefs.edit().putString("theme", value).apply()

    var dynamicColor: Boolean
        get() = prefs.getBoolean("dynamic_color", true)
        set(value) = prefs.edit().putBoolean("dynamic_color", value).apply()

    var pushAsked: Boolean
        get() = prefs.getBoolean("push_asked", false)
        set(value) = prefs.edit().putBoolean("push_asked", value).apply()

    var pushToken: String?
        get() = prefs.getString("push_token", null)
        set(value) = prefs.edit().putString("push_token", value).apply()

    var onboardingDone: Boolean
        get() = prefs.getBoolean("onboarding_done", false)
        set(value) = prefs.edit().putBoolean("onboarding_done", value).apply()

    var lastSearch: String
        get() = prefs.getString("last_search", "") ?: ""
        set(value) = prefs.edit().putString("last_search", value).apply()

    /** Stable per-install identifier, generated once. Never derived from hardware ids. */
    val deviceId: String
        get() = prefs.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString("device_id", it).apply()
        }

    var biometricLock: Boolean
        get() = prefs.getBoolean("biometric_lock", false)
        set(value) = prefs.edit().putBoolean("biometric_lock", value).apply()

    var cameraUpload: Boolean
        get() = prefs.getBoolean("camera_upload", false)
        set(value) = prefs.edit().putBoolean("camera_upload", value).apply()

    var cameraUploadFolder: String
        get() = prefs.getString("camera_upload_folder", "") ?: ""
        set(value) = prefs.edit().putString("camera_upload_folder", value).apply()

    /** Highest MediaStore id already considered by camera backup. */
    var cameraUploadLastId: Long
        get() = prefs.getLong("camera_upload_last_id", 0L)
        set(value) = prefs.edit().putLong("camera_upload_last_id", value).apply()
}
