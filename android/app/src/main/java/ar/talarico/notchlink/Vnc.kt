// VNC client (RFB 3.8, RFC 6143) to view and control the Mac through macOS Screen Sharing.
// Logs in with the Mac's username and password (Apple authentication, type 30) or the VNC password (type 2).
// Receives the screen as ZRLE, CopyRect or Raw, the cursor shape separately (so the phone can draw it without
// waiting for the network) and the Mac's clipboard. Used by MacScreenActivity; has no Android dependencies.
package ar.talarico.notchlink

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min

/** Login failed. `reason` picks the message the UI shows; `message` is the Mac's own explanation, if it sent one. */
class VncAuthException(val reason: Reason, message: String? = null) : IOException(message) {
    enum class Reason { ScreenSharingOff, BadCredentials }
}

/**
 * A connection to the Mac. Call [run] on its own thread: it connects, logs in and reads the screen until the
 * connection closes or fails (it throws). `onResize` reports the screen size (also at start), `onUpdate` the area of
 * [pixels] that changed (once per frame), `onCursor` the cursor shape (ARGB, width, height, hotspot x/y) and
 * `onClipboard` the text copied on the Mac. They all run on that thread. The mouse and keyboard methods can be
 * called from any thread.
 */
class Vnc(
    private val host: String,
    private val user: String,
    private val password: String,
    private val onResize: (width: Int, height: Int) -> Unit,
    private val onUpdate: (x: Int, y: Int, w: Int, h: Int) -> Unit,
    private val onCursor: (pixels: IntArray, w: Int, h: Int, hotX: Int, hotY: Int) -> Unit = { _, _, _, _, _ -> },
    private val onClipboard: (String) -> Unit = {},
) {
    @Volatile var width = 0; private set
    @Volatile var height = 0; private set
    /** Screen in ARGB, row by row. Read it inside `synchronized(lock)`. */
    @Volatile var pixels = IntArray(0); private set
    val lock = Any()

    private val socket = Socket()
    private lateinit var input: DataInputStream
    private lateinit var output: DataOutputStream
    // Android forbids network use on the main thread, so touches and keys go out through this thread.
    private val sender = Executors.newSingleThreadExecutor()
    // ZRLE uses one zlib stream for the whole connection, so the Inflater is not reset between rectangles.
    private val inflater = Inflater()

    fun run() {
        socket.connect(InetSocketAddress(host, 5900), 5000)
        socket.tcpNoDelay = true
        input = DataInputStream(socket.getInputStream().buffered(64 * 1024))
        output = DataOutputStream(socket.getOutputStream().buffered())
        handshake()
        while (true) readMessage()
    }

    fun close() {
        runCatching { socket.close() }
        sender.shutdownNow()
    }

    /** Moves the mouse to (x, y) in Mac screen pixels. `buttons`: 1 left, 4 right, 8/16 vertical wheel, 32/64 horizontal wheel. */
    fun pointer(x: Int, y: Int, buttons: Int) = send {
        writeByte(5)  // PointerEvent message
        writeByte(buttons)
        writeShort(x.coerceIn(0, width - 1))
        writeShort(y.coerceIn(0, height - 1))
    }

    /** Click (or right-click with `buttons = 4`) at (x, y). */
    fun click(x: Int, y: Int, buttons: Int = 1) {
        pointer(x, y, buttons)
        pointer(x, y, 0)
    }

    /** One wheel step at (x, y); `up` scrolls up. */
    fun wheel(x: Int, y: Int, up: Boolean) = click(x, y, if (up) 8 else 16)

    /** One horizontal wheel step at (x, y); `left` scrolls left. */
    fun wheelSideways(x: Int, y: Int, left: Boolean) = click(x, y, if (left) 32 else 64)

    /** Puts `text` on the Mac's clipboard (paste it afterwards with ⌘V). The protocol only carries Latin-1. */
    fun clipboard(text: String) = send {
        val bytes = text.replace("\r\n", "\n").toByteArray(Charsets.ISO_8859_1)
        writeByte(6)  // ClientCutText message
        writeByte(0)
        writeShort(0)
        writeInt(bytes.size)
        write(bytes)
    }

    /** Presses or releases a key. `keysym` is the X11 code (see [keysym] and the KEY_* constants). */
    fun key(keysym: Int, down: Boolean) = send {
        writeByte(4)  // KeyEvent message
        writeByte(if (down) 1 else 0)
        writeShort(0)
        writeInt(keysym)
    }

    /** Presses and releases a key while holding `modifiers` (KEY_COMMAND, KEY_OPTION…). */
    fun type(keysym: Int, modifiers: Collection<Int> = emptyList()) = withModifiers(modifiers) {
        key(keysym, true)
        key(keysym, false)
    }

    /** Runs `action` (keys or clicks) while holding `modifiers`, e.g. ⌘ + click. */
    fun withModifiers(modifiers: Collection<Int>, action: () -> Unit) {
        modifiers.forEach { key(it, true) }
        action()
        modifiers.forEach { key(it, false) }
    }

    private fun send(write: DataOutputStream.() -> Unit) {
        if (width == 0) return
        runCatching {
            sender.execute {
                runCatching {
                    output.write()
                    output.flush()
                }
            }
        }
    }

    private fun handshake() {
        val version = ByteArray(12).also { input.readFully(it) }
        if (!String(version).startsWith("RFB ")) throw IOException("Not a VNC server")
        output.write("RFB 003.008\n".toByteArray()); output.flush()

        val types = ByteArray(input.readUnsignedByte()).also { input.readFully(it) }.map { it.toInt() and 0xFF }
        if (types.isEmpty()) throw IOException(readReason())
        when {
            30 in types && user.isNotEmpty() -> appleAuth()
            2 in types -> passwordAuth()
            else -> throw VncAuthException(VncAuthException.Reason.ScreenSharingOff)
        }
        if (input.readInt() != 0) {
            val reason = runCatching { readReason() }.getOrNull()
            throw VncAuthException(VncAuthException.Reason.BadCredentials, reason)
        }

        // ClientInit: share the screen with other connections.
        output.writeByte(1)
        output.flush()
        val w = input.readUnsignedShort()
        val h = input.readUnsignedShort()
        input.skipBytes(16)  // server pixel format, we ask for our own below
        input.skipBytes(input.readInt())  // the Mac's name
        resize(w, h)

        output.apply {
            // SetPixelFormat: 32 bits, little endian, true color, red<<16 green<<8 blue, so every pixel is already ARGB.
            write(byteArrayOf(0, 0, 0, 0, 32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0))
            // SetEncodings: ZRLE, CopyRect, Raw, DesktopSize (resolution change) and Cursor (the Mac sends the cursor
            // shape separately instead of drawing it into the image, so the phone can move it without a round trip).
            val encodings = intArrayOf(16, 1, 0, -223, -239)
            writeByte(2)  // SetEncodings message
            writeByte(0)
            writeShort(encodings.size)
            encodings.forEach { writeInt(it) }
        }
        requestUpdate(incremental = false)
    }

    /**
     * Apple authentication (type 30): Diffie-Hellman with the numbers the Mac sends. The username and password are
     * encrypted with AES-128, using the MD5 of the shared secret as the key.
     */
    private fun appleAuth() {
        output.writeByte(30)
        output.flush()
        val generator = BigInteger.valueOf(input.readUnsignedShort().toLong())
        val keyLength = input.readUnsignedShort()
        val prime = BigInteger(1, ByteArray(keyLength).also { input.readFully(it) })
        val serverKey = BigInteger(1, ByteArray(keyLength).also { input.readFully(it) })
        val random = SecureRandom()
        val private = BigInteger(keyLength * 8, random).mod(prime)
        val public = generator.modPow(private, prime)
        val shared = serverKey.modPow(private, prime)
        val aes = MessageDigest.getInstance("MD5").digest(fixed(shared, keyLength))

        // 64 bytes for the username and 64 for the password, zero-terminated, the rest random like macOS does it.
        val credentials = ByteArray(128).also { random.nextBytes(it) }
        fun put(text: String, at: Int) {
            val bytes = text.toByteArray().take(63).toByteArray()
            bytes.copyInto(credentials, at)
            credentials[at + bytes.size] = 0
        }
        put(user, 0)
        put(password, 64)
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aes, "AES"))
        output.write(cipher.doFinal(credentials))
        output.write(fixed(public, keyLength))
        output.flush()
    }

    /** VNC password (type 2): encrypt the Mac's 16-byte challenge with DES. */
    private fun passwordAuth() {
        output.writeByte(2)
        output.flush()
        val challenge = ByteArray(16).also { input.readFully(it) }
        output.write(vncResponse(password, challenge))
        output.flush()
    }

    private fun readReason() = String(ByteArray(input.readInt()).also { input.readFully(it) })

    private fun requestUpdate(incremental: Boolean) {
        output.apply {
            writeByte(3)  // FramebufferUpdateRequest message
            writeByte(if (incremental) 1 else 0)
            writeShort(0)
            writeShort(0)
            writeShort(width)
            writeShort(height)
            flush()
        }
    }

    private fun resize(w: Int, h: Int) {
        synchronized(lock) {
            pixels = IntArray(w * h)
            width = w
            height = h
        }
        onResize(w, h)
    }

    private fun readMessage() {
        when (val type = input.readUnsignedByte()) {
            0 -> readUpdate()
            1 -> {  // color map, unused
                input.skipBytes(3)
                input.skipBytes(input.readUnsignedShort() * 6)
            }
            2 -> Unit  // bell
            3 -> {
                input.skipBytes(3)
                val textBytes = ByteArray(input.readInt())
                input.readFully(textBytes)
                onClipboard(String(textBytes, Charsets.ISO_8859_1))
            }
            else -> throw IOException("Unknown VNC message: $type")
        }
    }

    private fun readUpdate() {
        input.skipBytes(1)
        // Merge everything that changed into one rectangle so the view redraws once per frame, not once per piece.
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = 0
        var bottom = 0
        repeat(input.readUnsignedShort()) {
            val x = input.readUnsignedShort()
            val y = input.readUnsignedShort()
            val w = input.readUnsignedShort()
            val h = input.readUnsignedShort()
            when (val encoding = input.readInt()) {
                0 -> readRaw(x, y, w, h)
                1 -> copyRect(input.readUnsignedShort(), input.readUnsignedShort(), x, y, w, h)
                16 -> readZrle(x, y, w, h)
                -223 -> {
                    resize(w, h)
                    requestUpdate(incremental = false)
                    return
                }
                -239 -> {
                    readCursor(x, y, w, h)
                    return@repeat
                }
                else -> throw IOException("Unsupported VNC encoding: $encoding")
            }
            left = min(left, x)
            top = min(top, y)
            right = maxOf(right, x + w)
            bottom = maxOf(bottom, y + h)
        }
        if (right > left && bottom > top) onUpdate(left, top, right - left, bottom - top)
        requestUpdate(incremental = true)
    }

    /** Cursor shape: pixels in our format plus a 1-bit-per-pixel mask (1 = visible). (x, y) is the hotspot. */
    private fun readCursor(hotX: Int, hotY: Int, w: Int, h: Int) {
        val raw = ByteArray(w * h * 4).also { input.readFully(it) }
        val rowBytes = (w + 7) / 8
        val mask = ByteArray(rowBytes * h).also { input.readFully(it) }
        val out = IntArray(w * h) { i ->
            val visible = (mask[(i / w) * rowBytes + (i % w) / 8].toInt() shr (7 - (i % w) % 8)) and 1 == 1
            val p = i * 4
            if (!visible) 0 else 0xFF000000.toInt() or ((raw[p + 2].toInt() and 0xFF) shl 16) or
                ((raw[p + 1].toInt() and 0xFF) shl 8) or (raw[p].toInt() and 0xFF)
        }
        onCursor(out, w, h, hotX, hotY)
    }

    private fun readRaw(x: Int, y: Int, w: Int, h: Int) {
        val row = ByteArray(w * 4)
        for (r in 0 until h) {
            input.readFully(row)
            synchronized(lock) {
                val start = (y + r) * width + x
                for (i in 0 until w) {
                    val p = i * 4  // blue, green, red, padding
                    pixels[start + i] = 0xFF000000.toInt() or ((row[p + 2].toInt() and 0xFF) shl 16) or
                        ((row[p + 1].toInt() and 0xFF) shl 8) or (row[p].toInt() and 0xFF)
                }
            }
        }
    }

    private fun copyRect(sx: Int, sy: Int, x: Int, y: Int, w: Int, h: Int) = synchronized(lock) {
        // The areas can overlap (dragging a window), so copy to a temporary array first.
        val copy = IntArray(w * h)
        for (r in 0 until h) pixels.copyInto(copy, r * w, (sy + r) * width + sx, (sy + r) * width + sx + w)
        for (r in 0 until h) copy.copyInto(pixels, (y + r) * width + x, r * w, r * w + w)
    }

    private fun readZrle(x: Int, y: Int, w: Int, h: Int) {
        val compressed = ByteArray(input.readInt()).also { input.readFully(it) }
        inflater.setInput(compressed)
        val out = java.io.ByteArrayOutputStream(compressed.size * 4)
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = inflater.inflate(buffer)
            if (n == 0) {
                if (inflater.needsInput() || inflater.finished()) break
                throw IOException("invalid ZRLE data")
            }
            out.write(buffer, 0, n)
        }
        synchronized(lock) { Zrle.decode(out.toByteArray(), x, y, w, h, pixels, width) }
    }

    companion object {
        const val KEY_BACKSPACE = 0xFF08
        const val KEY_TAB = 0xFF09
        const val KEY_RETURN = 0xFF0D
        const val KEY_ESCAPE = 0xFF1B
        const val KEY_DELETE = 0xFFFF
        const val KEY_LEFT = 0xFF51
        const val KEY_UP = 0xFF52
        const val KEY_RIGHT = 0xFF53
        const val KEY_DOWN = 0xFF54
        const val KEY_SHIFT = 0xFFE1
        const val KEY_CONTROL = 0xFFE3
        // Super_L is read as ⌘ by the Mac; Meta_L is Option (see runz0rd.github.io/posts/macos-vnc).
        const val KEY_COMMAND = 0xFFEB
        const val KEY_OPTION = 0xFFE7
        /** F1 = KEY_F1, F2 = KEY_F1 + 1, … */
        const val KEY_F1 = 0xFFBE

        /** X11 keysym of a character: Latin-1 keeps its own number, anything else is 0x01000000 + Unicode. */
        fun keysym(char: Int) = when (char) {
            '\n'.code -> KEY_RETURN
            '\t'.code -> KEY_TAB
            in 0x20..0xFF -> char
            else -> 0x01000000 or char
        }

        /** A big number as exactly `length` bytes (big endian), as Apple's protocol requires. */
        fun fixed(n: BigInteger, length: Int): ByteArray {
            val raw = n.toByteArray()
            // BigInteger adds a leading zero byte for the sign; keep only the last `length` bytes.
            val bytes = if (raw.size > length) raw.copyOfRange(raw.size - length, raw.size) else raw
            return ByteArray(length - bytes.size) + bytes
        }

        /** Answer to the VNC challenge: DES keyed with the password (8 bytes, bits of each byte reversed). */
        fun vncResponse(password: String, challenge: ByteArray): ByteArray {
            val key = ByteArray(8)
            password.toByteArray(Charsets.ISO_8859_1).take(8).forEachIndexed { i, b ->
                key[i] = (Integer.reverse(b.toInt() and 0xFF) ushr 24).toByte()
            }
            val des = Cipher.getInstance("DES/ECB/NoPadding")
            des.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "DES"))
            return des.doFinal(challenge)
        }
    }
}

