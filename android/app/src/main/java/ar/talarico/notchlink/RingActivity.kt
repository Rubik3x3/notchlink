// Full screen with one big Stop button while the Mac makes this phone ring, also over the lock screen.
// Opened by NotchLinkService and by its notification; closes by itself when the ringing ends, wherever it was stopped.
package ar.talarico.notchlink

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        // Leaving with Back also means the phone was found.
        onBackPressedDispatcher.addCallback(this) { stopRinging() }
        setContent {
            LaunchedEffect(NotchLink.ringing) { if (!NotchLink.ringing) finish() }
            NotchTheme(dark = true) {
                Column(
                    Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Radar(160.dp)
                    Text(
                        stringResource(R.string.notification_ringing),
                        style = Type.display,
                        color = LocalColors.current.label,
                        textAlign = TextAlign.Center,
                    )
                    PillButton(stringResource(R.string.action_stop_ringing), primary = true, onClick = ::stopRinging)
                }
            }
        }
    }

    private fun stopRinging() {
        startService(Intent(this, NotchLinkService::class.java).setAction(NotchLinkService.ACTION_STOP_RINGING))
    }
}
