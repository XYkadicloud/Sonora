package com.sonora.tv.data

import android.content.Context

class SettingsRepository(context: Context) {
    private val preferences = context.getSharedPreferences("sonora_settings", Context.MODE_PRIVATE)

    fun sources(): SourceSettings = SourceSettings(
        driveClientId = preferences.getString(KEY_DRIVE_ID, "").orEmpty(),
        driveClientSecret = preferences.getString(KEY_DRIVE_SECRET, "").orEmpty(),
        driveRefreshToken = preferences.getString(KEY_DRIVE_REFRESH, "").orEmpty(),
        driveRootFolderId = preferences.getString(KEY_DRIVE_ROOT, "").orEmpty(),
        webDavUrl = preferences.getString(KEY_WEBDAV_URL, "").orEmpty(),
        webDavUsername = preferences.getString(KEY_WEBDAV_USER, "").orEmpty(),
        webDavPassword = preferences.getString(KEY_WEBDAV_PASSWORD, "").orEmpty(),
    )

    fun saveSources(value: SourceSettings) {
        preferences.edit()
            .putString(KEY_DRIVE_ID, value.driveClientId.trim())
            .putString(KEY_DRIVE_SECRET, value.driveClientSecret.trim())
            .putString(KEY_DRIVE_REFRESH, value.driveRefreshToken.trim())
            .putString(KEY_DRIVE_ROOT, value.driveRootFolderId.trim())
            .putString(KEY_WEBDAV_URL, value.webDavUrl.trim())
            .putString(KEY_WEBDAV_USER, value.webDavUsername.trim())
            .putString(KEY_WEBDAV_PASSWORD, value.webDavPassword)
            .apply()
    }

    var performanceMode: Boolean
        get() = preferences.getBoolean(KEY_PERFORMANCE, true)
        set(value) { preferences.edit().putBoolean(KEY_PERFORMANCE, value).apply() }

    var artworkCacheMb: Int
        get() = preferences.getInt(KEY_ART_CACHE_MB, 32).coerceIn(8, 64)
        set(value) { preferences.edit().putInt(KEY_ART_CACHE_MB, value.coerceIn(8, 64)).apply() }

    companion object {
        private const val KEY_DRIVE_ID = "drive_client_id"
        private const val KEY_DRIVE_SECRET = "drive_client_secret"
        private const val KEY_DRIVE_REFRESH = "drive_refresh_token"
        private const val KEY_DRIVE_ROOT = "drive_root_folder"
        private const val KEY_WEBDAV_URL = "webdav_url"
        private const val KEY_WEBDAV_USER = "webdav_username"
        private const val KEY_WEBDAV_PASSWORD = "webdav_password"
        private const val KEY_PERFORMANCE = "performance_mode"
        private const val KEY_ART_CACHE_MB = "artwork_cache_mb"
    }
}
