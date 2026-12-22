// Full-screen (landscape) view to see and control the Mac from the phone, using macOS "Screen Sharing" (VNC).
// The phone acts as a trackpad: one finger moves the cursor, a tap is a click. Shows one display at a time and switches
// to the other when the cursor crosses the edge. Asks for the Mac's username and password the first time and stores
// them encrypted. If the Mac doesn't answer, it tries to wake it (WakeOnLan) and retries. Closes when the screen is
// left so it doesn't drain the battery streaming. Opened by MainActivity and the quick settings tile (MacTile).
package ar.talarico.notchlink

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.util.Base64
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.hypot

class MacScreenActivity : ComponentActivity() {
    private sealed interface Phase {
        data class Login(val error: String?) : Phase
        data object Connecting : Phase
        data object Connected : Phase
    }

    private var phase by mutableStateOf<Phase>(Phase.Connecting)
    private var status by mutableStateOf<String?>(null)
    private var shortcuts by mutableStateOf(false)
    private var attempts = 0
    /** Modifiers toggled in the key bar (⌘, ⌥…): applied to the next key or click, then released. */
    private val modifiers = mutableStateListOf<Int>()
    private var keyBar by mutableStateOf(false)
    private var vnc: Vnc? = null
    private lateinit var view: MacScreenView
    private val host by lazy { intent.getStringExtra(EXTRA_HOST).orEmpty() }
    // Last text that went through the clipboard in either direction, so it isn't sent back.
    private var lastClip: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val screens = intent.getFloatArrayExtra(EXTRA_SCREENS)?.toList()?.chunked(5).orEmpty()
        view = MacScreenView(this, screens, takeModifiers = { modifiers.toList().also { modifiers.clear() } })
        val saved = MacLogin.load(this)
        if (saved == null) phase = Phase.Login(null) else connect(saved.first, saved.second)
        setContent { NotchTheme(dark = true) { Screen() } }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android only lets a focused app read the clipboard: on return, hand it to the Mac so it can be pasted with ⌘V.
        if (!hasFocus) return
        val clip = getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }
        val text = clip?.getItemAt(0)?.coerceToText(this)?.toString()
        if (!text.isNullOrEmpty() && text != lastClip) {
            lastClip = text
            vnc?.clipboard(text)
        }
    }

    // Off screen there is no point in receiving frames: closing cuts the connection and the drain.
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        vnc?.close()
        vnc = null
        super.onDestroy()
    }

    private fun connect(user: String, password: String) {
        phase = Phase.Connecting
        val client = Vnc(host, user, password,
            onResize = { w, h -> runOnUiThread { view.resize(w, h) } },
            onUpdate = { x, y, w, h -> view.update(x, y, w, h) },
            onCursor = { px, w, h, hx, hy -> view.post { view.setCursor(px, w, h, hx, hy) } },
            onClipboard = { text ->
                runOnUiThread {
                    lastClip = text
                    val clipboard = getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText("Mac", text))
                }
            })
        vnc = client
        view.vnc = client
        view.onFirstFrame = {
            MacLogin.save(this, user, password)
            status = null
            phase = Phase.Connected
        }
        thread(name = "notchlink-vnc") {
            // `run` blocks until the connection drops or fails.
            runCatching { client.run() }.onFailure { e ->
                val connected = client.width > 0
                runOnUiThread {
                    if (vnc !== client) return@runOnUiThread  // already closed or retried
                    val wake = intent.getStringExtra(EXTRA_WAKE)
                    when {
                        e is VncAuthException -> {
                            MacLogin.clear(this)
                            phase = Phase.Login(authMessage(e))
                        }
                        (e is ConnectException || e is SocketTimeoutException) && wake != null && attempts < 5 -> {
                            // It may be asleep: send the wake signal and retry in a few seconds.
                            attempts++
                            status = getString(R.string.mac_waking)
                            thread { WakeOnLan.send(wake, host) }
                            view.postDelayed({ if (vnc === client) connect(user, password) }, 3000)
                        }
                        e is ConnectException || e is SocketTimeoutException ->
                            phase = Phase.Login(getString(R.string.mac_no_response))
                        connected -> finish()  // dropped after logging in: go back to NotchLink
                        else -> phase = Phase.Login(e.message ?: getString(R.string.mac_connect_failed))
                    }
                }
            }
        }
    }

    private fun authMessage(e: VncAuthException) = when (e.reason) {
        VncAuthException.Reason.ScreenSharingOff -> getString(R.string.vnc_screen_sharing_off)
        VncAuthException.Reason.BadCredentials -> e.message ?: getString(R.string.vnc_bad_credentials)
    }

    /** Types one key together with the armed modifiers, then clears them. */
    private fun key(keysym: Int) {
        vnc?.type(keysym, modifiers.toList())
        modifiers.clear()
    }

    private fun toggle(modifier: Int) {
        val wasArmed = modifiers.remove(modifier)
        if (!wasArmed) modifiers.add(modifier)
    }

    @Composable
    private fun Screen() {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView({ view }, Modifier.fillMaxSize())
            when (val p = phase) {
                Phase.Connecting -> Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = Color.White)
                    status?.let {
                        Text(it, color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp))
                    }
                }
                is Phase.Login -> LoginCard(p.error) { user, password ->
                    attempts = 0
                    connect(user, password)
                }
                Phase.Connected -> {
                    Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (view.screenCount > 1) ToolButton(Icons.Rounded.Monitor) { view.nextScreen() }
                        ToolButton(Icons.Rounded.Bolt) { shortcuts = !shortcuts }
                        ToolButton(if (keyBar) Icons.Rounded.KeyboardHide else Icons.Rounded.Keyboard) {
                            keyBar = !keyBar
                            if (keyBar) view.showKeyboard() else view.hideKeyboard()
                        }
                        ToolButton(Icons.Rounded.Close) { finish() }
                    }
                    Help(Modifier.align(Alignment.Center))
                    Column(Modifier.align(Alignment.BottomCenter).imePadding()) {
                        if (shortcuts) Shortcuts()
                        if (keyBar) KeyBar(Modifier)
                    }
                }
            }
        }
    }

    /** How to use it, shown for a few seconds on entry. */
    @Composable
    private fun Help(modifier: Modifier) {
        var visible by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            delay(6000)
            visible = false
        }
        AnimatedVisibility(visible, modifier, enter = fadeIn(), exit = fadeOut()) {
            Text(stringResource(R.string.mac_help),
                color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xCC000000))
                    .padding(16.dp))
        }
    }

    /** Mac shortcuts in one tap. */
    @Composable
    private fun Shortcuts() {
        val cmd = listOf(Vnc.KEY_COMMAND)
        val macShortcuts = listOf(
            Triple(stringResource(R.string.shortcut_spotlight), ' '.code, cmd),
            Triple(stringResource(R.string.shortcut_switch_app), Vnc.KEY_TAB, cmd),
            Triple(stringResource(R.string.shortcut_mission_control), Vnc.KEY_UP, listOf(Vnc.KEY_CONTROL)),
            Triple(stringResource(R.string.shortcut_screenshot), '4'.code, listOf(Vnc.KEY_COMMAND, Vnc.KEY_SHIFT)),
            Triple(stringResource(R.string.shortcut_copy), 'c'.code, cmd),
            Triple(stringResource(R.string.shortcut_paste), 'v'.code, cmd),
            Triple(stringResource(R.string.shortcut_undo), 'z'.code, cmd),
            Triple(stringResource(R.string.shortcut_close_window), 'w'.code, cmd),
            Triple(stringResource(R.string.shortcut_new_tab), 't'.code, cmd),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0xE61C1C1E))
                .horizontalScroll(rememberScrollState())
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            macShortcuts.forEach { (label, key, mods) -> Key(label, false) { vnc?.type(key, mods) } }
        }
    }

    /** Keys the phone keyboard lacks. Modifiers stay highlighted until the next key or click. */
    @Composable
    private fun KeyBar(modifier: Modifier) {
        val keys = listOf(
            "esc" to Vnc.KEY_ESCAPE, "⇥" to Vnc.KEY_TAB, "←" to Vnc.KEY_LEFT, "↑" to Vnc.KEY_UP,
            "↓" to Vnc.KEY_DOWN, "→" to Vnc.KEY_RIGHT, "⌫" to Vnc.KEY_BACKSPACE, "⏎" to Vnc.KEY_RETURN,
        ) + (1..12).map { "F$it" to Vnc.KEY_F1 + it - 1 }
        val modifierKeys = listOf(
            "⌘" to Vnc.KEY_COMMAND, "⌥" to Vnc.KEY_OPTION, "⌃" to Vnc.KEY_CONTROL, "⇧" to Vnc.KEY_SHIFT,
        )
        Row(
            modifier
                .fillMaxWidth()
                .background(Color(0xE61C1C1E))
                .horizontalScroll(rememberScrollState())
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            modifierKeys.forEach { (label, sym) -> Key(label, sym in modifiers) { toggle(sym) } }
            keys.forEach { (label, sym) -> Key(label, false) { key(sym) } }
        }
    }

    @Composable
    private fun Key(label: String, active: Boolean, onClick: () -> Unit) {
        val c = LocalColors.current
        Box(
            Modifier
                .height(38.dp)
                .widthIn(min = 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (active) c.accent else Color(0xFF3A3A3C))
                .pressable(onClick)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = if (active) c.onAccent else Color.White, fontSize = 16.sp)
        }
    }

    @Composable
    private fun ToolButton(icon: ImageVector, onClick: () -> Unit) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color(0x99000000))
                .pressable(onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }

    @Composable
    private fun LoginCard(error: String?, onLogin: (String, String) -> Unit) {
        val c = LocalColors.current
        var user by remember { mutableStateOf(MacLogin.lastUser(this)) }
        var password by remember { mutableStateOf("") }
        Box(
            Modifier.fillMaxSize().background(c.background).safeDrawingPadding().imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.padding(24.dp).widthIn(max = 420.dp).fillMaxWidth()) {
                Text(stringResource(R.string.control_mac), style = Type.display, color = c.label)
                Spacer(Modifier.height(6.dp))
                Text(
                    error ?: stringResource(R.string.login_hint),
                    style = Type.subhead,
                    color = if (error != null) c.red else c.secondary,
                )
                Spacer(Modifier.height(16.dp))
                Field(user, stringResource(R.string.login_username), password = false) { user = it }
                Spacer(Modifier.height(8.dp))
                Field(password, stringResource(R.string.login_password), password = true) { password = it }
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accent)
                        .pressable { if (password.isNotEmpty()) onLogin(user.trim(), password) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(R.string.login_connect), style = Type.headline, color = c.onAccent)
                }
            }
        }
    }

    @Composable
    private fun Field(value: String, hint: String, password: Boolean, onChange: (String) -> Unit) {
        val c = LocalColors.current
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.card)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            if (value.isEmpty()) Text(hint, style = Type.body, color = c.tertiary)
            BasicTextField(
                value,
                onChange,
                singleLine = true,
                textStyle = Type.body.copy(color = c.label),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
                    autoCorrectEnabled = false,
                ),
            )
        }
    }

    companion object {
        private const val EXTRA_HOST = "host"
        private const val EXTRA_SCREENS = "screens"
        private const val EXTRA_WAKE = "wake"

        /** Intent to open `mac`'s screen (its IP, its displays and the address used to wake it). */
        fun intent(context: Context, mac: Peer): Intent = Intent(context, MacScreenActivity::class.java)
            .putExtra(EXTRA_HOST, mac.ip)
            .putExtra(EXTRA_SCREENS, mac.info.screens?.flatten()?.toFloatArray())
            .putExtra(EXTRA_WAKE, mac.info.wake)
    }
}

