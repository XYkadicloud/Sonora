package com.sonora.tv.data

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * Minimal passive FTP client (logic parity with myune_music ftp_client.dart).
 * Playback goes through a localhost HTTP proxy that maps Range -> FTP REST,
 * since ExoPlayer has no FTP data source.
 */
class FtpClient(private val s: SourceSettings) {

    private fun connect(): Pair<Socket, BufferedReader> {
        val sock = Socket(s.ftpHost, s.ftpPort)
        sock.soTimeout = 15000
        val reader = BufferedReader(InputStreamReader(sock.getInputStream(), "UTF-8"))
        readReply(reader)
        cmd(sock, reader, "USER ${s.ftpUsername.ifBlank { "anonymous" }}")
        cmd(sock, reader, "PASS ${s.ftpPassword.ifBlank { "sonora@tv" }}")
        cmd(sock, reader, "TYPE I")
        return sock to reader
    }

    private fun readReply(reader: BufferedReader): String {
        var line = reader.readLine() ?: throw IllegalStateException("FTP 无响应")
        val code = line.take(3)
        while (line.length > 3 && line[3] == '-') {
            line = reader.readLine() ?: break
        }
        if (code.startsWith("4") || code.startsWith("5")) throw IllegalStateException("FTP $line")
        return line
    }

    private fun cmd(sock: Socket, reader: BufferedReader, c: String): String {
        sock.getOutputStream().write("$c\r\n".toByteArray())
        sock.getOutputStream().flush()
        return readReply(reader)
    }

    private fun passive(sock: Socket, reader: BufferedReader): Socket {
        val reply = cmd(sock, reader, "PASV")
        val nums = Regex("""\((\d+),(\d+),(\d+),(\d+),(\d+),(\d+)\)""").find(reply)
            ?: throw IllegalStateException("FTP PASV 解析失败")
        val g = nums.groupValues
        val host = "${g[1]}.${g[2]}.${g[3]}.${g[4]}"
        val port = g[5].toInt() * 256 + g[6].toInt()
        return Socket(host, port).apply { soTimeout = 30000 }
    }

    fun list(path: String?): List<RemoteEntry> {
        val dir = path?.ifBlank { null } ?: s.ftpRoot.ifBlank { "/" }
        val (sock, reader) = connect()
        try {
            val data = passive(sock, reader)
            sock.getOutputStream().write("LIST $dir\r\n".toByteArray()); sock.getOutputStream().flush()
            val lines = BufferedReader(InputStreamReader(data.getInputStream(), "UTF-8")).readLines()
            data.close()
            readReply(reader)
            return lines.mapNotNull { parseLine(it, dir) }
        } finally {
            runCatching { cmd(sock, reader, "QUIT") }
            sock.close()
        }
    }

    private fun parseLine(line: String, dir: String): RemoteEntry? {
        // Unix: drwxr-xr-x 2 user group 4096 Jan 1 2024 name with spaces
        val parts = line.trim().split(Regex("\\s+"), limit = 9)
        if (parts.size < 9) return null
        val name = parts[8]
        if (name == "." || name == "..") return null
        val isDir = line.startsWith("d")
        val base = dir.trimEnd('/')
        return RemoteEntry(name, "$base/$name", isDir, parts[4].toLongOrNull(), AudioFiles.mimeFor(name))
    }

    fun size(path: String): Long {
        val (sock, reader) = connect()
        try {
            val reply = cmd(sock, reader, "SIZE $path")
            return reply.substringAfter(' ').trim().toLongOrNull() ?: -1
        } finally { runCatching { cmd(sock, reader, "QUIT") }; sock.close() }
    }

    /** Stream file from offset to out. Returns bytes written. */
    fun retrieve(path: String, offset: Long, out: OutputStream): Long {
        val (sock, reader) = connect()
        try {
            val data = passive(sock, reader)
            if (offset > 0) cmd(sock, reader, "REST $offset")
            sock.getOutputStream().write("RETR $path\r\n".toByteArray()); sock.getOutputStream().flush()
            readReply(reader)
            var total = 0L
            val buf = ByteArray(64 * 1024)
            val input = data.getInputStream()
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n); total += n
            }
            out.flush()
            data.close()
            runCatching { readReply(reader) }
            return total
        } finally { runCatching { cmd(sock, reader, "QUIT") }; sock.close() }
    }

    companion object {
        @Volatile private var proxyPort = -1
        fun proxyUrl(s: SourceSettings, path: String): String {
            ensureProxy(s)
            return "http://127.0.0.1:$proxyPort/" + URLEncoder.encode(path, "UTF-8")
        }

        @Synchronized
        private fun ensureProxy(s: SourceSettings) {
            if (proxyPort > 0) return
            val server = ServerSocket(0)
            proxyPort = server.localPort
            thread(isDaemon = true, name = "ftp-proxy") {
                while (true) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { handle(s, client) }
                }
            }
        }

        private fun handle(s: SourceSettings, client: Socket) {
            client.use { c ->
                runCatching {
                    val reader = BufferedReader(InputStreamReader(c.getInputStream(), "UTF-8"))
                    val request = reader.readLine() ?: return
                    val path = java.net.URLDecoder.decode(
                        request.split(' ').getOrElse(1) { "/" }.trimStart('/'), "UTF-8")
                    var rangeStart = 0L
                    while (true) {
                        val h = reader.readLine() ?: break
                        if (h.isEmpty()) break
                        if (h.startsWith("Range:", true)) {
                            rangeStart = Regex("""bytes=(\d+)-""").find(h)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                        }
                    }
                    val ftp = FtpClient(s)
                    val total = runCatching { ftp.size(path) }.getOrDefault(-1L)
                    val out = c.getOutputStream()
                    val mime = AudioFiles.mimeFor(path) ?: "application/octet-stream"
                    val header = StringBuilder()
                    if (rangeStart > 0 && total > 0) {
                        header.append("HTTP/1.1 206 Partial Content\r\n")
                        header.append("Content-Range: bytes $rangeStart-${total - 1}/$total\r\n")
                        header.append("Content-Length: ${total - rangeStart}\r\n")
                    } else {
                        header.append("HTTP/1.1 200 OK\r\n")
                        if (total > 0) header.append("Content-Length: $total\r\n")
                    }
                    header.append("Content-Type: $mime\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n")
                    out.write(header.toString().toByteArray()); out.flush()
                    ftp.retrieve(path, rangeStart, out)
                }
            }
        }
    }
}
