// Types and constants of the LocalSend v2 protocol (https://github.com/localsend/protocol), as JSON via org.json.
// Used by Server (receive), Client (send) and Discovery (multicast announcements). Same protocol as NotchLink on the Mac.
package ar.talarico.notchlink

import android.net.Uri
import org.json.JSONObject
import java.security.MessageDigest

const val PORT = 53317
const val MULTICAST_GROUP = "224.0.0.167"
const val PROTOCOL_VERSION = "2.2"
val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

/** How a device introduces itself. `fingerprint` = SHA-256 of its TLS certificate (uppercase hex). */
data class DeviceInfo(
    val alias: String,
    val deviceModel: String?,
    val deviceType: String?,
    val fingerprint: String,
    val port: Int = PORT,
    val protocol: String = "https",
    val announce: Boolean? = null,
    /** NotchLink extension (LocalSend ignores unknown fields): battery in % and whether it is charging. */
    val battery: Int? = null,
    val charging: Boolean? = null,
    /** NotchLink extension: the Mac's displays as [x, y, width, height, scale] in points (see MacScreenView.layout). */
    val screens: List<List<Float>>? = null,
    /** NotchLink extension: the Mac's Wi-Fi hardware address, used to wake it (see WakeOnLan). */
    val wake: String? = null,
    /** NotchLink extension: its addresses on a VPN such as Tailscale, where it can be reached from another network. */
    val vpn: List<String> = emptyList(),
) {
    val isMobile get() = deviceType == "mobile"

    fun toJson(): JSONObject = JSONObject().apply {
        put("alias", alias)
        put("version", PROTOCOL_VERSION)
        put("deviceModel", deviceModel)
        put("deviceType", deviceType)
        put("fingerprint", fingerprint)
        put("port", port)
        put("protocol", protocol)
        put("download", false)
        if (announce != null) put("announce", announce)
        if (battery != null) put("battery", battery)
        if (charging != null) put("charging", charging)
        if (screens != null) put("screens", org.json.JSONArray(screens.map { org.json.JSONArray(it) }))
        if (wake != null) put("wake", wake)
        if (vpn.isNotEmpty()) put("vpn", org.json.JSONArray(vpn))
    }

    companion object {
        fun from(o: JSONObject) = DeviceInfo(
            alias = o.getString("alias"),
            deviceModel = o.optStringOrNull("deviceModel"),
            deviceType = o.optStringOrNull("deviceType"),
            fingerprint = o.getString("fingerprint"),
            port = o.optInt("port", PORT),
            protocol = o.optString("protocol", "https"),
            announce = if (o.has("announce")) o.optBoolean("announce") else null,
            screens = o.optJSONArray("screens")?.let { list ->
                (0 until list.length()).mapNotNull { i ->
                    val screen = list.optJSONArray(i)?.takeIf { it.length() == 5 }
                    screen?.let { values -> (0 until 5).map { values.getDouble(it).toFloat() } }
                }
            },
            wake = o.optStringOrNull("wake"),
            // Only a few: each one that doesn't answer costs a wait.
            vpn = o.optJSONArray("vpn")?.let { list ->
                (0 until list.length()).map(list::optString).filter(IPV4::matches).take(4)
            }.orEmpty(),
        )
    }
}

/** One file of a transfer. A text message travels as a text/plain "file" with its content in `preview`. */
data class FileInfo(
    val id: String,
    val fileName: String,
    val size: Long,
    val fileType: String,
    val sha256: String? = null,
    val preview: String? = null,
    /** NotchLink extension: a photo of a page, which the Mac turns into a PDF with the others of the transfer. */
    val scan: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("fileName", fileName)
        put("size", size)
        put("fileType", fileType)
        if (sha256 != null) put("sha256", sha256)
        if (preview != null) put("preview", preview)
        if (scan) put("scan", true)
    }

    companion object {
        fun from(o: JSONObject) = FileInfo(
            id = o.getString("id"),
            fileName = o.getString("fileName"),
            size = o.getLong("size"),
            fileType = o.optString("fileType", "application/octet-stream"),
            sha256 = o.optStringOrNull("sha256"),
            preview = o.optStringOrNull("preview"),
            scan = o.optBoolean("scan"),
        )
    }
}

/** A discovered device, with the IP we saw it on. */
data class Peer(val info: DeviceInfo, val ip: String) {
    val id get() = info.fingerprint

    /** false if we reach it through a VPN: it may be far away. */
    val isNearby get() = ip !in info.vpn

    /** The same device at each address it may answer at: where it was last seen, then its VPN. */
    fun everywhere() = (listOf(ip) + info.vpn).distinct().map { copy(ip = it) }

    /** URL of a v2 API endpoint, e.g. `url("prepare-upload")`. */
    fun url(endpoint: String, query: Map<String, String> = emptyMap()): String {
        val queryString = query.entries.joinToString("&") { "${it.key}=${Uri.encode(it.value)}" }
        val q = if (query.isEmpty()) "" else "?$queryString"
        val host = if (ip.contains(':')) "[$ip]" else ip
        return "${info.protocol}://$host:${info.port}/api/localsend/v2/$endpoint$q"
    }
}

/** Incoming file request, used to ask "Accept?". */
data class Incoming(val sender: Peer, val files: List<FileInfo>) {
    val totalSize get() = files.sumOf { it.size }
}

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02X".format(it) }

// optString returns the text "null" for JSON nulls; this returns a real null.
private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else optString(key)
