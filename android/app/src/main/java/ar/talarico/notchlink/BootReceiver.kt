// Starts NotchLinkService without opening the app, so the phone stays visible to the Mac: after a reboot, after the
// app is updated (Android kills the old process) and when NotchLink on the Mac asks for it over adb (ACTION_WAKE).
// The manifest only lets senders holding the DUMP permission in: the system and adb, not other apps.
package ar.talarico.notchlink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            // Android 15 also sends this when the app is opened after a force stop, and then refuses the service:
            // `revive` tolerates that, and the screen being opened starts it anyway.
            Intent.ACTION_BOOT_COMPLETED -> {
                NotchLink.init(context)
                NotchLink.turnedOff = false
                KeepAlive.revive(context)
            }
            Intent.ACTION_MY_PACKAGE_REPLACED, ACTION_WAKE -> KeepAlive.revive(context)
        }
    }

    companion object {
        /** Sent by PhoneTools.wake in the Mac app. */
        const val ACTION_WAKE = "ar.talarico.notchlink.WAKE"
    }
}
