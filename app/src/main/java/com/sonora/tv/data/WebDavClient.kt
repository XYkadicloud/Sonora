package com.sonora.tv.data

import android.net.Uri
import android.util.Base64
import android.util.Xml
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.StringReader
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** Minimal PROPFIND/GET WebDAV client, ported from myune_music-ref/lib/services/network/webdav_client.dart. */
class WebDavClient(private val settings: SourceSettings) {
    fun list(href: String? = null): List<RemoteEntry> {
        val target = uriFor(href)
        val builder = Request.Builder().url(target).method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
            .header("Depth", "1")
            .header("Accept", "*/*")
            .header("User-Agent", "SonoraTV/1.0")
        authHeader()?.let { builder.header("Authorization", it) }
        val body = NetworkClient.client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful && response.code != 207) {
                throw IOException("WebDAV PROPFIND failed (HTTP ${response.code}): ${stripXml(text).take(150)}")
            }
            text
        }
        return parsePropfind(body, target)
    }

    fun playbackHeaders(): Map<String, String> = authHeader()?.let { mapOf("Authorization" to it) } ?: emptyMap()

    fun uriFor(href: String?): String {
        val configured = settings.webDavUrl.trim()
        if (configured.isBlank()) throw IOException("Enter a WebDAV server URL in Sources & Settings first.")
        val base = try { Uri.parse(configured) } catch (_: Exception) { throw IOException("The WebDAV URL is invalid.") }
        if (base.scheme !in listOf("http", "https") || base.host.isNullOrBlank()) {
            throw IOException("WebDAV URL must start with http:// or https:// and include a host.")
        }
        val root = if (configured.endsWith("/")) configured else "$configured/"
        val candidate = href?.trim().orEmpty()
        return if (candidate.isBlank()) root else try {
            val candidateUri = Uri.parse(candidate)
            if (!candidateUri.scheme.isNullOrBlank() && !candidateUri.host.isNullOrBlank()) candidate
            else Uri.parse(root).resolveUri(candidate)
        } catch (_: Exception) {
            throw IOException("The WebDAV server returned an invalid path.")
        }
    }

    private fun parsePropfind(xml: String, requestedUri: String): List<RemoteEntry> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        val entries = ArrayList<RemoteEntry>()
        val seen = HashSet<String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.equals("response", true)) {
                val responseDepth = parser.depth
                var href = ""
                var displayName = ""
                var contentType: String? = null
                var contentLength: Long? = null
                var isCollection = false
                while (true) {
                    event = parser.next()
                    if (event == XmlPullParser.END_TAG && parser.depth == responseDepth && parser.name.equals("response", true)) break
                    if (event != XmlPullParser.START_TAG) continue
                    when (parser.name.lowercase()) {
                        "href" -> href = parser.nextText().trim()
                        "displayname" -> displayName = parser.nextText().trim()
                        "getcontenttype" -> contentType = parser.nextText().trim().takeIf { it.isNotBlank() }
                        "getcontentlength" -> contentLength = parser.nextText().trim().toLongOrNull()
                        "collection" -> isCollection = true
                    }
                }
                if (href.isNotBlank()) {
                    val absolute = try { Uri.parse(requestedUri).resolveUri(href) } catch (_: Exception) { "" }
                    if (absolute.isNotBlank() && seen.add(absolute)) {
                        val entryUri = Uri.parse(absolute)
                        val normalizedPath = decodePath(entryUri.path.orEmpty()).trimEnd('/')
                        val selfPath = decodePath(Uri.parse(requestedUri).path.orEmpty()).trimEnd('/')
                        if (normalizedPath != selfPath) {
                            val directory = isCollection || entryUri.path.orEmpty().endsWith('/')
                            val name = displayName.ifBlank { entryUri.lastPathSegment.orEmpty().let(::decodeComponent) }
                            if (directory || AudioFiles.isPlayable(name, contentType)) {
                                entries.add(RemoteEntry(name, absolute, directory, contentLength, contentType))
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return entries.sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    private fun authHeader(): String? {
        if (settings.webDavUsername.isBlank()) return null
        val token = Base64.encodeToString("${settings.webDavUsername}:${settings.webDavPassword}".toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        return "Basic $token"
    }

    private fun decodePath(value: String): String = try { Uri.decode(value) } catch (_: Exception) { value }
    private fun decodeComponent(value: String): String = try { URLDecoder.decode(value, "UTF-8") } catch (_: Exception) { value }
    private fun stripXml(value: String): String = value.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

    private fun Uri.resolveUri(reference: String): String {
        val raw = reference.trim()
        return if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw
        else if (raw.startsWith("/")) {
            val base = this
            Uri.Builder().scheme(base.scheme).encodedAuthority(base.encodedAuthority).encodedPath(raw).build().toString()
        } else {
            val base = if (this.toString().endsWith("/")) this else Uri.parse("${this}/")
            base.buildUpon().appendEncodedPath(raw).build().toString()
        }
    }

    companion object {
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getcontenttype/><d:getlastmodified/><d:displayname/></d:prop></d:propfind>"""
    }
}
