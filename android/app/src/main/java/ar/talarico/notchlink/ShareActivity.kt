// Shown when "NotchLink" is picked in any app's Share menu (Gallery, Files, Chrome…): displays the AirDrop-style sheet
// over that app, with a transparent background, and closes itself after sending.
package ar.talarico.notchlink

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotchLink.init(this)
        NotchLinkService.start(this)
        val files = sharedFiles(intent)
        if (files.isEmpty()) return finish()
        setContent {
            IosTheme {
                var visible by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { visible = true }
                ShareSheet(files, visible) {
                    visible = false
                    lifecycleScope.launch {
                        delay(250)  // let the exit animation finish
                        finish()
                    }
                }
                IncomingAlert(NotchLink.incoming)
                Banner()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        NotchLink.setVisible(true)
    }

    override fun onStop() {
        NotchLink.setVisible(false)
        super.onStop()
    }

    private fun sharedFiles(intent: Intent): List<Outgoing> {
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(streamUri(intent))
            Intent.ACTION_SEND_MULTIPLE -> streamUris(intent)
            else -> emptyList()
        }
        if (uris.isNotEmpty()) return uris.map { Outgoing.file(this, it) }
        // Shared text or a link (e.g. from Chrome) goes to the Mac and lands on its clipboard.
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        return if (text.isNullOrEmpty()) emptyList() else listOf(Outgoing.text(text))
    }

    // The typed getParcelableExtra overloads only exist on Android 13+; minSdk is 29.
    private fun streamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)

    private fun streamUris(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
}
