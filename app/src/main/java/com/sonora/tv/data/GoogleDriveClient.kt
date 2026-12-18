package com.sonora.tv.data

import android.net.Uri
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

/**
 * Drive API v3 client ported from myune_music-ref/lib/services/network/google_drive_client.dart.
 * Only a user-provided OAuth client and refresh token are accepted. Access tokens stay in memory.
 */
class GoogleDriveClient(private val settings: SourceSettings) {
    private var cachedAccessToken: String? = null
    private var tokenExpiryMs: Long = 0L

    fun list(folderId: String? = null): List<RemoteEntry> {
        val token = accessToken()
        val parent = folderId?.takeIf { it.isNotBlank() } ?: settings.driveRootFolderId.ifBlank { "root" }
        val output = ArrayList<RemoteEntry>()
        var pageToken: String? = null
        do {
            val query = "'${escapeDriveQuery(parent)}' in parents and trashed = false"
            val url = Uri.parse("https://www.googleapis.com/drive/v3/files").buildUpon()
                .appendQueryParameter("q", query)
                .appendQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size,shortcutDetails(targetId,targetMimeType))")
                .appendQueryParameter("pageSize", "1000")
                .appendQueryParameter("orderBy", "name")
                .appendQueryParameter("supportsAllDrives", "true")
                .appendQueryParameter("includeItemsFromAllDrives", "true")
                .apply { if (!pageToken.isNullOrEmpty()) appendQueryParameter("pageToken", pageToken) }
                .build()
            val request = Request.Builder().url(url.toString())
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .get().build()
            val body = NetworkClient.client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw IOException("Google Drive folder listing failed (HTTP ${response.code}): ${shortError(text)}")
                text
            }
            val json = JSONObject(body)
            val files = json.optJSONArray("files")
            if (files != null) {
                for (i in 0 until files.length()) {
                    val item = files.optJSONObject(i) ?: continue
                    var id = item.optString("id", "")
                    var mime = item.optString("mimeType", "")
                    val shortcut = item.optJSONObject("shortcutDetails")
                    if (shortcut != null) {
                        id = shortcut.optString("targetId", id)
                        mime = shortcut.optString("targetMimeType", mime)
                    }
                    val name = item.optString("name", "")
                    if (id.isBlank() || name.isBlank()) continue
                    val directory = mime == DRIVE_FOLDER_MIME
                    if (directory || AudioFiles.isPlayable(name, mime)) {
                        output.add(RemoteEntry(name, id, directory, item.optLong("size").takeIf { item.has("size") }, mime))
                    }
                }
            }
            pageToken = json.optString("nextPageToken", "").takeIf { it.isNotBlank() }
        } while (pageToken != null && output.size < 20_000)
        return output.sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    fun mediaUrl(fileId: String): String = Uri.parse("https://www.googleapis.com/drive/v3/files")
        .buildUpon().appendPath(fileId).appendQueryParameter("alt", "media")
        .appendQueryParameter("supportsAllDrives", "true").build().toString()

    fun playbackHeaders(): Map<String, String> = mapOf(
        "Authorization" to "Bearer ${accessToken()}",
        "Accept" to "*/*",
    )

    private fun accessToken(): String {
        val now = System.currentTimeMillis()
        cachedAccessToken?.takeIf { now < tokenExpiryMs }?.let { return it }
        if (settings.driveClientId.isBlank() || settings.driveClientSecret.isBlank() || settings.driveRefreshToken.isBlank()) {
            throw IOException("Google Drive is not configured. Add client_id, client_secret, and refresh_token in Sources & Settings.")
        }
        val form = FormBody.Builder()
            .add("client_id", settings.driveClientId)
            .add("client_secret", settings.driveClientSecret)
            .add("refresh_token", settings.driveRefreshToken)
            .add("grant_type", "refresh_token")
            .build()
        val request = Request.Builder().url("https://oauth2.googleapis.com/token").post(form).build()
        val body = NetworkClient.client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Google token refresh failed (HTTP ${response.code}): ${shortError(text)}")
            text
        }
        val json = JSONObject(body)
        val token = json.optString("access_token", "")
        if (token.isBlank()) throw IOException("Google did not return an access token.")
        val seconds = json.optLong("expires_in", 3600L).coerceAtLeast(120L)
        cachedAccessToken = token
        tokenExpiryMs = now + (seconds - 90L) * 1000L
        return token
    }

    private fun escapeDriveQuery(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")

    private fun shortError(raw: String): String = try {
        val json = JSONObject(raw)
        val error = json.optJSONObject("error")
        error?.optString("message")?.takeIf { it.isNotBlank() }
            ?: json.optString("error_description", raw.take(180))
    } catch (_: Exception) { raw.replace(Regex("\\s+"), " ").take(180) }

    companion object {
        const val DRIVE_FOLDER_MIME = "application/vnd.google-apps.folder"
    }
}
