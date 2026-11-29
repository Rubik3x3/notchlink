// "Send clipboard" quick settings tile: sends what is copied on the phone to the Mac in one tap.
// Android doesn't let apps read the clipboard in the background, so the tile opens an invisible screen
// (ClipboardActivity) that reads it as soon as it gains focus, sends it and closes.
package ar.talarico.notchlink

import android.app.Activity
import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlin.concurrent.thread

class ClipboardTile : TileService() {
    override fun onClick() {
        val intent = Intent(this, ClipboardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(intent)
        }
    }
}

class ClipboardActivity : Activity() {
    private var sent = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || sent) return
        sent = true
        // Android only allows reading the clipboard once the window has focus.
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (text.isNullOrEmpty()) return done(getString(R.string.clipboard_empty))
        NotchLink.init(this)
        NotchLinkService.start(this)
        thread {
            // If the app was closed, the Mac takes a moment to show up (it introduces itself after seeing our announcement).
            var mac: Peer? = null
            for (i in 0 until 30) {
                mac = NotchLink.peers.toList().firstOrNull { !it.info.isMobile }
                if (mac != null) break
                Thread.sleep(100)
            }
            val message = if (mac == null) getString(R.string.clipboard_mac_not_found) else runCatching {
                Client.send(this, listOf(Outgoing.text(text)), NotchLink.me(), mac, {}, { false })
                getString(R.string.clipboard_copied_on, mac.info.alias)
            }.getOrElse { it.message ?: getString(R.string.send_failed) }
            runOnUiThread { done(message) }
        }
    }

    private fun done(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }
}
