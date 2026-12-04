// Tests for the ZRLE decoder and the VNC client conversions (keysyms, fixed-length numbers).
package ar.talarico.notchlink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigInteger

class VncTest {
    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()
    // A ZRLE pixel: blue, green, red.
    private val redPx = listOf(0, 0, 0xFF)
    private val bluePx = listOf(0xFF, 0, 0)

    private fun bytes(vararg parts: Any): ByteArray = parts.flatMap {
        when (it) { is Int -> listOf(it); is List<*> -> it.map { v -> v as Int }; else -> error("unsupported type") }
    }.map { it.toByte() }.toByteArray()

    private fun decode(data: ByteArray, w: Int, h: Int) = IntArray(w * h).also { Zrle.decode(data, 0, 0, w, h, it, w) }

    @Test
    fun solidTile() {
        assertArrayEquals(IntArray(6) { red }, decode(bytes(1, redPx), 3, 2))
    }

    @Test
    fun packedPalette() {
        // 2 colors = 1 bit per pixel; each row starts on a new byte. Row 0: 1,0,1 → 101xxxxx. Row 1: 0,1,0.
        val out = decode(bytes(2, redPx, bluePx, 0b10100000, 0b01000000), 3, 2)
        assertArrayEquals(intArrayOf(blue, red, blue, red, blue, red), out)
    }

    @Test
    fun plainRle() {
        // 4 reds (length 1 + 3) and 2 blues (length 1 + 1).
        val out = decode(bytes(128, redPx, 3, bluePx, 1), 3, 2)
        assertArrayEquals(intArrayOf(red, red, red, red, blue, blue), out)
    }

    @Test
    fun paletteRle() {
        // Palette of 2: index 0 with a run of 5 (0x80 | 0, length 1 + 4) and one lone index 1.
        val out = decode(bytes(130, redPx, bluePx, 0x80, 4, 1), 3, 2)
        assertArrayEquals(intArrayOf(red, red, red, red, red, blue), out)
    }

    @Test
    fun tilesOf64() {
        // Width 65 = two tiles per row: one of 64 and one of 1.
        val out = decode(bytes(1, redPx, 1, bluePx), 65, 1)
        assertEquals(red, out[63])
        assertEquals(blue, out[64])
    }

    @Test
    fun keysyms() {
        assertEquals('a'.code, Vnc.keysym('a'.code))
        assertEquals('ñ'.code, Vnc.keysym('ñ'.code))
        assertEquals(0x010020AC, Vnc.keysym('€'.code))
        assertEquals(Vnc.KEY_RETURN, Vnc.keysym('\n'.code))
    }

    @Test
    fun fixedLength() {
        assertArrayEquals(byteArrayOf(0, 0, 1, 2), Vnc.fixed(BigInteger.valueOf(0x0102), 4))
        // BigInteger prepends a 0 byte when the high bit is set; it must be dropped.
        assertArrayEquals(byteArrayOf(-1, -1), Vnc.fixed(BigInteger.valueOf(0xFFFF), 2))
    }
}

class NotificationTest {
    @Test
    fun verificationCodes() {
        assertEquals("482913", NotificationForwarder.verificationCode("Your verification code is 482913"))
        assertEquals("1234", NotificationForwarder.verificationCode("G-1234 is your Google code"))
        // Keywords from other languages still match, since notification text can be in any language.
        assertEquals("482913", NotificationForwarder.verificationCode("Tu código de verificación es 482913"))
        // Without a keyword it isn't a code (e.g. an amount or an order number).
        assertEquals(null, NotificationForwarder.verificationCode("You paid 15000 at the store"))
        // Phone numbers with dashes don't count.
        assertEquals(null, NotificationForwarder.verificationCode("Area code 11-4567-8901"))
    }
}
