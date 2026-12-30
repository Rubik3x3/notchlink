// Shared app state (devices, current transfer, incoming request, received files) and its actions.
// Written by NotchLinkService (network) and the UI; Compose screens read it directly because it is observable state.
// Every state change happens on the main thread (`main`), as Compose requires.
package ar.talarico.notchlink

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

enum class Phase { Waiting, Running, Done, Failed }

/** A transfer in progress or just finished. `peerId` is the other device; `message` is the error if it failed. */
data class Transfer(
    val peerId: String,
    val peerName: String,
    val title: String,
    val sending: Boolean,
    val total: Long,
    val progress: Float = 0f,
    val phase: Phase = Phase.Waiting,
    val message: String? = null,
    val started: Long = System.currentTimeMillis(),
) {
    /** Bytes per second; null at the start, while the number isn't reliable yet. */
    val speed: Double?
        get() {
            val secs = (System.currentTimeMillis() - started) / 1000.0
            return if (secs > 0.5 && progress > 0f) progress * total / secs else null
        }
}

object NotchLink {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private val prefs by lazy { app.getSharedPreferences("notchlink", Context.MODE_PRIVATE) }
    private val lastSeen = ConcurrentHashMap<String, Long>()
    private var decision: CompletableFuture<Boolean>? = null
    @Volatile private var cancelSend = false
    /** A thread is sending [PendingSend]. Main thread only. */
    private var sending = false

    val peers = mutableStateListOf<Peer>()
    val recent = mutableStateListOf<Received>()
    var transfer by mutableStateOf<Transfer?>(null)
        private set
    var incoming by mutableStateOf<Incoming?>(null)
        private set
    /** Short notice at the top of the screen (e.g. "Copied from Mac"). */
    var banner by mutableStateOf<String?>(null)
    /** The Mac is making this phone ring (see Ringer). Written by NotchLinkService; RingActivity closes when it ends. */
    var ringing by mutableStateOf(false)
    var autoAccept by mutableStateOf(false)
        private set
    /**
     * Private mode: only trusted devices are served, and what is announced over multicast (which anyone on the
     * network can read) carries no name, model or battery.
     */
    var privateMode by mutableStateOf(true)
        private set
    var trusted by mutableStateOf(emptySet<String>())
        private set
    /** The user wants new photos and screenshots to appear in the Mac's notch (see LatestPhoto). */
    var sharePhotos by mutableStateOf(false)
        private set
    var alias by mutableStateOf("")
        private set
    /** Enough transfers went well to ask for a star, and it wasn't asked yet. Shown by StarAlert, only once ever. */
    var starDue by mutableStateOf(false)
        private set
    /** The user tapped "Turn off" in the notification: nothing restarts the service until the app opens or a reboot. */
    var turnedOff: Boolean
        get() = prefs.getBoolean("turnedOff", false)
        set(value) = prefs.edit().putBoolean("turnedOff", value).apply()
    /** A NotchLink screen is visible. NotchLinkService adjusts how much it announces and listens based on this. */
    var foreground = false
        private set
    var onForegroundChange: ((Boolean) -> Unit)? = null

    fun setVisible(visible: Boolean) {
        foreground = visible
        onForegroundChange?.invoke(visible)
    }

    /** Resolves a string resource from non-Compose code (service, network threads, state). */
    fun str(@StringRes id: Int, vararg args: Any): String = app.getString(id, *args)