/** ZRLE decoder (RFC 6143 §7.7.6): the rectangle comes in 64×64 tiles, each with its own compression mode. */
object Zrle {
    /** Draws rectangle (x, y, w, h) into `framebuffer` (row width `stride`) from the already inflated data. */
    fun decode(data: ByteArray, x: Int, y: Int, w: Int, h: Int, framebuffer: IntArray, stride: Int) {
        var pos = 0
        // With 32 bits and depth 24, each pixel travels as 3 bytes: blue, green, red.
        fun pixel(): Int {
            val red = data[pos + 2].toInt() and 0xFF
            val green = data[pos + 1].toInt() and 0xFF
            val blue = data[pos].toInt() and 0xFF
            pos += 3
            return 0xFF000000.toInt() or (red shl 16) or (green shl 8) or blue
        }
        // Run length: sum of bytes up to the first one that isn't 255, plus 1.
        fun runLength(): Int {
            var length = 1
            do {
                val b = data[pos++].toInt() and 0xFF
                length += b
            } while (b == 255)
            return length
        }
        for (ty in y until y + h step 64) for (tx in x until x + w step 64) {
            val tw = min(64, x + w - tx)
            val th = min(64, y + h - ty)
            val count = tw * th
            fun set(i: Int, color: Int) { framebuffer[(ty + i / tw) * stride + tx + i % tw] = color }
            when (val sub = data[pos++].toInt() and 0xFF) {
                0 -> for (i in 0 until count) set(i, pixel())
                1 -> {
                    val color = pixel()
                    for (i in 0 until count) set(i, color)
                }
                in 2..16 -> {
                    val palette = IntArray(sub) { pixel() }
                    val bits = when {
                        sub == 2 -> 1
                        sub <= 4 -> 2
                        else -> 4
                    }
                    for (r in 0 until th) {
                        var byte = 0
                        var left = 0  // every row starts on a new byte
                        for (c in 0 until tw) {
                            if (left == 0) {
                                byte = data[pos++].toInt() and 0xFF
                                left = 8
                            }
                            left -= bits
                            set(r * tw + c, palette[(byte ushr left) and ((1 shl bits) - 1)])
                        }
                    }
                }
                128 -> {
                    var i = 0
                    while (i < count) {
                        val color = pixel()
                        repeat(runLength()) { set(i++, color) }
                    }
                }
                in 130..255 -> {
                    val palette = IntArray(sub - 128) { pixel() }
                    var i = 0
                    while (i < count) {
                        val index = data[pos++].toInt() and 0xFF
                        val color = palette[index and 0x7F]
                        repeat(if (index and 0x80 != 0) runLength() else 1) { set(i++, color) }
                    }
                }
                else -> throw IOException("Invalid ZRLE tile: $sub")
            }
        }
    }
}