/**
 * Shows one Mac display at a time and acts as a trackpad: one finger moves the cursor (faster the faster the finger),
 * tap = click, double-tap and drag = drag, two fingers = scroll, two-finger tap = right-click, pinch = zoom (up to
 * 20×, the view follows the cursor), three fingers = switch desktop or Mission Control.
 * `macScreens` are the displays sent by the Mac (see [layout]); `takeModifiers` supplies the modifiers for the next click.
 */
@SuppressLint("ViewConstructor")
class MacScreenView(
    context: Context,
    private val macScreens: List<List<Float>>,
    private val takeModifiers: () -> List<Int>,
) : View(context) {
    var vnc: Vnc? = null
    var onFirstFrame: (() -> Unit)? = null
    private var bitmap: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val density = resources.displayMetrics.density

    // Displays in Mac pixels, and the one the cursor is on.
    private var screens = listOf<Rect>()
    private var current = 0
    val screenCount get() = screens.size

    // Cursor in Mac pixels, and its shape (sent by the Mac; without it a circle is drawn).
    private var cursorX = 0f
    private var cursorY = 0f
    private var cursor: Bitmap? = null
    private var hotX = 0
    private var hotY = 0

    // Viewport: zoom relative to "whole display on screen" and its top-left corner, in Mac pixels.
    private var zoom = 1f
    private var viewX = 0f
    private var viewY = 0f

    init {
        isFocusableInTouchMode = true
    }

    /** View pixels per Mac pixel. */
    private val scale: Float
        get() {
            val s = screens.getOrNull(current) ?: return 1f
            return minOf(width / s.width().toFloat(), height / s.height().toFloat()) * zoom
        }

    fun resize(w: Int, h: Int) {
        bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        screens = layout(macScreens, w, h)
        Log.i("notchlink", "Mac ${w}x$h, displays $macScreens → $screens")
        current = 0
        cursorX = screens[0].exactCenterX()
        cursorY = screens[0].exactCenterY()
        zoom = 1f
        frame()
        invalidate()
    }

    /** Copies the changed area into the bitmap. Called from the connection thread. */
    fun update(x: Int, y: Int, w: Int, h: Int) {
        val client = vnc ?: return
        post {
            val b = bitmap ?: return@post
            synchronized(client.lock) {
                if (b.width != client.width || b.height != client.height) return@post
                b.setPixels(client.pixels, y * client.width + x, client.width, x, y, w, h)
            }
            onFirstFrame?.invoke()
            onFirstFrame = null
            invalidate()
        }
    }

    fun setCursor(pixels: IntArray, w: Int, h: Int, hx: Int, hy: Int) {
        cursor = if (w == 0 || h == 0) null else Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        hotX = hx
        hotY = hy
        invalidate()
    }

    companion object {
        /**
         * Where each display sits inside the `w`×`h` image sent by Screen Sharing. `screens` comes from the Mac:
         * [x, y, width, height, scale] in points. With displays of different scales (Retina + external) the image is in
         * real pixels: each display measures points × its own scale and is placed at points × the largest scale.
         * If that doesn't match the image size, displays are split in proportion to their points. No data: one display.
         */
        fun layout(screens: List<List<Float>>, w: Int, h: Int): List<Rect> {
            if (screens.isEmpty()) return listOf(Rect(0, 0, w, h))
            fun bounds(rects: List<Rect>) =
                Rect(rects.minOf { it.left }, rects.minOf { it.top }, rects.maxOf { it.right }, rects.maxOf { it.bottom })
            val top = screens.maxOf { it[4] }
            val pixels = screens.map { (x, y, sw, sh, s) ->
                Rect((x * top).toInt(), (y * top).toInt(), (x * top + sw * s).toInt(), (y * top + sh * s).toInt())
            }
            val pixelBounds = bounds(pixels)
            val matchesImage = abs(pixelBounds.width() - w) <= w / 50 && abs(pixelBounds.height() - h) <= h / 50
            if (matchesImage) return pixels
            val pointBounds = bounds(
                screens.map { (x, y, sw, sh) -> Rect(x.toInt(), y.toInt(), (x + sw).toInt(), (y + sh).toInt()) },
            )
            val scaleX = w / pointBounds.width().toFloat()
            val scaleY = h / pointBounds.height().toFloat()
            return screens.map { (x, y, sw, sh) ->
                Rect((x * scaleX).toInt(), (y * scaleY).toInt(), ((x + sw) * scaleX).toInt(), ((y + sh) * scaleY).toInt())
            }
        }
    }

    /** Moves the cursor to the center of the next display. */
    fun nextScreen() {
        if (screens.size < 2) return
        val next = screens[(current + 1) % screens.size]
        moveCursorTo(next.exactCenterX(), next.exactCenterY())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = frame()

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(AColor.BLACK)
        val b = bitmap ?: return
        val s = scale
        canvas.save()
        canvas.scale(s, s)
        canvas.translate(-viewX, -viewY)
        canvas.clipRect(screens[current])  // current display only, so the other one doesn't peek in from the sides
        canvas.drawBitmap(b, 0f, 0f, paint)
        canvas.restore()
        val px = (cursorX - viewX) * s
        val py = (cursorY - viewY) * s
        val shape = cursor
        if (shape != null) {
            // With the image shrunk a lot the cursor would be tiny: never below 0.6 view pixels per Mac pixel.
            val cs = maxOf(s, 0.6f)
            canvas.save()
            canvas.translate(px - hotX * cs, py - hotY * cs)
            canvas.scale(cs, cs)
            canvas.drawBitmap(shape, 0f, 0f, paint)
            canvas.restore()
        } else {
            // Fallback cursor: a white ring over a thicker black one, visible on any background.
            ring.color = AColor.BLACK
            ring.strokeWidth = 4 * density
            canvas.drawCircle(px, py, 7 * density, ring)
            ring.color = AColor.WHITE
            ring.strokeWidth = 2 * density
            canvas.drawCircle(px, py, 7 * density, ring)
        }
    }

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /**
     * Positions the viewport: picks the display the cursor is on and frames it. When zoomed, pans just enough to keep
     * the cursor on screen (with a margin) without going past the display's edges.
     */
    private fun frame() {
        if (screens.isEmpty() || width == 0) return
        val inside = screens.indexOfFirst { it.contains(cursorX.toInt(), cursorY.toInt()) }
        if (inside >= 0 && inside != current) {
            current = inside
            zoom = 1f
        }
        val visibleWidth = width / scale
        val visibleHeight = height / scale
        val margin = minOf(visibleWidth, visibleHeight) * 0.15f
        if (cursorX < viewX + margin) viewX = cursorX - margin
        if (cursorX > viewX + visibleWidth - margin) viewX = cursorX - visibleWidth + margin
        if (cursorY < viewY + margin) viewY = cursorY - margin
        if (cursorY > viewY + visibleHeight - margin) viewY = cursorY - visibleHeight + margin
        keepViewInsideScreen(screens[current], visibleWidth, visibleHeight)
    }

    /**
     * Stops the viewport from going past the edges of `screen`. If the viewport is larger than the screen
     * (zoomed out), the screen is centered instead.
     */
    private fun keepViewInsideScreen(screen: Rect, visibleWidth: Float, visibleHeight: Float) {
        viewX = if (visibleWidth >= screen.width()) {
            screen.left - (visibleWidth - screen.width()) / 2
        } else {
            viewX.coerceIn(screen.left.toFloat(), screen.right - visibleWidth)
        }
        viewY = if (visibleHeight >= screen.height()) {
            screen.top - (visibleHeight - screen.height()) / 2
        } else {
            viewY.coerceIn(screen.top.toFloat(), screen.bottom - visibleHeight)
        }
    }

    private fun moveCursorTo(x: Float, y: Float) {
        val b = bitmap ?: return
        cursorX = x.coerceIn(0f, b.width - 1f)
        cursorY = y.coerceIn(0f, b.height - 1f)
        vnc?.pointer(cursorX.toInt(), cursorY.toInt(), if (dragging) 1 else 0)
        frame()
        invalidate()
    }

    // MARK: Gestures

    private val slop = 8 * density
    private var downTime = 0L
    private var maxPointers = 0
    private var moved = false
    private var dragging = false
    private var dragArmed = false
    private var lastTapTime = 0L
    private var lastX = 0f
    private var lastY = 0f
    private var startX = 0f
    private var startY = 0f
    private var startSpan = 0f
    private var lastSpan = 0f
    private var pinching = false
    private var scrollX = 0f
    private var scrollY = 0f
    private var swiped = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downTime = SystemClock.uptimeMillis()
                // A second touch right after a click: if it drags, it drags with the button held down.
                dragArmed = downTime - lastTapTime < 300
                maxPointers = 1
                moved = false
                pinching = false
                swiped = false
                scrollX = 0f
                scrollY = 0f
                lastX = e.x
                lastY = e.y
                startX = e.x
                startY = e.y
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    maxPointers = maxOf(maxPointers, e.pointerCount)
                }
                if (dragging) releaseDrag()
                val (fx, fy) = focus(e)
                lastX = fx
                lastY = fy
                startX = fx
                startY = fy
                startSpan = span(e)
                lastSpan = startSpan
            }
            MotionEvent.ACTION_MOVE -> {
                val (fx, fy) = focus(e)
                val dx = fx - lastX
                val dy = fy - lastY
                lastX = fx
                lastY = fy
                if (hypot(fx - startX, fy - startY) > slop) moved = true
                when (e.pointerCount) {
                    1 -> if (maxPointers == 1 && moved) {
                        if (dragArmed && !dragging) {
                            dragging = true
                            vnc?.pointer(cursorX.toInt(), cursorY.toInt(), 1)
                        }
                        // Trackpad-like acceleration: slow movements to aim, fast ones to cross the screen.
                        val speed = 1f + minOf(hypot(dx, dy) / (6 * density), 2.5f)
                        moveCursorTo(cursorX + dx / scale * speed, cursorY + dy / scale * speed)
                    }
                    2 -> twoFingers(e, fx, fy, dx, dy)
                    3 -> threeFingers(fx - startX, fy - startY)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val quick = SystemClock.uptimeMillis() - downTime < 300
                when {
                    dragging -> releaseDrag()
                    e.actionMasked == MotionEvent.ACTION_CANCEL -> Unit
                    maxPointers == 1 && !moved && quick -> {
                        click(1)
                        lastTapTime = SystemClock.uptimeMillis()
                    }
                    maxPointers == 2 && !moved && !pinching && quick -> click(4)
                }
                if (maxPointers != 1 || moved) lastTapTime = 0
            }
        }
        return true
    }

    /** Lets go of the mouse button held during a drag. */
    private fun releaseDrag() {
        dragging = false
        vnc?.pointer(cursorX.toInt(), cursorY.toInt(), 0)
    }

    private fun click(buttons: Int) {
        val client = vnc ?: return
        client.withModifiers(takeModifiers()) { client.click(cursorX.toInt(), cursorY.toInt(), buttons) }
    }

    private fun twoFingers(e: MotionEvent, fx: Float, fy: Float, dx: Float, dy: Float) {
        val sp = span(e)
        // It's a pinch if the fingers clearly spread or close; otherwise it's a scroll.
        if (!pinching && abs(sp - startSpan) > 40 * density) pinching = true
        if (pinching) {
            val macX = viewX + fx / scale
            val macY = viewY + fy / scale
            zoom = (zoom * sp / lastSpan.coerceAtLeast(1f)).coerceIn(1f, 20f)
            lastSpan = sp
            // The point under the fingers stays under them, and the view follows if they move together.
            viewX = macX - fx / scale - dx / scale
            viewY = macY - fy / scale - dy / scale
            val screen = screens.getOrNull(current) ?: return
            keepViewInsideScreen(screen, width / scale, height / scale)
            invalidate()
            return
        }
        lastSpan = sp
        if (!moved) return
        // Natural scrolling, like the Mac trackpad: content follows the fingers. One wheel step per ~12 dp.
        val step = 12 * density
        scrollY += dy
        scrollX += dx
        val x = cursorX.toInt()
        val y = cursorY.toInt()
        while (abs(scrollY) >= step) {
            vnc?.wheel(x, y, up = scrollY > 0)
            scrollY -= if (scrollY > 0) step else -step
        }
        while (abs(scrollX) >= step) {
            vnc?.wheelSideways(x, y, left = scrollX > 0)
            scrollX -= if (scrollX > 0) step else -step
        }
    }

    /** Three fingers, once per gesture: ←/→ switch desktop (⌃← / ⌃→), ↑ Mission Control (⌃↑), ↓ app windows (⌃↓). */
    private fun threeFingers(dx: Float, dy: Float) {
        if (swiped || hypot(dx, dy) < 60 * density) return
        swiped = true
        val arrow = when {
            abs(dx) > abs(dy) -> if (dx < 0) Vnc.KEY_RIGHT else Vnc.KEY_LEFT
            dy < 0 -> Vnc.KEY_UP
            else -> Vnc.KEY_DOWN
        }
        vnc?.type(arrow, listOf(Vnc.KEY_CONTROL))
    }

    private fun focus(e: MotionEvent): Pair<Float, Float> {
        val skip = if (e.actionMasked == MotionEvent.ACTION_POINTER_UP) e.actionIndex else -1
        var sumX = 0f
        var sumY = 0f
        var count = 0
        for (i in 0 until e.pointerCount) {
            if (i == skip) continue
            sumX += e.getX(i)
            sumY += e.getY(i)
            count++
        }
        return if (count == 0) e.x to e.y else sumX / count to sumY / count
    }

    private fun span(e: MotionEvent): Float {
        if (e.pointerCount < 2) return 0f
        return hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
    }

    // MARK: Keyboard

    fun showKeyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0)
    }

    fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    }

    private fun type(keysym: Int) = vnc?.type(keysym, takeModifiers())

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // No suggestions or autocorrect: each letter is sent as soon as it's typed instead of waiting for the whole word.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
                text.codePoints().forEach { type(Vnc.keysym(it)) }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                repeat(maxOf(beforeLength, 1)) { type(Vnc.KEY_BACKSPACE) }
                return true
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val keysym = when (keyCode) {
            KeyEvent.KEYCODE_DEL -> Vnc.KEY_BACKSPACE
            KeyEvent.KEYCODE_FORWARD_DEL -> Vnc.KEY_DELETE
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Vnc.KEY_RETURN
            KeyEvent.KEYCODE_TAB -> Vnc.KEY_TAB
            KeyEvent.KEYCODE_ESCAPE -> Vnc.KEY_ESCAPE
            KeyEvent.KEYCODE_DPAD_LEFT -> Vnc.KEY_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> Vnc.KEY_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> Vnc.KEY_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> Vnc.KEY_DOWN
            else -> event.unicodeChar.takeIf { it != 0 }?.let { Vnc.keysym(it) }
        } ?: return super.onKeyDown(keyCode, event)
        type(keysym)
        return true
    }
}

