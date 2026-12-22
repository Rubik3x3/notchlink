// Tests for what the phone reads out of notifications and of the Mac's pairing code.
package ar.talarico.notchlink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneEventsTest {
    private val fp = "A7".repeat(32)
    private val key = "0F".repeat(16)

    @Test
    fun readsThePairingCode() {
        val link = PairLink.parse("notchlink:pair?ip=192.168.0.5&ip=172.20.10.2&fp=$fp&key=$key")
        assertEquals(PairLink(listOf("192.168.0.5", "172.20.10.2"), fp, key), link)
    }

    @Test
    fun rejectsOtherCodes() {
        assertNull(PairLink.parse("https://example.com/?ip=192.168.0.5&fp=$fp&key=$key"))
        assertNull(PairLink.parse("notchlink:pair?ip=evil.example.com&fp=$fp&key=$key"))
        assertNull(PairLink.parse("notchlink:pair?ip=192.168.0.5&fp=short&key=$key"))
        assertNull(PairLink.parse("notchlink:pair?ip=192.168.0.5&fp=$fp"))
    }

    @Test
    fun onlyRingingCallsCount() {
        assertTrue(NotificationForwarder.isIncomingCall(callType = 1, hasFullScreen = false))
        assertTrue(NotificationForwarder.isIncomingCall(callType = 0, hasFullScreen = true))
        assertFalse(NotificationForwarder.isIncomingCall(callType = 2, hasFullScreen = true))
        assertFalse(NotificationForwarder.isIncomingCall(callType = 0, hasFullScreen = false))
    }

    @Test
    fun findsVerificationCodes() {
        assertEquals("482913", NotificationForwarder.verificationCode("Tu código es 482913"))
        assertNull(NotificationForwarder.verificationCode("Dinner at 2100?"))
    }
}
