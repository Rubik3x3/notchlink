// Puts invented data on screen for the store screenshots, so they never show a real Mac, name or file.
// Only in debug builds. Opened by docs/store/screenshots.sh with the name of the scene.
package ar.talarico.notchlink

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import kotlin.concurrent.thread

class DemoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotchLink.init(this)
        val info = DeviceInfo("Ana’s MacBook", "MacBook Air", "desktop", "A7".repeat(32))
        val mac = Peer(info, "192.0.2.10")  // address reserved for documentation
        val scene = intent.getStringExtra("scene")
        NotchLink.welcomed = scene != "welcome"
        if (scene != "welcome") {
            NotchLink.trust(mac.id)
            NotchLink.seen(mac)
        }
        when (scene) {
            "transfer" -> thread {
                // The speed comes from the time since the first call.
                NotchLink.receiving(0, 48_600_000, mac)
                Thread.sleep(1800)
                NotchLink.receiving(30_100_000, 48_600_000, mac)
            }
            "request" -> {
                NotchLink.updateTrusted(emptySet())
                val files = listOf(FileInfo("1", "Sunset.jpg", 48_600_000, "image/jpeg"))
                thread { NotchLink.ask(Incoming(mac, files), {}, {}) }
            }
        }
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
