// "Control Mac" quick settings tile: opens the Mac's screen in one tap, without going through the NotchLink app.
// Uses the last Mac seen (if it is asleep, MacScreenActivity wakes it).
package ar.talarico.notchlink

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.Toast

class MacTile : TileService() {
    override fun onClick() {
        NotchLink.init(this)
        val mac = NotchLink.mac()
        if (mac == null) {
            Toast.makeText(this, getString(R.string.tile_open_first), Toast.LENGTH_SHORT).show()
            return
        }
        val intent = MacScreenActivity.intent(this, mac).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, flags))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(intent)
        }
    }
}
