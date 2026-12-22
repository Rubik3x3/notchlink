// Forwards the phone's notifications and incoming calls to the Mac's notch, and carries out what the Mac asks back:
// answer, dismiss or silence. Android pushes each notification (no polling, so no battery cost while idle). Only those
// that make sound or vibrate are sent. Enabled from the app (Setup → notification access).
package ar.talarico.notchlink

import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject

class NotificationForwarder : NotificationListenerService() {
    // Apps often re-post the same notification (e.g. when another message arrives): don't resend identical text.
    private val sent = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 50
    }
    /** Key of the notification of the call that is ringing, or null. */
    @Volatile private var ringing: String? = null

    /** Android binds this service again after killing the app, which makes it a chance to restart the main one. */
    override fun onListenerConnected() {
        connected = this
        KeepAlive.revive(this)
        restoreRinger()  // in case the app was killed during a silenced call
    }

    override fun onListenerDisconnected() {
        connected = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val notif = sbn.notification
        val title = notif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        if (notif.category == Notification.CATEGORY_CALL) return onCall(sbn, title)

        if (sbn.isOngoing || !sbn.isClearable) return
        if (notif.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ranking = Ranking()
        val hasRanking = currentRanking?.getRanking(sbn.key, ranking) == true
        if (hasRanking && ranking.importance < NotificationManager.IMPORTANCE_DEFAULT) return
        if (isOwnMessage(notif)) return
        val bodyText = notif.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: notif.extras.getCharSequence(Notification.EXTRA_TEXT)
        val text = bodyText?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        // Two messages can say the same thing ("ok", "ok"): in chats, the time tells them apart.
        val version = title + text + if (notif.category == Notification.CATEGORY_MESSAGE) notif.`when` else ""
        if (sent.put(sbn.key, version) == version) return

        val notification = JSONObject()
            .put("id", sbn.key)
            .put("app", appName(sbn.packageName))
            .put("title", title)
            .put("text", text.take(500))
            .put("canReply", replyAction(notif) != null)
        verificationCode("$title $text")?.let { notification.put("code", it) }
        send(JSONObject().put("notification", notification))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key == ringing) return callEnded()
        if (sent.remove(sbn.key) != null) send(JSONObject().put("command", "dismissed").put("id", sbn.key))
    }

    // MARK: Calls

    /** Phone apps and chats post one notification while a call rings and change it once it is answered. */
    private fun onCall(sbn: StatusBarNotification, name: String) {
        val callType = sbn.notification.extras.getInt("android.callType")  // Notification.EXTRA_CALL_TYPE, Android 12
        if (!isIncomingCall(callType, hasFullScreen = sbn.notification.fullScreenIntent != null)) {
            if (sbn.key == ringing) callEnded()
            return
        }
        if (sbn.key == ringing) return
        ringing = sbn.key
        sendCall(sbn.key, name.ifEmpty { appName(sbn.packageName) }, ringing = true)
    }

    private fun callEnded() {
        val id = ringing ?: return
        ringing = null
        restoreRinger()
        sendCall(id, "", ringing = false)
    }

    private fun sendCall(id: String, name: String, ringing: Boolean) =
        send(JSONObject().put("call", JSONObject().put("id", id).put("name", name).put("ringing", ringing)))

    /**
     * Silences the phone until the call that is ringing ends. The caller hears it ring as usual. false if nothing is
     * ringing or Android doesn't allow it.
     */
    @Synchronized  // the call may end meanwhile, on the main thread
    fun silenceCall(): Boolean {
        if (ringing == null) return false
        val audio = getSystemService(AudioManager::class.java)
        if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT) return true
        // Saved to disk first: if the app dies during the call, the phone must not stay silent.
        prefs.edit().putInt(RINGER, audio.ringerMode).commit()
        return runCatching { audio.ringerMode = AudioManager.RINGER_MODE_SILENT }.isSuccess
    }

    @Synchronized
    private fun restoreRinger() {
        if (!prefs.contains(RINGER)) return
        val before = prefs.getInt(RINGER, AudioManager.RINGER_MODE_NORMAL)
        runCatching { getSystemService(AudioManager::class.java).ringerMode = before }
        prefs.edit().remove(RINGER).apply()
    }

    private val prefs get() = getSharedPreferences("ringer", Context.MODE_PRIVATE)

    // MARK: Answering

    /** Answers the notification with this key, as if typed in its "Reply" field. false if it is gone or can't be. */
    fun reply(key: String, text: String): Boolean {
        val sbn = activeNotifications.orEmpty().firstOrNull { it.key == key } ?: return false
        val action = replyAction(sbn.notification) ?: return false
        val answers = Bundle()
        action.remoteInputs.forEach { answers.putCharSequence(it.resultKey, text) }
        val intent = Intent()
        RemoteInput.addResultsToIntent(action.remoteInputs, intent, answers)
        return runCatching { action.actionIntent.send(this, 0, intent) }.isSuccess
    }

    private fun replyAction(notif: Notification): Notification.Action? =
        notif.actions.orEmpty().firstOrNull { action -> action.remoteInputs.orEmpty().any { it.allowFreeFormInput } }

    /** Chats re-post the conversation after you write in it: that isn't news for the Mac. */
    private fun isOwnMessage(notif: Notification): Boolean {
        @Suppress("DEPRECATION") val messages = notif.extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        val last = messages?.lastOrNull() as? Bundle ?: return false
        // Android leaves the sender out of the messages written by the phone's owner.
        return last.getCharSequence("sender").isNullOrEmpty() && !last.containsKey("sender_person")
    }

    private fun appName(packageName: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    private fun send(message: JSONObject) {
        NotchLink.init(this)
        MacMessages.send(this, message)
    }

    companion object {
        private const val RINGER = "ringerBefore"

        /** The running listener, to carry out what the Mac asks; null while notification access is off. */
        @Volatile var connected: NotificationForwarder? = null
            private set

        // Matches notification text, which can be in any language, so the keywords stay multilingual.
        private val keywords = Regex("(?i)c[oó]digo|code|verific|otp|clave|pin|token|contraseña|password|senha")
        private val digits = Regex("(?<!\\d-)(?<!\\d)(\\d{4,8})(?![\\d-])")

        /** The verification code in the text (4 to 8 digits, if the text mentions a code), or null. */
        fun verificationCode(text: String): String? =
            if (keywords.containsMatchIn(text)) digits.find(text)?.groupValues?.get(1) else null

        /**
         * Whether a call notification is for a call that is ringing. `callType` is Android 12's (1 incoming, 2 ongoing,
         * 3 screening, 0 unknown). Without it, only an incoming call asks to fill the screen.
         */
        fun isIncomingCall(callType: Int, hasFullScreen: Boolean) = callType == 1 || (callType == 0 && hasFullScreen)

        private fun component(context: Context) = ComponentName(context, NotificationForwarder::class.java)

        /** true if the user granted NotchLink notification access. */
        fun enabled(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))

        /** The system screen where notification access is granted, opened on NotchLink where Android allows it. */
        fun settings(context: Context): Intent =
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString(),
                )
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
    }
}
