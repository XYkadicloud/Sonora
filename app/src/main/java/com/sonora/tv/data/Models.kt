package com.sonora.tv.data

enum class SourceKind { DRIVE, WEBDAV, ITUNES, FTP, LOCAL }

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long? = null,
    val mimeType: String? = null,
)

data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String? = null,
    val source: SourceKind,
    val sourcePath: String,
    val durationMs: Long = 0L,
    val mimeType: String? = null,
    val previewOnly: Boolean = false,
) {
    val subtitle: String
        get() = listOf(artist.ifBlank { "Unknown artist" }, album.takeIf { it.isNotBlank() })
            .filterNotNull().joinToString(" · ")
}

data class LyricLine(val timeMs: Long, val text: String)

data class SourceSettings(
    val driveClientId: String,
    val driveClientSecret: String,
    val driveRefreshToken: String,
    val driveRootFolderId: String,
    val webDavUrl: String,
    val webDavUsername: String,
    val webDavPassword: String,
    val ftpHost: String = "",
    val ftpPort: Int = 21,
    val ftpUsername: String = "",
    val ftpPassword: String = "",
    val ftpRoot: String = "/",
)

object AudioFiles {
    private val extensions = setOf("mp3", "flac", "wav", "ogg", "oga", "aac", "m4a", "opus")

    fun isPlayable(name: String, mimeType: String? = null): Boolean {
        if (mimeType?.startsWith("audio/", ignoreCase = true) == true) return true
        return name.substringAfterLast('.', "").lowercase() in extensions
    }

    fun mimeFor(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "ogg", "oga" -> "audio/ogg"
        "aac" -> "audio/aac"
        "m4a" -> "audio/mp4"
        "opus" -> "audio/opus"
        else -> null
    }
}
