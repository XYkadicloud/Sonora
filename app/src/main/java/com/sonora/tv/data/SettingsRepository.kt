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
        ftpHost = preferences.getString("ftp_host", "").orEmpty(),
        ftpPort = preferences.getInt("ftp_port", 21),
        ftpUsername = preferences.getString("ftp_user", "").orEmpty(),
        ftpPassword = preferences.getString("ftp_pass", "").orEmpty(),
        ftpRoot = preferences.getString("ftp_root", "/").orEmpty().ifBlank { "/" },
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
            .putString("ftp_host", value.ftpHost.trim())
            .putInt("ftp_port", value.ftpPort)
            .putString("ftp_user", value.ftpUsername.trim())
            .putString("ftp_pass", value.ftpPassword)
            .putString("ftp_root", value.ftpRoot.trim().ifBlank { "/" })
            .apply()
    }

    var performanceMode: Boolean
        get() = preferences.getBoolean(KEY_PERFORMANCE, true)
        set(value) { preferences.edit().putBoolean(KEY_PERFORMANCE, value).apply() }

    var artworkCacheMb: Int
        get() = preferences.getInt(KEY_ART_CACHE_MB, 32).coerceIn(8, 64)
        set(value) { preferences.edit().putInt(KEY_ART_CACHE_MB, value.coerceIn(8, 64)).apply() }

    var lyricSize: Float
        get() = preferences.getFloat("lyric_size", 19f).coerceIn(15f, 28f)
        set(value) { preferences.edit().putFloat("lyric_size", value.coerceIn(15f, 28f)).apply() }

    var shuffle: Boolean
        get() = preferences.getBoolean("shuffle", false)
        set(value) { preferences.edit().putBoolean("shuffle", value).apply() }

    var repeatMode: Int
        get() = preferences.getInt("repeat_mode", 0)
        set(value) { preferences.edit().putInt("repeat_mode", value % 3).apply() }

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
