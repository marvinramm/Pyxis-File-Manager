package app.pyxis.files.smb

import app.pyxis.files.Graph
import app.pyxis.files.core.FileItem
import java.io.BufferedOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Minimal HTTP server on 127.0.0.1 that streams files from SMB shares with Range support.
 * Video and music players (VLC, MX Player, ...) can play network files instantly and seek,
 * without downloading them first. Every URL carries a random token, and the server only
 * listens on loopback.
 */
class SmbStreamServer {
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()
    private val tokens = ConcurrentHashMap<String, FileItem>()
    private val random = SecureRandom()

    @Synchronized
    private fun ensureStarted(): Int {
        server?.let { if (!it.isClosed) return it.localPort }
        val s = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        server = s
        pool.execute {
            while (!s.isClosed) {
                val client = runCatching { s.accept() }.getOrNull() ?: break
                pool.execute { runCatching { handle(client) } }
            }
        }
        return s.localPort
    }

    /** Returns an http://127.0.0.1 URL for the given SMB file. */
    fun urlFor(item: FileItem): String {
        val port = ensureStarted()
        val token = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        tokens[token] = item
        return "http://127.0.0.1:$port/$token/" + URLEncoder.encode(item.name, "UTF-8").replace("+", "%20")
    }

    private fun handle(socket: Socket) = socket.use { sock ->
        sock.soTimeout = 30_000
        val input = sock.getInputStream()
        val requestLine = readLine(input) ?: return
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0) ?: return
        val token = parts.getOrNull(1)?.trim('/')?.substringBefore('/') ?: return
        val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
        val item = tokens[token]
        if (item == null || (method != "GET" && method != "HEAD")) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            return
        }
        val source = Graph.source(item.location) as SmbSource
        val file = source.openFileForRead(item.location.path)
        try {
            val size = file.fileInformation.standardInformation.endOfFile
            var start = 0L
            var end = size - 1
            val range = headers["range"]
            val partial = range != null && range.startsWith("bytes=")
            if (partial) {
                val spec = range!!.removePrefix("bytes=").substringBefore(',')
                val a = spec.substringBefore('-')
                val b = spec.substringAfter('-')
                if (a.isEmpty()) {
                    start = maxOf(0, size - (b.toLongOrNull() ?: 0))
                } else {
                    start = a.toLongOrNull() ?: 0
                    if (b.isNotEmpty()) end = minOf(end, b.toLongOrNull() ?: end)
                }
            }
            if (start > end || start >= size) {
                out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
                return
            }
            val length = end - start + 1
            val head = buildString {
                append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                append("Content-Type: ${item.mimeType}\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Content-Length: $length\r\n")
                if (partial) append("Content-Range: bytes $start-$end/$size\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray())
            if (method == "GET") {
                val buf = ByteArray(1 shl 20)
                var pos = start
                while (pos <= end) {
                    val want = minOf(buf.size.toLong(), end - pos + 1).toInt()
                    val n = file.read(buf, pos, 0, want)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    pos += n
                }
            }
            out.flush()
        } finally {
            file.closeSilently()
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
            if (sb.length > 8192) return null
        }
    }
}
