// Entry point of the app: shows the first-run screens once and then the home screen. Also starts NotchLinkService so
// the phone stays visible to the Mac.
package ar.talarico.notchlink

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotchLink.init(this)
        NotchLinkService.start(this)
        enableEdgeToEdge()
        setContent {
            var welcomed by remember { mutableStateOf(NotchLink.welcomed) }
            // The home screen's header is always black, so the clock and icons over it must be light.
            LaunchedEffect(welcomed) {
                if (welcomed) enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
            }
            NotchTheme {
                if (welcomed) HomeScreen() else Box {
                    Onboarding(onPair = { startActivity(Intent(this@MainActivity, PairActivity::class.java)) }) {
                        NotchLink.welcomed = true
                        welcomed = true
                    }
                    Banner()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Setup.refresh(this)
    }

    override fun onStart() {
        super.onStart()
        NotchLink.setVisible(true)
    }

    override fun onStop() {
        NotchLink.setVisible(false)
        super.onStop()
    }
}
