package com.sonora.tv.data

import android.net.Uri
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

/** iTunes Search API metadata and short audio previews. Every result is labelled as a preview. */
class ItunesSearchClient {
    fun search(term: String): List<MusicTrack> {
        val url = Uri.parse("https://itunes.apple.com/search").buildUpon()
            .appendQueryParameter("term", term)
            .appendQueryParameter("entity", "song")
            .appendQueryParameter("limit", "30")
            .build().toString()
        val request = Request.Builder().url(url).header("Accept", "application/json").get().build()
        val body = NetworkClient.client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("iTunes search failed (HTTP ${response.code}).")
            text
        }
        val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
        val tracks = ArrayList<MusicTrack>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val preview = item.optString("previewUrl", "")
            if (preview.isBlank()) continue
            val title = item.optString("trackName", "").trim()
            if (title.isBlank()) continue
            val artwork = item.optString("artworkUrl100", "").replace("100x100bb", "600x600bb").ifBlank { null }
            val id = item.optLong("trackId", i.toLong()).toString()
            tracks.add(
                MusicTrack(
                    id = "itunes:$id",
                    title = title,
                    artist = item.optString("artistName", "Unknown artist"),
                    album = item.optString("collectionName", ""),
                    artworkUrl = artwork,
                    source = SourceKind.ITUNES,
                    sourcePath = preview,
                    durationMs = item.optLong("trackTimeMillis", 0L),
                    mimeType = "audio/mpeg",
                    previewOnly = true,
                ),
            )
        }
        return tracks
    }
}