/** Wakes a sleeping Mac with the Wake-on-LAN "magic packet": 6 bytes of 0xFF followed by its hardware address 16 times. */
object WakeOnLan {
    /** `address` as "aa:bb:cc:dd:ee:ff"; `lastIp` is the Mac's last IP, so the packet is also sent to its /24 network. */
    fun send(address: String, lastIp: String) {
        val mac = address.split(":").map { it.toInt(16).toByte() }
        if (mac.size != 6) return
        val packet = ByteArray(6) { -1 } + (1..16).flatMap { mac }
        val targets = listOf("255.255.255.255", lastIp.substringBeforeLast('.') + ".255")
        runCatching {
            java.net.DatagramSocket().use { socket ->
                socket.broadcast = true
                for (host in targets) for (port in listOf(7, 9)) {
                    runCatching {
                        val destination = java.net.InetAddress.getByName(host)
                        socket.send(java.net.DatagramPacket(packet, packet.size, destination, port))
                    }
                }
            }
        }
    }
}

/** The Mac's username and password. The password is encrypted with an AES key from the Keystore that never leaves the phone. */
object MacLogin {
    private const val ALIAS = "notchlink-mac-login"

    private fun prefs(context: Context) = context.getSharedPreferences("notchlink", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(spec)
        return generator.generateKey()
    }

    fun lastUser(context: Context) = prefs(context).getString("macUser", null).orEmpty()

    /** Saved username and password, or null if none exist or they can't be decrypted. */
    fun load(context: Context): Pair<String, String>? {
        val saved = prefs(context)
        val user = saved.getString("macUser", null) ?: return null
        val sealedBase64 = saved.getString("macPassword", null) ?: return null
        val sealed = Base64.decode(sealedBase64, Base64.NO_WRAP)
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12))
            user to String(cipher.doFinal(sealed, 12, sealed.size - 12))
        }.getOrNull()
    }

    fun save(context: Context, user: String, password: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(password.toByteArray())
        prefs(context).edit()
            .putString("macUser", user)
            .putString("macPassword", Base64.encodeToString(sealed, Base64.NO_WRAP))
            .apply()
    }

    /** Forgets the password (the username stays so it needn't be typed again). */
    fun clear(context: Context) = prefs(context).edit().remove("macPassword").apply()
}
