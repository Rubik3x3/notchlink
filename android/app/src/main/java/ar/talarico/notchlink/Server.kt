// LocalSend HTTPS server on port 53317: lets the phone RECEIVE files and text from the Mac.
// Serves /register (discovery), /prepare-upload (asks permission via Listener.ask), /upload (saves to Downloads
// through MediaStore), /resume (continue a file after a dropped connection), /cancel and NotchLink's own /notchlink. Started by NotchLinkService; one thread per connection.
package ar.talarico.notchlink

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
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
        /**
         * Command from the Mac with this fingerprint: `ring`, `stopring`, `scan`, `silence`, `reply` or `dismiss`;
         * `id` is the notification it is about and `text` the answer. false = unknown, not allowed or not possible.
         */
        fun command(name: String, id: String, text: String, fingerprint: String): Boolean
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
        val partial = mutableMapOf<String, PartialFile>()
        val done = mutableSetOf<String>()
        val saved = mutableListOf<Received>()
        var received = 0L
        var reported = 0L
    }

    /** A file being received. It outlives a dropped connection, so the sender can continue where it stopped. */
    private class PartialFile(val uri: Uri, val name: String, val out: OutputStream) {
        val digest: MessageDigest = MessageDigest.getInstance("SHA-256")
        var received = 0L
        /** The connection writing to it. A newer one takes over by changing it, and the old one stops. */
        var owner = Any()
    }

    private val lock = Any()
    private val expiry = Handler(Looper.getMainLooper())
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
                val reply = try {
                    route(req, ip, sender)
                } catch (_: IOException) {
                    Reply(500, keepAlive = false)
                } catch (_: JSONException) {
                    // Broken JSON or a missing field. Uncaught, it would close the app.
                    Reply(400, keepAlive = false)
                }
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
                val done = listener.command(
                    message.optString("command"), message.optString("id"), message.optString("text"), sender,
                )
                Reply(if (done) 204 else 403)
            }
            "GET" to "info" -> Reply(200, listener.me().toJson())
            "POST" to "prepare-upload" -> prepare(req, ip, sender)
            "POST" to "upload" -> upload(req, ip)
            "GET" to "resume" -> resume(req, ip)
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
        val s: Session
        val entry: FileInfo
        val file: PartialFile
        val owner = Any()
        synchronized(lock) {
            val (current, info) = sessionFile(req, ip) ?: return Reply(403, keepAlive = false)
            if (info.id in current.done) return Reply(403, keepAlive = false)
            val interrupted = current.partial[info.id]
            if (interrupted != null && req.query["offset"] != "${interrupted.received}") return Reply(403, keepAlive = false)
            file = interrupted ?: createFile(info) ?: return Reply(500, keepAlive = false)
            file.owner = owner
            current.partial[info.id] = file
            s = current
            entry = info
        }

        val buf = ByteArray(256 * 1024)
        while (true) {
            val n = try {
                req.body.read(buf)
            } catch (_: IOException) {
                // The connection dropped. NotchLink senders ask to continue; others start over, so don't block them.
                synchronized(lock) {
                    if (session === s && file.owner === owner) {
                        if ("resume" in req.query) expire(file, s) else end(complete = false)
                    }
                }
                return Reply(500, keepAlive = false)
            }
            if (n < 0) break
            synchronized(lock) {
                // Cancelled, or the sender came back on another connection.
                if (session !== s || file.owner !== owner) return Reply(409, keepAlive = false)
                try {
                    file.out.write(buf, 0, n)
                } catch (_: IOException) {
                    end(complete = false)  // storage full: continuing wouldn't help
                    return Reply(500, keepAlive = false)
                }
                file.digest.update(buf, 0, n)
                file.received += n
            }
            addProgress(s, n)
        }

        synchronized(lock) {
            if (session !== s || file.owner !== owner) return Reply(409, keepAlive = false)
            runCatching { file.out.close() }
            s.partial -= entry.id
            val expected = entry.sha256
            val ok = expected == null || sha256HexOf(file.digest).equals(expected, ignoreCase = true)
            if (ok) {
                val finished = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                context.contentResolver.update(file.uri, finished, null, null)
                s.saved += Received(file.uri, file.name, entry.fileType, entry.size)
            } else {
                context.contentResolver.delete(file.uri, null, null)
            }
            s.done += entry.id
            if (s.done.size == s.files.size) end(complete = true)
            return Reply(if (ok) 200 else 422)
        }
    }

    /** Where to continue a file. Also takes it away from the old connection, which may look alive for a while. */
    private fun resume(req: HttpRequest, ip: String): Reply = synchronized(lock) {
        val (s, info) = sessionFile(req, ip) ?: return Reply(403, keepAlive = false)
        val file = s.partial[info.id]
        if (file != null) {
            file.owner = Any()
            expire(file, s)
        }
        Reply(200, JSONObject().put("offset", file?.received ?: 0L).put("done", info.id in s.done))
    }

    /** The open session and the file a request is about, if its ids and token are right. Call with `lock` held. */
    private fun sessionFile(req: HttpRequest, ip: String): Pair<Session, FileInfo>? {
        val s = session?.takeIf { it.id == req.query["sessionId"] && it.sender.ip == ip } ?: return null
        val (info, token) = s.files[req.query["fileId"]] ?: return null
        return if (token == req.query["token"]) s to info else null
    }

    /** Ends the session if nobody continues `file` in time. Call with `lock` held. */
    private fun expire(file: PartialFile, s: Session) {
        val owner = file.owner
        expiry.postDelayed({
            // Deleting files is slow: not on the main thread.
            thread { synchronized(lock) { if (session === s && file.owner === owner) end(complete = false) } }
        }, RESUME_WINDOW_MS)
    }

    private fun createFile(info: FileInfo): PartialFile? {
        val (folder, name) = safeDestination(info.fileName)
        // Android's own type for the extension, not the sender's: if they differ, a repeated name becomes "a.bin (1)".
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, type ?: "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/" + folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)  // hidden from other apps until the upload finishes
        }
        return runCatching {
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            PartialFile(uri, name, context.contentResolver.openOutputStream(uri)!!)
        }.getOrNull()
    }

    private fun addProgress(s: Session, n: Int) {
        val report = synchronized(lock) {
            if (session !== s) return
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
        for (file in s.partial.values) {
            runCatching { file.out.close() }
            context.contentResolver.delete(file.uri, null, null)
        }
        listener.finished(s.saved.toList(), complete, s.sender)
    }

    private companion object {
        const val RESUME_WINDOW_MS = 60_000L  // how long a file cut off halfway waits for its sender to come back
    }

    private fun sha256HexOf(d: MessageDigest) = d.digest().joinToString("") { "%02X".format(it) }
}

/** A file already saved in Downloads. */
data class Received(val uri: Uri, val name: String, val mime: String, val size: Long)
