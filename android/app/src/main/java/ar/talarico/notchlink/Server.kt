// LocalSend HTTPS server on port 53317: lets the phone RECEIVE files and text from the Mac.
// Serves /register (discovery), /prepare-upload (asks permission via Listener.ask), /upload (saves to Downloads
// through MediaStore) and /cancel. Started by NotchLinkService; one thread per connection.
package ar.talarico.notchlink

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import javax.net.ssl.SSLContext
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

class Server(private val context: Context, private val listener: Listener) {
    interface Listener {
        fun me(): DeviceInfo
        /** Whether to serve the device with this fingerprint (from its TLS certificate, not the one claimed in the JSON). */
        fun allowed(fingerprint: String): Boolean
        fun peerSeen(peer: Peer)
        /** Called on a background thread; blocks until the person decides. true = accept. */
        fun ask(request: Incoming): Boolean
        fun text(text: String, from: Peer)
        /** NotchLink command from the device with this fingerprint, e.g. "ring". false = unknown or not allowed. */
        fun command(name: String, fingerprint: String): Boolean
        fun progress(received: Long, total: Long, from: Peer)
        /** `complete` is false if the sender cancelled or the connection dropped. */
        fun finished(saved: List<Received>, complete: Boolean, from: Peer)
    }

    private class Session(
        val id: String,
        val sender: Peer,
        val files: Map<String, Pair<FileInfo, String>>,  // fileId → (info, token)
        val total: Long,
    ) {
        val started = mutableSetOf<String>()
        val done = mutableSetOf<String>()
        val saved = mutableListOf<Received>()
        var received = 0L
        var reported = 0L
    }

    private val lock = Any()
    private var session: Session? = null
    private var asking = false
    private var socket: SSLServerSocket? = null

    fun start() {
        // Any client certificate is accepted because they are self-signed: `allowed` decides who gets in, by fingerprint.
        val anyClient = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException()
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        val ssl = SSLContext.getInstance("TLS")
        ssl.init(arrayOf(Identity.keyManager), arrayOf(anyClient), null)
        val server = (ssl.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
            // Require a client certificate: its fingerprint is the sender's real identity (the JSON can be forged).
            needClientAuth = true
            reuseAddress = true
            bind(InetSocketAddress(PORT))
        }
        socket = server
        thread(name = "notchlink-server") {
            while (!server.isClosed) {
                val client = try { server.accept() } catch (_: IOException) { break }
                thread(name = "notchlink-conn") { serve(client) }
            }
        }
    }

    fun stop() {
        socket?.close()
    }

    private class Reply(val status: Int, val json: JSONObject? = null, val keepAlive: Boolean = true)

    private fun serve(socket: Socket) = socket.use {
        val ip = socket.inetAddress.hostAddress?.removePrefix("::ffff:") ?: return
        val input = BufferedInputStream(socket.getInputStream(), 256 * 1024)
        val output = BufferedOutputStream(socket.getOutputStream())
        try {
            val sender = runCatching {
                (socket as SSLSocket).startHandshake()
                sha256Hex(socket.session.peerCertificates[0].encoded)
            }.getOrNull()
            // Without a certificate or permission nothing is answered (not even /info).
            if (sender == null || !listener.allowed(sender)) {
                Http.readRequest(input)
                Http.respond(output, 403, null, false)
                return
            }
            while (true) {
                val req = Http.readRequest(input) ?: return
                val reply = try { route(req, ip, sender) } catch (e: IOException) { Reply(500, keepAlive = false) }
                val keepAlive = reply.keepAlive && req.body.finished && req.headers["connection"] != "close"
                Http.respond(output, reply.status, reply.json, keepAlive)
                if (!keepAlive) return
            }
        } catch (_: IOException) {
        }
    }

    private fun route(req: HttpRequest, ip: String, sender: String): Reply {
        val api = "/api/localsend/v2/"
        if (!req.path.startsWith(api)) return Reply(404, keepAlive = false)
        return when (req.method to req.path.removePrefix(api)) {
            "POST" to "register" -> {
                val info = DeviceInfo.from(JSONObject(String(req.readBody(64 * 1024)))).copy(fingerprint = sender)
                listener.peerSeen(Peer(info, ip))
                Reply(200, listener.me().toJson())
            }
            "POST" to "notchlink" -> {
                val message = try {
                    JSONObject(String(req.readBody(64 * 1024)))
                } catch (_: JSONException) {
                    return Reply(400, keepAlive = false)
                }
                Reply(if (listener.command(message.optString("command"), sender)) 204 else 403)
            }
            "GET" to "info" -> Reply(200, listener.me().toJson())
            "POST" to "prepare-upload" -> prepare(req, ip, sender)
            "POST" to "upload" -> upload(req, ip)
            "POST" to "cancel" -> {
                req.readBody(64 * 1024)
                synchronized(lock) {
                    val s = session
                    if (s != null && s.id == req.query["sessionId"] && s.sender.ip == ip) end(complete = false)
                }
                Reply(200)
            }
            else -> Reply(404, keepAlive = false)
        }
    }

