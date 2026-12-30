// Foreground service that keeps the phone visible and ready to receive even when the app is closed: it runs the
// server and discovery, and posts the notifications (incoming request with Accept/Decline, progress, received).
// Started by MainActivity and ShareActivity, and brought back by KeepAlive if the system kills it.
package ar.talarico.notchlink

import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.format.Formatter
import org.json.JSONObject
import kotlin.concurrent.thread

class NotchLinkService : Service(), Server.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var server: Server
    private lateinit var discovery: Discovery
    private val photos by lazy { LatestPhoto(this) }
    private val ringer by lazy { Ringer(this, ::ringingEnded) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    private val announceLoop = object : Runnable {
        override fun run() {
            // Computers only reply when someone announces: announcing often keeps the list fresh.
            discovery.announce(NotchLink.me(announce = true))
            NotchLink.dropStale()
            // Every 20 s while the app is visible; every 60 s in the background to avoid waking the radio so often.
            handler.postDelayed(this, if (NotchLink.foreground) 20_000 else 60_000)
        }
    }

    /** On plug/unplug, announce right away so the Mac shows the charge state without waiting for the next announcement. */
    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = greet()
    }

    /**
     * When the phone boots or rejoins Wi-Fi, announce as soon as a network is up. Without this the first announcement
     * goes out before connecting and the next one a minute later, so the Mac took up to a minute to see the phone.
     */
    private val networkUp = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = greet()
    }

    /**
     * Announces the phone and also registers directly with the last Mac, at its last address or over the VPN. The direct
     * call works on routers that block multicast, and tells the Mac our new address if it changed.
     */
    private fun greet() {
        discovery.announce(NotchLink.me(announce = true))
        val mac = NotchLink.trustedMac() ?: return
        // If the Mac isn't there this fails, and its announcement will find us later.
        thread(name = "notchlink-greet") {
            Client.find(NotchLink.me(), mac)?.let(NotchLink::seen)
        }
    }

    override fun onCreate() {
        super.onCreate()
        NotchLink.init(this)
        createChannels()
        startForeground(ID_VISIBLE, visibleNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        NotchLink.turnedOff = false
        KeepAlive.schedule(this)
        server = Server(this, this)
        discovery = Discovery(this) { info, ip -> onAnnouncement(info, ip) }
        val powerEvents = IntentFilter(Intent.ACTION_POWER_CONNECTED)
        powerEvents.addAction(Intent.ACTION_POWER_DISCONNECTED)
        registerReceiver(power, powerEvents, RECEIVER_NOT_EXPORTED)
        thread {
            // Port 53317 is LocalSend's: if that app is open on the phone, it holds the port.
            runCatching { server.start() }.onFailure {
                NotchLink.onMain { NotchLink.banner = getString(R.string.error_server_port) }
            }
            runCatching { discovery.start() }
            handler.post(announceLoop)
            // Don't require internet: a hotspot's Wi-Fi or USB tethering may lack it and still work.
            val request = NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)  // a VPN also leads to the Mac
                .build()
            getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, networkUp)
        }
        NotchLink.onForegroundChange = { visible ->
            discovery.listen(visible)
            if (visible) {
                // Search immediately on open.
                handler.removeCallbacks(announceLoop)
                handler.post(announceLoop)
                greet()
            }
        }
        discovery.listen(NotchLink.foreground)
        photos.update()
        // After killing the app, Android usually repeats ACTION_SEND, which brings back the access to the files. Xiaomi
        // may not: then try without it, and if that fails at least the Mac hears that the transfer is over.
        handler.postDelayed({ if (NotchLink.hasInterruptedSend()) NotchLink.runPendingSend() }, 3000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ACCEPT -> NotchLink.decide(true)
            ACTION_ALWAYS -> NotchLink.decide(true, always = true)
            ACTION_DECLINE -> NotchLink.decide(false)
            ACTION_STOP -> {
                NotchLink.turnedOff = true
                KeepAlive.cancel(this)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_ANNOUNCE -> greet()
            ACTION_STOP_RINGING -> ringer.stop()
            ACTION_PHOTOS -> photos.update()
            ACTION_SEND -> {
                if (flags and START_FLAG_REDELIVERY != 0) {
                    // Android drops an intent after repeating it a few times. A fresh copy starts the count again.
                    startService(intent)
                    stopSelf(startId)
                    return START_STICKY
                }
                NotchLink.runPendingSend { forget(startId) }
                return START_REDELIVER_INTENT
            }
        }
        return START_STICKY
    }

    /** Tells Android not to repeat the intent `startId` anymore. */
    private fun forget(startId: Int) {
        if (NotchLink.turnedOff) return
        // stopSelf stops the whole service if that intent was the last one, so send another first.
        startService(Intent(this, NotchLinkService::class.java))
        stopSelf(startId)
    }

    override fun onDestroy() {
        ringer.stop()
        photos.stop()
        WirelessAdb.set(this, false)
        unregisterReceiver(power)
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkUp) }  // throws if onCreate never got to register it
        NotchLink.onForegroundChange = null
        handler.removeCallbacksAndMessages(null)
        server.stop()
        discovery.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun onAnnouncement(info: DeviceInfo, ip: String) {
        if (info.fingerprint == Identity.fingerprint) return
        if (NotchLink.privateMode && info.fingerprint !in NotchLink.trusted) return
        val peer = Peer(info, ip)
        // In private mode the announcement carries no name: the real details arrive over HTTPS in /register.
        if (NotchLink.privateMode) NotchLink.touch(peer.id) else NotchLink.seen(peer)
        if (info.announce != true) return
        // Reply over HTTP as the protocol requires; if that fails, fall back to multicast.
        thread {
            runCatching { NotchLink.seen(Peer(Client.register(NotchLink.me(), peer), ip)) }
                .onFailure { discovery.announce(NotchLink.me(announce = false)) }
        }
    }

    // MARK: Server.Listener

    override fun me() = NotchLink.me()
    override fun allowed(fingerprint: String) = NotchLink.allowed(fingerprint)
    override fun peerSeen(peer: Peer) = NotchLink.seen(peer)

    override fun ask(request: Incoming): Boolean =
        NotchLink.ask(request, notify = { notifyRequest(request) }, clear = { notifications.cancel(ID_REQUEST) })

    override fun text(text: String, from: Peer) {
        NotchLink.receivedText(text, from)
        post(ID_RESULT, base(CHANNEL_TRANSFERS)
            .setContentTitle(getString(R.string.copied_from, from.info.alias))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build())
    }

    /** Trusted devices only: with private mode off anyone on the network can reach the server. */
    override fun command(name: String, id: String, text: String, fingerprint: String): Boolean {
        if (fingerprint !in NotchLink.trusted) return false
        val notifications = NotificationForwarder.connected
        when (name) {
            "ring" -> handler.post(::ring)
            "scan" -> handler.post(::askToScan)
            "stopring" -> handler.post(ringer::stop)
            "silence" -> return notifications?.silenceCall() == true
            "reply" -> return notifications?.reply(id, text) == true
            "dismiss" -> (notifications ?: return false).cancelNotification(id)
            else -> return false
        }
        return true
    }

    /** Rings and puts the Stop button in front: over the lock screen, over the app, or as a notification that stays. */
    private fun ring() {
        ringer.start()
        NotchLink.ringing = true
        val screen = Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val openScreen = PendingIntent.getActivity(this, 3, screen, PendingIntent.FLAG_IMMUTABLE)
        val stop = action(getString(R.string.action_stop_ringing), ACTION_STOP_RINGING, 14)
        post(ID_RING, base(CHANNEL_REQUESTS)
            .setContentTitle(getString(R.string.notification_ringing))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(openScreen)
            .setFullScreenIntent(openScreen, true)
            // Since Android 14 even an ongoing notification can be swiped away, and it holds the Stop button.
            .setDeleteIntent(stop.actionIntent)
            .addAction(stop)
            .build())
        if (NotchLink.foreground) startActivity(screen)
    }

    private fun ringingEnded() {
        NotchLink.ringing = false
        notifications.cancel(ID_RING)
        MacMessages.send(this, JSONObject().put("command", "ringstopped"))
    }

    /** The Mac wants a document. Android only lets an app in the background open a screen if the user taps for it. */
    private fun askToScan() {
        val scanner = Intent(this, ScanActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (NotchLink.foreground) return startActivity(scanner)
        post(ID_SCAN, base(CHANNEL_REQUESTS)
            .setContentTitle(getString(R.string.row_scan))
            .setContentText(getString(R.string.notification_scan))
            .setContentIntent(PendingIntent.getActivity(this, 4, scanner, PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .setTimeoutAfter(5 * 60_000)
            .build())
    }

    override fun progress(received: Long, total: Long, from: Peer) {
        NotchLink.receiving(received, total, from)
        val percent = if (total > 0) (received * 100 / total).toInt() else 0
        val receivedText = Formatter.formatShortFileSize(this, received)
        val totalText = Formatter.formatShortFileSize(this, total)
        post(ID_PROGRESS, base(CHANNEL_TRANSFERS)
            .setContentTitle(getString(R.string.notification_receiving_from, from.info.alias))
            .setContentText(getString(R.string.size_of, receivedText, totalText))
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build())
    }

    override fun finished(saved: List<Received>, complete: Boolean, from: Peer) {
        NotchLink.received(saved, complete)
        notifications.cancel(ID_PROGRESS)
        if (saved.isEmpty()) return
        // One file: open it. Several: open Downloads.
        val onlyFile = saved.singleOrNull()
        val open = if (onlyFile != null) {
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(onlyFile.uri, onlyFile.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
        }
        val title = onlyFile?.name ?: NotchLink.plural(R.plurals.files_count, saved.size)
        val heading = if (complete) {
            getString(R.string.notification_received_from, from.info.alias)
        } else {
            getString(R.string.notification_received_partial)
        }
        val openIntent = PendingIntent.getActivity(
            this, 2, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
        )
        post(ID_RESULT, base(CHANNEL_TRANSFERS)
            .setContentTitle(heading)
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build())
    }

    // MARK: Notifications

    private fun createChannels() {
        notifications.createNotificationChannels(listOf(
            NotificationChannel(
                CHANNEL_VISIBLE, getString(R.string.channel_visible), NotificationManager.IMPORTANCE_MIN,
            ),
            NotificationChannel(
                CHANNEL_REQUESTS, getString(R.string.channel_requests), NotificationManager.IMPORTANCE_HIGH,
            ),
            NotificationChannel(
                CHANNEL_TRANSFERS, getString(R.string.channel_transfers), NotificationManager.IMPORTANCE_DEFAULT,
            ),
        ))
    }

    private fun base(channel: String): Notification.Builder {
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openApp)
    }

    private fun visibleNotification() = base(CHANNEL_VISIBLE)
        .setContentTitle(getString(R.string.visible_as, NotchLink.alias))
        .setContentText(getString(R.string.notification_ready))
        .addAction(action(getString(R.string.action_turn_off), ACTION_STOP, 10))
        .build()

    private fun notifyRequest(req: Incoming) {
        val what = req.files.singleOrNull()?.fileName ?: NotchLink.plural(R.plurals.files_count, req.files.size)
        post(ID_REQUEST, base(CHANNEL_REQUESTS)
            .setContentTitle(getString(R.string.notification_wants_to_share, req.sender.info.alias))
            .setContentText("$what · ${Formatter.formatShortFileSize(this, req.totalSize)}")
            .setCategory(Notification.CATEGORY_CALL)
            .addAction(action(getString(R.string.action_decline), ACTION_DECLINE, 11))
            .addAction(action(getString(R.string.action_always), ACTION_ALWAYS, 12))
            .addAction(action(getString(R.string.action_accept), ACTION_ACCEPT, 13))
            .build())
    }

    private fun action(title: String, action: String, code: Int): Notification.Action {
        val intent = Intent(this, NotchLinkService::class.java).setAction(action)
        val pendingIntent = PendingIntent.getService(this, code, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, title, pendingIntent).build()
    }

    private fun post(id: Int, notification: Notification) {
        // Not checkSelfPermission: POST_NOTIFICATIONS doesn't exist before Android 13, where it always reads as denied.
        if (notifications.areNotificationsEnabled()) notifications.notify(id, notification)
    }

    companion object {
        private const val CHANNEL_VISIBLE = "visible"
        private const val CHANNEL_REQUESTS = "requests"
        private const val CHANNEL_TRANSFERS = "transfers"
        private const val ID_VISIBLE = 1
        private const val ID_REQUEST = 2
        private const val ID_PROGRESS = 3
        private const val ID_RESULT = 4
        private const val ID_RING = 5
        private const val ID_SCAN = 6
        const val ACTION_ACCEPT = "accept"
        const val ACTION_ALWAYS = "always"
        const val ACTION_DECLINE = "decline"
        const val ACTION_STOP = "stop"
        const val ACTION_ANNOUNCE = "announce"
        const val ACTION_STOP_RINGING = "stop-ringing"
        /** The "new photos on the Mac" setting or its permission changed. */
        const val ACTION_PHOTOS = "photos"
        private const val ACTION_SEND = "send"

        /** Starts the service (or asks it to announce again if it is already running). */
        fun start(context: Context, action: String? = null) {
            context.startForegroundService(Intent(context, NotchLinkService::class.java).setAction(action))
        }

        /**
         * Sends what NotchLink.send saved. The files go in the intent because the permission to read them belongs to
         * the screen where they were picked and ends with it; this passes it on to the service.
         */
        fun send(context: Context, uris: List<Uri>) {
            val intent = Intent(context, NotchLinkService::class.java).setAction(ACTION_SEND)
            val shared = uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT }
            if (shared.isNotEmpty()) {
                intent.clipData = ClipData("files", arrayOf("*/*"), ClipData.Item(shared[0]))
                    .apply { shared.drop(1).forEach { addItem(ClipData.Item(it)) } }
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startForegroundService(intent)
        }
    }
}
