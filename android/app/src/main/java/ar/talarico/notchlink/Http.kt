// Minimal HTTP/1.1 for the server: reads requests (body by Content-Length or chunked) and writes responses.
// Used by Server; kept separate so it can be unit-tested without a network (HttpTest).
package ar.talarico.notchlink

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder

class HttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    /** Keys are lowercase. */
    val headers: Map<String, String>,
    /** Request body: returns -1 where the body ends, not where the connection ends. */
    val body: BodyStream,
) {
    /** Reads the whole body (for JSON). Throws if it exceeds `limit` bytes. */
    fun readBody(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = body.read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > limit) throw IOException("body too large")
            out.write(buf, 0, n)
        }
    }
}

object Http {
    /** Reads the head of the next request. Returns null if the connection closed before one started. */
    fun readRequest(input: InputStream): HttpRequest? {
        val head = readHead(input) ?: return null
        val lines = head.split("\r\n")
        val start = lines[0].split(" ")
        if (start.size != 3) throw IOException("invalid request")
        val headers = lines.drop(1).mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) {
                null
            } else {
                val name = line.substring(0, colon).trim().lowercase()
                val value = line.substring(colon + 1).trim()
                name to value
            }
        }.toMap()
        val target = start[1]
        val path = target.substringBefore('?')
        val query = if ('?' !in target) emptyMap() else parseQuery(target.substringAfter('?'))
        val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
        val body = if (isChunked) {
            ChunkedStream(input)
        } else {
            val length = headers["content-length"]?.toLongOrNull() ?: 0L
            if (length < 0) throw IOException("invalid Content-Length")
            LengthStream(input, length)
        }
        return HttpRequest(start[0], URLDecoder.decode(path, "UTF-8"), query, headers, body)
    }

    /** Turns "a=1&b=x%20y" into a map, decoding percent escapes. */
    private fun parseQuery(text: String): Map<String, String> =
        text.split('&').filter { it.isNotEmpty() }.associate { pair ->
            val key = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
            val value = URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
            key to value
        }

    fun respond(out: OutputStream, status: Int, json: JSONObject? = null, keepAlive: Boolean = true) {
        val body = json?.toString()?.toByteArray() ?: ByteArray(0)
        val head = buildString {
            append("HTTP/1.1 $status ${reason(status)}\r\nContent-Length: ${body.size}\r\n")
            if (json != null) append("Content-Type: application/json\r\n")
            append(if (keepAlive) "Connection: keep-alive\r\n\r\n" else "Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray() + body)
        out.flush()
    }

    private fun reason(status: Int) = when (status) {
        200 -> "OK"; 204 -> "No Content"; 400 -> "Bad Request"; 403 -> "Forbidden"
        404 -> "Not Found"; 409 -> "Conflict"; 422 -> "Unprocessable Entity"; else -> "Error"
    }

    private fun readHead(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        var matched = 0  // how many bytes of "\r\n\r\n" we have matched in a row
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (out.size() == 0) return null
                throw EOFException("connection closed inside the header")
            }
            out.write(b)
            matched = when {
                b == '\r'.code && matched % 2 == 0 -> matched + 1
                b == '\n'.code && matched % 2 == 1 -> matched + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) return out.toString("UTF-8").dropLast(4)
            if (out.size() > 64 * 1024) throw IOException("header too large")
        }
    }
}

/** Body of a request. `finished` says whether it was fully read (required to reuse the connection). */
abstract class BodyStream : InputStream() {
    abstract val finished: Boolean
    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }
}

private class LengthStream(private val input: InputStream, private var left: Long) : BodyStream() {
    override val finished get() = left == 0L
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left == 0L) return -1
        val n = input.read(b, off, minOf(len.toLong(), left).toInt())
        if (n < 0) throw EOFException("incomplete body")
        left -= n
        return n
    }
}

private class ChunkedStream(private val input: InputStream) : BodyStream() {
    private var left = 0L  // bytes left in the current chunk
    private var done = false
    override val finished get() = done

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (done) return -1
        if (left == 0L) {
            // The chunk size line is hex, optionally followed by ";extensions".
            val sizeText = line().substringBefore(';').trim()
            left = sizeText.toLongOrNull(16)?.takeIf { it >= 0 } ?: throw IOException("invalid chunk")
            if (left == 0L) {
                while (line().isNotEmpty()) Unit  // optional trailers, up to the blank line
                done = true
                return -1
            }
        }
        val n = input.read(b, off, minOf(len.toLong(), left).toInt())
        if (n < 0) throw EOFException("incomplete body")
        left -= n
        if (left == 0L && line().isNotEmpty()) throw IOException("missing CRLF")  // every chunk ends with CRLF
        return n
    }

    private fun line(): String {
        val out = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) throw EOFException()
            if (c == '\n'.code) return out.toString("UTF-8").trimEnd('\r')
            out.write(c)
            if (out.size() > 8192) throw IOException("line too long")
        }
    }
}

/**
 * Folder (relative to Downloads) and name to save a received file under. The name comes from the other device: it may
 * contain subfolders ("Photos/a.jpg") but must never escape Downloads, so "..", "." and empty parts are dropped.
 */
fun safeDestination(fileName: String): Pair<String, String> {
    val parts = fileName.replace('\\', '/').split('/').filter { it.isNotBlank() && it != "." && it != ".." }
    if (parts.isEmpty()) return "" to "file"
    return parts.dropLast(1).joinToString("/") to parts.last()
}