    private fun prepare(req: HttpRequest, ip: String, fingerprint: String): Reply {
        // 64 MB: requests carry the file list and sometimes thumbnails in `preview`.
        val body = try {
            JSONObject(String(req.readBody(64 shl 20)))
        } catch (_: Exception) {
            return Reply(400, keepAlive = false)
        }
        // Identity comes from the certificate, not from what the request claims.
        val sender = Peer(DeviceInfo.from(body.getJSONObject("info")).copy(fingerprint = fingerprint), ip)
        val filesJson = body.getJSONObject("files")
        val files = filesJson.keys().asSequence().map { FileInfo.from(filesJson.getJSONObject(it)) }.toList()
        if (files.isEmpty()) return Reply(400)
        listener.peerSeen(sender)
        // A text message arrives as a single text/plain with its content in preview: there is nothing to upload.
        val only = files.singleOrNull()
        if (only?.preview != null && only.fileType.startsWith("text/")) {
            listener.text(only.preview, sender)
            return Reply(204)
        }
        synchronized(lock) {
            // If the same sender asks again, its previous session is stale (it dropped without calling /cancel).
            if (session?.sender?.ip == ip) end(complete = false)
            if (session != null || asking) return Reply(409)
            asking = true
        }
        val accepted = try {
            listener.ask(Incoming(sender, files))
        } finally {
            synchronized(lock) { asking = false }
        }
        if (!accepted) return Reply(403)
        val map = files.associate { it.id to (it to UUID.randomUUID().toString()) }
        val s = Session(UUID.randomUUID().toString(), sender, map, files.sumOf { it.size })
        synchronized(lock) { session = s }
        listener.progress(0, s.total, sender)
        val tokens = JSONObject().apply { map.forEach { (id, pair) -> put(id, pair.second) } }
        return Reply(200, JSONObject().put("sessionId", s.id).put("files", tokens))
    }

    private fun upload(req: HttpRequest, ip: String): Reply {
        val fileId = req.query["fileId"]
        val s: Session
        val entry: FileInfo
        synchronized(lock) {
            val current = session
            val pair = current?.files?.get(fileId)
            val allowed = current != null && pair != null &&
                current.id == req.query["sessionId"] &&
                current.sender.ip == ip &&
                pair.second == req.query["token"] &&
                fileId !in current.started
            if (!allowed) return Reply(403, keepAlive = false)
            current.started += fileId!!
            s = current
            entry = pair.first
        }

        val (folder, name) = safeDestination(entry.fileName)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, entry.fileType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/" + folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)  // hidden from other apps until the upload finishes
        }
        val uri: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return Reply(500, keepAlive = false)
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            resolver.openOutputStream(uri)!!.use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = req.body.read(buf)
                    if (n < 0) break
                    if (synchronized(lock) { session !== s }) throw IOException("cancelled")
                    out.write(buf, 0, n)
                    digest.update(buf, 0, n)
                    addProgress(s, n)
                }
            }
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            // Dropped mid-file: close the session so it doesn't block the next ones.
            synchronized(lock) { if (session === s) end(complete = false) }
            return Reply(500, keepAlive = false)
        }

        val expected = entry.sha256
        val ok = expected == null || sha256HexOf(digest).equals(expected, ignoreCase = true)
        if (ok) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } else {
            resolver.delete(uri, null, null)
        }
        synchronized(lock) {
            if (session !== s) return Reply(409)
            if (ok) s.saved += Received(uri, name, entry.fileType, entry.size)
            s.done += fileId!!
            if (s.done.size == s.files.size) end(complete = true)
        }
        return Reply(if (ok) 200 else 422)
    }

    private fun addProgress(s: Session, n: Int) {
        val report = synchronized(lock) {
            s.received += n
            // Report every ~1% so the UI and the notification aren't flooded.
            if (s.received - s.reported >= maxOf(s.total / 100, 1) || s.received >= s.total) {
                s.reported = s.received
                true
            } else false
        }
        if (report) listener.progress(s.received, s.total, s.sender)
    }

    /** Call with `lock` held. */
    private fun end(complete: Boolean) {
        val s = session ?: return
        session = null
        listener.finished(s.saved.toList(), complete, s.sender)
    }

    private fun sha256HexOf(d: MessageDigest) = d.digest().joinToString("") { "%02X".format(it) }
}

/** A file already saved in Downloads. */
data class Received(val uri: Uri, val name: String, val mime: String, val size: Long)
