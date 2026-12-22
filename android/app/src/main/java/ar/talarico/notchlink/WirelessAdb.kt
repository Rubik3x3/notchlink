// Turns Android's "Wireless debugging" on only while your Mac is on the network, so NotchLink on the Mac can show the
// phone's screen and camera without a cable (and without `adb tcpip`, which is unencrypted and resets on reboot).
// Wireless debugging uses TLS and only accepts computers paired with a code, so enabling it doesn't expose the phone
// to anyone. Needs the WRITE_SECURE_SETTINGS permission, granted once from the Mac over adb.
// Used by NotchLink (NotchLinkState) whenever the device list changes.
package ar.talarico.notchlink

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

object WirelessAdb {
    // Internal key of the "Wireless debugging" switch (Android 11+).
    private const val KEY = "adb_wifi_enabled"
    private var last: Boolean? = null

    /** Run once on the Mac, with the phone connected by USB, to grant the permission. */
    // The second half lets NotchLink read verification codes, which Android 15 and later hide from notification listeners.
    const val GRANT_COMMAND =
        "adb shell 'pm grant ar.talarico.notchlink android.permission.WRITE_SECURE_SETTINGS; " +
            "appops set --uid ar.talarico.notchlink RECEIVE_SENSITIVE_NOTIFICATIONS allow'"

    /** true once the permission has been granted with GRANT_COMMAND. */
    fun available(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Turns wireless debugging on or off; does nothing without the permission or if it is already in that state. */
    fun set(context: Context, on: Boolean) {
        if (on == last || !available(context)) return
        runCatching { Settings.Global.putInt(context.contentResolver, KEY, if (on) 1 else 0) }
            .onSuccess { last = on }
    }
}
