// Scans the QR code on the Mac and pairs with it. Full-screen camera with a frame that closes in when it reads the code.
// Opened from the first-run screens and from the notch at the top of the home screen.
package ar.talarico.notchlink

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.concurrent.thread

class PairActivity : ComponentActivity() {
    private enum class Stage { NoCamera, Scanning, Pairing, Paired }

    private var stage by mutableStateOf(Stage.NoCamera)
    private var error by mutableStateOf<String?>(null)
    /** The code that failed: the camera keeps seeing it, and trying it again would fail the same way. */
    private var rejected: PairLink? = null

    private val askForCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) stage = Stage.Scanning
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        NotchLink.init(this)
        setContent { NotchTheme(dark = true) { Screen() } }
        if (!hasCamera()) askForCamera.launch(Manifest.permission.CAMERA)
    }

    override fun onResume() {
        super.onResume()
        // Also covers coming back from the system settings.
        if (stage == Stage.NoCamera && hasCamera()) stage = Stage.Scanning
    }

    private fun hasCamera() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** Called on the main thread with every code the camera reads. */
    private fun scanned(text: String) {
        if (stage != Stage.Scanning) return
        val link = PairLink.parse(text)
        if (link == null) {
            error = getString(R.string.pair_wrong_code)
            return
        }
        if (link == rejected) return
        stage = Stage.Pairing
        error = null
        window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        thread(name = "notchlink-pair") {
            val result = runCatching { Client.pair(this, link, NotchLink.me()) }
            runOnUiThread {
                result.onSuccess(::paired).onFailure {
                    rejected = link
                    error = it.message
                    stage = Stage.Scanning
                }
            }
        }
    }

    private fun paired(mac: Peer) {
        NotchLink.trust(mac.id)
        NotchLink.seen(mac)
        NotchLinkService.start(this)
        stage = Stage.Paired
        window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        window.decorView.postDelayed({ finish() }, 1100)  // time to see the check
    }

    @Composable
    private fun Screen() {
        val c = LocalColors.current
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (stage != Stage.NoCamera) {
                AndroidView({ context -> QrCamera(context, ::scanned) }, Modifier.fillMaxSize())
                Frame()
            }
            Box(Modifier.statusBarsPadding().padding(16.dp)) {
                RoundButton(Icons.Rounded.Close, stringResource(R.string.close), size = 44.dp) { finish() }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val title = when (stage) {
                    Stage.NoCamera -> R.string.pair_camera_title
                    Stage.Scanning -> R.string.pair_scan_title
                    Stage.Pairing -> R.string.pairing_title
                    Stage.Paired -> R.string.paired_title
                }
                AnimatedContent(title, label = "title") {
                    Text(stringResource(it), style = Type.title, color = c.label, textAlign = TextAlign.Center)
                }
                val hint = error ?: stringResource(if (stage == Stage.NoCamera) R.string.pair_camera_hint else R.string.pair_scan_hint)
                Text(hint, style = Type.subhead, color = if (error != null) c.orange else c.secondary, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp))
                if (stage == Stage.NoCamera) {
                    Box(Modifier.padding(top = 20.dp)) {
                        PillButton(stringResource(R.string.pair_camera_button), primary = true) {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                        }
                    }
                }
            }
        }
    }

    /** Dims everything but a rounded window, which closes in and turns green when the Mac is paired. */
    @Composable
    private fun Frame() {
        val c = LocalColors.current
        val side by animateFloatAsState(
            if (stage == Stage.Scanning) 268f else 196f, spring(dampingRatio = 0.6f, stiffness = 260f), label = "side",
        )
        val color by animateColorAsState(if (stage == Stage.Paired) c.signal else Color.White, label = "color")
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // Its own layer, so clearing the window doesn't erase the camera underneath.
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                drawRect(Color.Black.copy(alpha = 0.55f))
                val window = Size(side.dp.toPx(), side.dp.toPx())
                val corner = Offset((size.width - window.width) / 2, (size.height - window.height) / 2)
                val radius = CornerRadius(40.dp.toPx())
                drawRoundRect(Color.Black, corner, window, radius, blendMode = BlendMode.Clear)
                drawRoundRect(color, corner, window, radius, style = Stroke(4.dp.toPx()))
            }
            when (stage) {
                Stage.Pairing -> CircularProgressIndicator(color = Color.White)
                Stage.Paired -> Box(Modifier.size(72.dp).background(c.signal, androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(40.dp), tint = Color.Black)
                }
                else -> Unit
            }
        }
    }
}
