// LocalSend discovery over UDP multicast (224.0.0.167:53317): announces the phone and listens for the Mac.
// Android drops multicast to save battery unless a MulticastLock is held. Used by NotchLinkService.
package ar.talarico.notchlink

import android.content.Context
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import kotlin.concurrent.thread

class Discovery(context: Context, private val onMessage: (DeviceInfo, String) -> Unit) {
    private val lock = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
        .createMulticastLock("notchlink").apply { setReferenceCounted(false) }
    private val group = InetAddress.getByName(MULTICAST_GROUP)
    private var socket: MulticastSocket? = null

    fun start() {
        val s = MulticastSocket(null).apply {
            reuseAddress = true
            bind(InetSocketAddress(PORT))
        }
        socket = s
        joinAll()
        thread(name = "notchlink-discovery") {
            val buf = ByteArray(64 * 1024)
            while (!s.isClosed) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    s.receive(packet)
                    val info = DeviceInfo.from(JSONObject(String(packet.data, 0, packet.length)))
                    onMessage(info, packet.address.hostAddress ?: continue)
                } catch (_: Exception) {
                    // Not a LocalSend packet, or the socket was closed: keep looping or leave the loop.
                }
            }
        }
    }

    fun stop() {
        socket?.close()
        listen(false)
    }

    /**
     * Listening for multicast announcements needs the MulticastLock, which stops Wi-Fi from saving power. It is only
     * held while the app is visible: in the background the Mac still finds us through our announcements and talks HTTP.
     */
    fun listen(active: Boolean) {
        if (active && !lock.isHeld) lock.acquire()
        if (!active && lock.isHeld) lock.release()
    }

    /** Sends `info` to the group on every interface (Wi-Fi, hotspot, USB tethering). */
    fun announce(info: DeviceInfo) {
        val data = info.toJson().toString().toByteArray()
        thread(name = "notchlink-announce") {
            joinAll()  // in case a new interface appeared
            for (ni in interfaces()) {
                runCatching {
                    MulticastSocket().use { out ->
                        out.networkInterface = ni
                        out.send(DatagramPacket(data, data.size, group, PORT))
                    }
                }
            }
        }
    }

    private fun joinAll() {
        val s = socket ?: return
        for (ni in interfaces()) {
            runCatching { s.joinGroup(InetSocketAddress(group, 0), ni) }  // fails if already joined: harmless
        }
    }

    private fun interfaces(): List<NetworkInterface> =
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { networkInterface ->
            val hasIpv4 = networkInterface.inetAddresses.toList().any { it is Inet4Address }
            networkInterface.isUp && !networkInterface.isLoopback && networkInterface.supportsMulticast() && hasIpv4
        }

    companion object {
        /** This phone's addresses on a VPN such as Tailscale, which Android shows as a "tun" interface without multicast. */
        fun vpnAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && it.name.startsWith("tun") }
                .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())  // the interface can vanish while it is being read
    }
}
