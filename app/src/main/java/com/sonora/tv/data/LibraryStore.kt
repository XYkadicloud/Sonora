package com.sonora.tv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Favorites, history and named playlists persisted as JSON (myune_music parity, TV-simple). */
class LibraryStore(context: Context) {
    private val prefs = context.getSharedPreferences("sonora_library", Context.MODE_PRIVATE)

    private fun trackToJson(t: MusicTrack) = JSONObject().apply {
        put("id", t.id); put("title", t.title); put("artist", t.artist); put("album", t.album)
        put("artworkUrl", t.artworkUrl ?: ""); put("source", t.source.name)
        put("sourcePath", t.sourcePath); put("durationMs", t.durationMs)
        put("mimeType", t.mimeType ?: ""); put("previewOnly", t.previewOnly)
    }

    private fun jsonToTrack(o: JSONObject) = MusicTrack(
        id = o.optString("id"), title = o.optString("title"), artist = o.optString("artist"),
        album = o.optString("album"),
        artworkUrl = o.optString("artworkUrl").ifBlank { null },
        source = runCatching { SourceKind.valueOf(o.optString("source")) }.getOrDefault(SourceKind.LOCAL),
        sourcePath = o.optString("sourcePath"), durationMs = o.optLong("durationMs"),
        mimeType = o.optString("mimeType").ifBlank { null },
        previewOnly = o.optBoolean("previewOnly"),
    )

    private fun loadList(key: String): MutableList<MusicTrack> {
        val raw = prefs.getString(key, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return MutableList(arr.length()) { jsonToTrack(arr.getJSONObject(it)) }
    }

    private fun saveList(key: String, list: List<MusicTrack>) {
        val arr = JSONArray()
        list.forEach { arr.put(trackToJson(it)) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    fun favorites(): List<MusicTrack> = loadList("favorites")
    fun isFavorite(t: MusicTrack) = favorites().any { it.id == t.id && it.source == t.source }
    fun toggleFavorite(t: MusicTrack): Boolean {
        val list = favorites().toMutableList()
        val idx = list.indexOfFirst { it.id == t.id && it.source == t.source }
        return if (idx >= 0) { list.removeAt(idx); saveList("favorites", list); false }
        else { list.add(0, t); saveList("favorites", list); true }
    }

    fun history(): List<MusicTrack> = loadList("history")
    fun addHistory(t: MusicTrack) {
        val list = history().toMutableList()
        list.removeAll { it.id == t.id && it.source == t.source }
        list.add(0, t)
        saveList("history", list.take(100))
    }

    fun playlistNames(): List<String> {
        val raw = prefs.getString("playlists", "{}") ?: "{}"
        val obj = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        return obj.keys().asSequence().toList().sorted()
    }

    fun playlist(name: String): List<MusicTrack> {
        val raw = prefs.getString("playlists", "{}") ?: "{}"
        val obj = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        val arr = obj.optJSONArray(name) ?: return emptyList()
        return List(arr.length()) { jsonToTrack(arr.getJSONObject(it)) }
    }

    fun savePlaylist(name: String, tracks: List<MusicTrack>) {
        val raw = prefs.getString("playlists", "{}") ?: "{}"
        val obj = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        val arr = JSONArray()
        tracks.forEach { arr.put(trackToJson(it)) }
        obj.put(name, arr)
        prefs.edit().putString("playlists", obj.toString()).apply()
    }
}
