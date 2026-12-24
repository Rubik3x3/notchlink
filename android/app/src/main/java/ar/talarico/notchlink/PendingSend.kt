// The send in progress, saved so it continues if Android kills the app halfway: with little memory left it kills even
// foreground services, and it often does when the user leaves the app. Written and read by NotchLink (NotchLinkState).
package ar.talarico.notchlink

import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/** `session` is what the other device answered when it accepted (see Client.send); null while it hasn't. */
data class PendingSend(
    val peer: Peer,
    val files: List<Outgoing>,
    val started: Long,
    val session: JSONObject? = null,
) {
    /** Replaces the one saved before. Waits for the disk, because the process can die at any moment. */
    fun save(prefs: SharedPreferences) {
        val list = JSONArray(files.map { JSONObject().put("info", it.info.toJson()).put("uri", it.uri?.toString()) })
        val json = JSONObject()
            .put("ip", peer.ip).put("info", peer.info.toJson())
            .put("files", list).put("started", started).put("session", session)
        prefs.edit(commit = true) { putString(KEY, json.toString()) }
    }

    companion object {
        private const val KEY = "pendingSend"

        /** The send that was in progress when the app died, or null if it ended. */
        fun load(prefs: SharedPreferences): PendingSend? = runCatching {
            val o = JSONObject(prefs.getString(KEY, null)!!)
            val list = o.getJSONArray("files")
            val files = (0 until list.length()).map { i ->
                val file = list.getJSONObject(i)
                val uri = if (file.has("uri")) Uri.parse(file.getString("uri")) else null
                Outgoing(FileInfo.from(file.getJSONObject("info")), uri)
            }
            val peer = Peer(DeviceInfo.from(o.getJSONObject("info")), o.getString("ip"))
            PendingSend(peer, files, o.getLong("started"), o.optJSONObject("session"))
        }.getOrNull()

        /** Forgets it: it ended, well or badly. */
        fun clear(prefs: SharedPreferences) = prefs.edit(commit = true) { remove(KEY) }
    }
}
