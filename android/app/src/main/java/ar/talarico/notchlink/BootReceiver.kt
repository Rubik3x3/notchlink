// Restarts NotchLinkService after the phone reboots so it stays visible to the Mac (receiving files, battery, screen
// over Wi-Fi) without opening the app. On Xiaomi, "Autostart" must also be allowed for NotchLink.
package ar.talarico.notchlink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) NotchLinkService.start(context)
    }
}
