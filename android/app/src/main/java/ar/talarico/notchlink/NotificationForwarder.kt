// Forwards the phone's notifications to the Mac's notch. Android pushes each new notification (no polling, so no
// battery cost while idle); it is sent only if the Mac is on the network and the notification makes sound or vibrates
// (silent, ongoing and group-summary ones are ignored). Verification codes get copied on the Mac.
// Enabled from MainActivity (Settings → Notification access).
package ar.talarico.notchlink

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import kotlin.concurrent.thread

class NotificationForwarder : NotificationListenerService() {
    // Apps often re-post the same notification (e.g. when another message arrives): don't resend identical text.
    private val sent = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 50
    }

    /** Android binds this service again after killing the app, which makes it a chance to restart the main one. */
    override fun onListenerConnected() = KeepAlive.revive(this)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val notif = sbn.notification
        if (sbn.packageName == packageName || sbn.isOngoing || !sbn.isClearable) return
        if (notif.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ranking = Ranking()
        val hasRanking = currentRanking?.getRanking(sbn.key, ranking) == true
        if (hasRanking && ranking.importance < NotificationManager.IMPORTANCE_DEFAULT) return
        val title = notif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bodyText = notif.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: notif.extras.getCharSequence(Notification.EXTRA_TEXT)
        val text = bodyText?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        if (sent[sbn.key] == title + text) return
        sent[sbn.key] = title + text

        NotchLink.init(this)
        val mac = NotchLink.peers.toList().firstOrNull { !it.info.isMobile } ?: return
        val app = runCatching {
            val appInfo = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        }.getOrDefault(sbn.packageName)
        val notification = JSONObject().put("app", app).put("title", title).put("text", text.take(500))
        verificationCode("$title $text")?.let { notification.put("code", it) }
        val message = JSONObject().put("notification", notification)
        thread(name = "notchlink-notify") { runCatching { Client.notchlink(this, mac, message) } }
    }

    companion object {
        // Matches notification text, which can be in any language, so the keywords stay multilingual.
        private val keywords = Regex("(?i)c[oó]digo|code|verific|otp|clave|pin|token|contraseña|password|senha")
        private val digits = Regex("(?<!\\d-)(?<!\\d)(\\d{4,8})(?![\\d-])")

        /** The verification code in the text (4 to 8 digits, if the text mentions a code), or null. */
        fun verificationCode(text: String): String? =
            if (keywords.containsMatchIn(text)) digits.find(text)?.groupValues?.get(1) else null

        /** true if the user granted NotchLink notification access. */
        fun enabled(context: Context): Boolean {
            val me = ComponentName(context, NotificationForwarder::class.java).flattenToString()
            val enabledListeners = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            return enabledListeners?.contains(me) == true
        }
    }
}
