// LocalSend client: lets the phone SEND files and text to the Mac and answer its announcements (/register).
// Presents the phone's certificate and only trusts the peer's certificate if its SHA-256 matches the fingerprint it
// announced (they are self-signed: no authority can vouch for them). Used by NotchLinkState.
package ar.talarico.notchlink

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

class SendException(message: String) : IOException(message)

/** Something to send: a file (`uri`) or a text (`uri` null, text in `info.preview`). */
data class Outgoing(val info: FileInfo, val uri: Uri?) {
    companion object {
        fun text(text: String): Outgoing {
            val id = UUID.randomUUID().toString()
            val size = text.toByteArray().size.toLong()
            return Outgoing(FileInfo(id, "$id.txt", size, "text/plain", preview = text), null)
        }

        /** Reads name, size and type of a picked or shared file. */
        fun file(context: Context, uri: Uri): Outgoing {
            var name = uri.lastPathSegment ?: "file"
            var size = 0L
            val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.let { displayName -> name = displayName }
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            return Outgoing(FileInfo(UUID.randomUUID().toString(), name, size, mime), uri)
        }
    }
}

object Client {
    private fun open(
        peer: Peer,
        endpoint: String,
        query: Map<String, String> = emptyMap(),
        timeoutMs: Int,
    ): HttpURLConnection {
        val conn = URL(peer.url(endpoint, query)).openConnection() as HttpURLConnection
        if (conn is HttpsURLConnection) {
            val pin = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
                    if (!sha256Hex(chain[0].encoded).equals(peer.id, ignoreCase = true)) {
                        throw CertificateException("certificate does not match the announced device")
                    }
                }
                override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
            }
            val tls = SSLContext.getInstance("TLS")
            tls.init(arrayOf(Identity.keyManager), arrayOf(pin), null)
            conn.sslSocketFactory = tls.socketFactory
            conn.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }  // identity is guaranteed by the pin above
        }
        conn.connectTimeout = 5000
        conn.readTimeout = timeoutMs
        conn.requestMethod = "POST"
        return conn
    }

    private fun postJson(
        peer: Peer,
        endpoint: String,
        json: JSONObject,
        timeoutMs: Int,
        query: Map<String, String> = emptyMap(),
    ): Pair<Int, String> {
        val conn = open(peer, endpoint, query, timeoutMs)
        try {
            val body = json.toString().toByteArray()
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            val responseStream = if (code < 400) conn.inputStream else conn.errorStream
            val text = responseStream?.use { String(it.readBytes()) } ?: ""
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    /** Sends a NotchLink message to the Mac: `{"notification": {...}}` or `{"command": "playpause"}`. */
    fun notchlink(context: Context, peer: Peer, message: JSONObject) {
        val (code, _) = postJson(peer, "notchlink", message, 5000)
        if (code !in 200..299) throw SendException(context.getString(R.string.error_peer, peer.info.alias, code))
    }

    /** Introduces us to the peer and returns its full details (name, battery…). The fingerprint is the TLS-verified one. */
    fun register(me: DeviceInfo, peer: Peer): DeviceInfo {
        val (code, body) = postJson(peer, "register", me.toJson(), 5000)
        if (code != 200) throw IOException("register: $code")
        return DeviceInfo.from(JSONObject(body)).copy(fingerprint = peer.id)  // the TLS pin already verified this certificate
    }

    /**
     * Sends files or text, blocking the thread. `progress` receives 0..1. If `cancelled()` turns true it stops and
     * calls /cancel on the other side. Throws SendException with a message ready to show the user.
     */
    fun send(
        context: Context,
        files: List<Outgoing>,
        me: DeviceInfo,
        peer: Peer,
        progress: (Float) -> Unit,
        cancelled: () -> Boolean,
    ) {
        val req = JSONObject()
            .put("info", me.toJson())
            .put("files", JSONObject().apply { files.forEach { put(it.info.id, it.info.toJson()) } })
        // 2 minutes: the Mac doesn't answer until the person taps "Accept".
        val (code, text) = postJson(peer, "prepare-upload", req, 120_000)
        when (code) {
            200 -> Unit
            204 -> {
                progress(1f)
                return
            }
            401 -> throw SendException(context.getString(R.string.error_pin_required, peer.info.alias))
            403 -> throw SendException(context.getString(R.string.error_declined, peer.info.alias))
            409, 429 -> throw SendException(context.getString(R.string.error_busy, peer.info.alias))
            else -> throw SendException(context.getString(R.string.error_peer, peer.info.alias, code))
        }
        val answer = JSONObject(text)
        val sessionId = answer.getString("sessionId")
        val tokens = answer.getJSONObject("files")
        val total = maxOf(files.sumOf { it.info.size }, 1L)
        var sent = 0L
        try {
            for (file in files) {
                val uri = file.uri ?: continue
                val token = tokens.optString(file.info.id, "").ifEmpty { continue }  // the other side may accept only some files
                val uploadQuery = mapOf("sessionId" to sessionId, "fileId" to file.info.id, "token" to token)
                val conn = open(peer, "upload", uploadQuery, 60_000)
                try {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/octet-stream")
                    conn.setFixedLengthStreamingMode(file.info.size)
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        conn.outputStream.use { out ->
                            val buf = ByteArray(256 * 1024)
                            while (true) {
                                if (cancelled()) throw SendException(context.getString(R.string.error_cancelled))
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                sent += n
                                progress(sent.toFloat() / total)
                            }
                        }
                    }
                    if (conn.responseCode != 200) {
                        throw SendException(context.getString(R.string.error_peer, peer.info.alias, conn.responseCode))
                    }
                } finally {
                    conn.disconnect()
                }
            }
        } catch (e: IOException) {
            // Tell the other side to release the session; if it doesn't answer, so be it.
            runCatching { postJson(peer, "cancel", JSONObject(), 3000, mapOf("sessionId" to sessionId)) }
            if (e is SendException) throw e
            throw SendException(context.getString(R.string.error_connection_lost, peer.info.alias))
        }
        progress(1f)
    }
}
