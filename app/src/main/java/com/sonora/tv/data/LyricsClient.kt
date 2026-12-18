package com.sonora.tv.data

import android.net.Uri
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale

/** LRCLIB lookup and timestamp parser, following myune_music-ref/lib/lyrics/online_lyrics.dart. */
class LyricsClient {
    fun fetch(track: MusicTrack): List<LyricLine> {
        if (track.title.isBlank()) return emptyList()
        val url = Uri.parse("https://lrclib.net/api/get").buildUpon()
            .appendQueryParameter("track_name", track.title)
            .appendQueryParameter("artist_name", track.artist)
            .apply { if (track.durationMs > 0) appendQueryParameter("duration", (track.durationMs / 1000L).toString()) }
            .build().toString()
        val request = Request.Builder().url(url)
            .header("User-Agent", "SonoraTV/1.0 (Android TV music player)")
            .header("Accept", "application/json")
            .get().build()
        val text = NetworkClient.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            response.body?.string().orEmpty()
        }
        val synced = try { JSONObject(text).optString("syncedLyrics", "") } catch (_: Exception) { "" }
        return parseLrc(synced)
    }

    fun parseLrc(lrc: String): List<LyricLine> {
        val timestamp = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        val output = ArrayList<LyricLine>()
        for (raw in lrc.lineSequence()) {
            val matches = timestamp.findAll(raw).toList()
            if (matches.isEmpty()) continue
            val lyricText = timestamp.replace(raw, "").trim()
            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fractionText = match.groupValues.getOrElse(3) { "" }
                val fraction = when (fractionText.length) {
                    1 -> (fractionText.toLongOrNull() ?: 0L) * 100L
                    2 -> (fractionText.toLongOrNull() ?: 0L) * 10L
                    3 -> fractionText.toLongOrNull() ?: 0L
                    else -> 0L
                }
                output.add(LyricLine((minutes * 60L + seconds) * 1000L + fraction, lyricText))
            }
        }
        return output.sortedBy { it.timeMs }
    }
}
