// Tests for where a device is looked for: its last address and its VPN (see Peer in Protocol.kt).
package ar.talarico.notchlink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerTest {
    private val info = DeviceInfo("Mac", null, "desktop", "AB12", vpn = listOf("100.64.0.1"))

    @Test
    fun macIsAlsoLookedForOnItsVpn() {
        val atHome = Peer(info, "192.168.0.5")
        assertEquals(listOf("192.168.0.5", "100.64.0.1"), atHome.everywhere().map { it.ip })
        assertTrue(atHome.isNearby)
        val away = Peer(info, "100.64.0.1")
        assertEquals(listOf("100.64.0.1"), away.everywhere().map { it.ip })
        assertFalse(away.isNearby)
    }

    @Test
    fun recognizesTailscale() {
        assertTrue(isTailscale("100.64.0.7"))
        assertFalse(isTailscale("100.128.0.1"))
        assertFalse(isTailscale("10.8.0.2"))
    }
}