    /** Resolves a plurals resource for `count`; the count is also the first format argument. */
    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String =
        app.resources.getQuantityString(id, count, count, *args)

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        Identity.ensure()
        autoAccept = prefs.getBoolean("autoAccept", false)
        privateMode = prefs.getBoolean("privateMode", true)
        sharePhotos = prefs.getBoolean("sharePhotos", false)
        updateStarDue()
        trusted = prefs.getStringSet("trusted", emptySet())!!.toSet()
        // The name the user gave the phone (Settings → About phone), not an invented one.
        val deviceName = Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME)
        alias = deviceName?.takeIf { it.isNotBlank() } ?: Build.MODEL
    }

    /** Our own details. With `announce` (sent over multicast) and private mode on, nothing personal is included. */
    fun me(announce: Boolean? = null): DeviceInfo {
        if (announce != null && privateMode) {
            return DeviceInfo("Android", null, "mobile", Identity.fingerprint, announce = announce)
        }
        val battery = app.getSystemService(BatteryManager::class.java)
        return DeviceInfo(
            alias, Build.MODEL, "mobile", Identity.fingerprint,
            announce = announce,
            battery = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            charging = battery.isCharging,
            vpn = Discovery.vpnAddresses(),
        )
    }

    fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    // MARK: Devices

    fun seen(peer: Peer) {
        if (peer.id == Identity.fingerprint) return
        lastSeen[peer.id] = System.currentTimeMillis()
        onMain {
            val i = peers.indexOfFirst { it.id == peer.id }
            if (i >= 0) peers[i] = peer else {
                peers.add(peer)
                peers.sortBy { it.info.alias.lowercase() }
            }
            // Wireless debugging stays on while a computer running NotchLink is nearby (see WirelessAdb). One reached
            // over a VPN doesn't count: the phone may be on someone else's Wi-Fi.
            if (!peer.info.isMobile) WirelessAdb.set(app, peer.isNearby)
        }
        // Remember the last Mac so it can be controlled or woken even if it isn't visible now (asleep, or app closed).
        // A private-mode announcement has no model: don't overwrite the real details saved earlier with it.
        if (!peer.info.isMobile && peer.info.deviceModel != null) {
            val json = JSONObject().put("ip", peer.ip).put("info", peer.info.toJson()).toString()
            if (prefs.getString("lastMac", null) != json) prefs.edit().putString("lastMac", json).apply()
        }
        if (!peer.info.isMobile) MacMessages.flush(app)
    }

    /** The Mac on the network now or, if none, the last one seen (it may be asleep). */
    fun mac(): Peer? = peers.toList().firstOrNull { !it.info.isMobile } ?: runCatching {
        val o = JSONObject(prefs.getString("lastMac", null)!!)
        Peer(DeviceInfo.from(o.getJSONObject("info")), o.getString("ip"))
    }.getOrNull()

    /** [mac], only if the user trusts it: what the phone sends by itself (notifications, photos) goes nowhere else. */
    fun trustedMac(): Peer? = mac()?.takeIf { it.id in trusted }

    /** Three announcements without a reply: the Mac left the network or quit NotchLink. */
    fun dropStale() = onMain {
        val now = System.currentTimeMillis()
        val hadComputer = peers.any { !it.info.isMobile }
        peers.removeAll { now - (lastSeen[it.id] ?: 0) > 150_000 }
        // Only switch it off when the last computer is gone: the list is empty at startup, and turning it off then
        // would restart it (the port changes) every time the app opens.
        if (hadComputer && peers.none { !it.info.isMobile }) WirelessAdb.set(app, false)
    }

    // MARK: Sending

    /** Sends in the background; follow it in [transfer]. false if another transfer is in progress. */
    fun send(files: List<Outgoing>, peer: Peer): Boolean {
        val busy = transfer?.let { it.phase == Phase.Waiting || it.phase == Phase.Running } == true
        if (files.isEmpty() || busy || sending) return false
        cancelSend = false
        val pending = PendingSend(peer, files, System.currentTimeMillis())
        transfer = transferOf(pending)
        pending.save(prefs)
        NotchLinkService.send(app, files.mapNotNull { it.uri })
        return true
    }

    private fun transferOf(pending: PendingSend): Transfer {
        val (peer, files) = pending
        val onlyFile = files.singleOrNull()
        val title = when {
            onlyFile == null -> plural(R.plurals.files_count, files.size)
            onlyFile.uri == null -> str(R.string.text)
            else -> onlyFile.info.fileName
        }
        val total = files.sumOf { it.info.size }
        return Transfer(peer.id, peer.info.alias, title, sending = true, total = total, started = pending.started)
    }

    /**
     * Sends what [send] left saved, or continues it if the app was killed meanwhile. Called by NotchLinkService on the
     * main thread; `onEnd` runs there when there is nothing left to send. Does nothing if it is already being sent.
     */
    fun runPendingSend(onEnd: () -> Unit = {}) {
        if (sending) return
        val pending = PendingSend.load(prefs) ?: return onEnd()
        sending = true
        if (transfer == null) transfer = transferOf(pending)
        thread(name = "notchlink-send") {
            val result = runCatching {
                Client.send(app, pending.files, me(), pending.peer, progress = { p ->
                    onMain { transfer = transfer?.copy(progress = p, phase = Phase.Running) }
                }, cancelled = { cancelSend }, session = pending.session, accepted = { pending.copy(session = it).save(prefs) })
            }
            PendingSend.clear(prefs)
            onMain {
                sending = false
                transfer = transfer?.copy(
                    phase = if (result.isSuccess) Phase.Done else Phase.Failed,
                    progress = if (result.isSuccess) 1f else transfer?.progress ?: 0f,
                    message = result.exceptionOrNull()?.let { it.message ?: str(R.string.send_failed) },
                )
                if (result.isSuccess) countTransfer()
                clearTransferLater()
                onEnd()
            }
        }
    }

    /** A send the other device had accepted was cut short when the app died. */
    fun hasInterruptedSend() = !sending && PendingSend.load(prefs)?.session != null

    fun cancelSend() {
        cancelSend = true
    }

    fun sendClipboard(peer: Peer) {
        val clip = (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(app)?.toString()
        if (text.isNullOrEmpty()) {
            banner = str(R.string.clipboard_empty)
            return
        }
        send(listOf(Outgoing.text(text)), peer)
    }

    private fun clearTransferLater() {
        val shown = transfer
        main.postDelayed({ if (transfer === shown) transfer = null }, 4000)
    }

    /** Counts a transfer that went well. The number never leaves the phone. */
    private fun countTransfer() {
        prefs.edit().putInt("transfersDone", prefs.getInt("transfersDone", 0) + 1).apply()
        updateStarDue()
    }

    private fun updateStarDue() {
        starDue = prefs.getInt("transfersDone", 0) >= 10 && !prefs.getBoolean("starAsked", false)
    }

    /** The user answered StarAlert, whatever the answer: it doesn't come back. */
    fun starAnswered() {
        prefs.edit().putBoolean("starAsked", true).apply()
        updateStarDue()
    }

    // MARK: Receiving (called by NotchLinkService from network threads)

    /** Blocks until the person decides in the app or the notification (one minute at most). */
    fun ask(request: Incoming, notify: () -> Unit, clear: () -> Unit): Boolean {
        if (autoAccept || request.sender.id in trusted) return true
        val future = CompletableFuture<Boolean>()
        decision?.complete(false)
        decision = future
        onMain { incoming = request }
        notify()
        return try {
            future.get(60, java.util.concurrent.TimeUnit.SECONDS)
        } catch (_: Exception) {
            false
        } finally {
            onMain { if (incoming === request) incoming = null }
            clear()
        }
    }

    /** Answer to the incoming request. `always` also remembers the device so it isn't asked again. */
    fun decide(accept: Boolean, always: Boolean = false) = onMain {
        val req = incoming
        if (always && req != null) trust(req.sender.id)
        incoming = null
        decision?.complete(accept)
        decision = null
    }

    fun receiving(received: Long, total: Long, from: Peer) = onMain {
        val current = transfer
        transfer = if (current != null && !current.sending && current.phase == Phase.Running) {
            current.copy(progress = if (total > 0) received.toFloat() / total else 0f)
        } else {
            val title = str(R.string.transfer_from, from.info.alias)
            Transfer(from.id, from.info.alias, title, sending = false, total = total, phase = Phase.Running)
        }
    }

    fun received(saved: List<Received>, complete: Boolean) = onMain {
        recent.addAll(0, saved.reversed())
        while (recent.size > 30) recent.removeAt(recent.lastIndex)
        transfer = transfer?.copy(
            phase = if (saved.isNotEmpty()) Phase.Done else Phase.Failed,
            progress = if (complete) 1f else transfer?.progress ?: 0f,
            message = if (complete) null else str(R.string.transfer_cancelled),
        )
        if (complete && saved.isNotEmpty()) countTransfer()
        clearTransferLater()
    }

    /** Like Apple's Universal Clipboard: text sent by the Mac ends up copied on the phone. */
    fun receivedText(text: String, from: Peer) = onMain {
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("NotchLink", text))
        banner = str(R.string.copied_from, from.info.alias)
    }

    // MARK: Settings

    /** Whether the server serves this fingerprint (verified by TLS). Called from server threads. */
    fun allowed(fingerprint: String) = !privateMode || fingerprint in trusted

    /** Multicast announcement: refreshes a known device without overwriting its details, which private mode omits. */
    fun touch(id: String) {
        lastSeen[id] = System.currentTimeMillis()
    }

    fun updatePrivateMode(value: Boolean) {
        privateMode = value
        prefs.edit().putBoolean("privateMode", value).apply()
    }

    fun updateAutoAccept(value: Boolean) {
        autoAccept = value
        prefs.edit().putBoolean("autoAccept", value).apply()
    }

    /** The first-run screens were shown (see Onboarding). */
    var welcomed: Boolean
        get() = prefs.getBoolean("welcomed", false)
        set(value) = prefs.edit().putBoolean("welcomed", value).apply()

    /** Turns sending new photos to the Mac on or off. The caller asks for the permission first. */
    fun updateSharePhotos(value: Boolean) {
        sharePhotos = value
        prefs.edit().putBoolean("sharePhotos", value).apply()
        NotchLinkService.start(app, NotchLinkService.ACTION_PHOTOS)
    }

    /** Remembers a device as trusted. */
    fun trust(id: String) = updateTrusted(trusted + id)

    fun updateTrusted(value: Set<String>) {
        trusted = value
        prefs.edit().putStringSet("trusted", value).apply()
    }
}
