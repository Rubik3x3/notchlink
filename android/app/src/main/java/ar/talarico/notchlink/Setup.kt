// What the phone still needs turned on, and the rows to do it. The same rows appear in the first-run screens
// (Onboarding) and later in the app's settings (HomeScreen). Read again whenever an activity comes back to the front.
package ar.talarico.notchlink

import android.Manifest
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

data class Setup(
    val transferAlerts: Boolean = true,
    val notificationAccess: Boolean = true,
    val battery: Boolean = true,
    val autostart: Boolean = true,
    val wirelessAdb: Boolean = true,
    val tailscale: Boolean = true,
) {
    companion object {
        /** Current state. Screens redraw when it changes. */
        var current by mutableStateOf(Setup())
            private set

        /** Reads everything again. Call it from onResume: the user may be coming back from the system settings. */
        fun refresh(context: Context) {
            current = Setup(
                transferAlerts = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
                notificationAccess = NotificationForwarder.enabled(context),
                battery = context.getSystemService(PowerManager::class.java)
                    .isIgnoringBatteryOptimizations(context.packageName),
                autostart = Autostart.allowed(context),
                wirelessAdb = WirelessAdb.available(context),
                tailscale = Discovery.vpnAddresses().any(::isTailscale),
            )
        }
    }
}

/** What shows up in the Mac's notch: notifications and calls, and new photos. */
@Composable
fun MacContentRows() {
    val context = LocalContext.current
    SetupRow(R.string.row_mac_notifications, R.string.setup_mac_notifications, Icons.Rounded.NotificationsActive,
        Setup.current.notificationAccess, divider = context.declares(LatestPhoto.PERMISSION)) {
        // Turning it off needs no explanation; turning it on does, before leaving for the system's screen.
        if (Setup.current.notificationAccess) context.open(NotificationForwarder.settings(context)) else consentShown = true
    }
    if (!context.declares(LatestPhoto.PERMISSION)) return

    val askForPhotos = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) NotchLink.updateSharePhotos(true) else NotchLink.banner = context.getString(R.string.photos_need_all)
    }
    val sharing = NotchLink.sharePhotos && LatestPhoto.allowed(context)
    ToggleRow(stringResource(R.string.row_photos), Icons.Rounded.PhotoLibrary, sharing,
        subtitle = stringResource(R.string.setup_photos), divider = false) { on ->
        if (on && !LatestPhoto.allowed(context)) askForPhotos.launch(LatestPhoto.PERMISSION)
        else NotchLink.updateSharePhotos(on)
    }
}

/** What keeps the phone reachable with the app closed. */
@Composable
fun BackgroundRows() {
    val context = LocalContext.current
    val setup = Setup.current
    val appSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    // Android asks only once or twice; after that the launcher returns at once and the settings are the way.
    val askForAlerts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Setup.refresh(context)
        if (!granted) context.open(appSettings)
    }
    SetupRow(R.string.row_transfer_alerts, R.string.setup_notifications, Icons.Rounded.SwapVert, setup.transferAlerts) {
        if (Build.VERSION.SDK_INT >= 33 && !setup.transferAlerts) askForAlerts.launch(Manifest.permission.POST_NOTIFICATIONS)
        else context.open(appSettings)
    }
    val hasAutostart = Autostart.exists(context)
    SetupRow(R.string.row_background_receive, R.string.setup_battery, Icons.Rounded.BatteryChargingFull, setup.battery,
        divider = hasAutostart) {
        context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
    }
    if (hasAutostart) {
        SetupRow(R.string.row_autostart, R.string.setup_autostart, Icons.Rounded.RestartAlt, setup.autostart, divider = false) {
            context.open(Autostart.settings())
        }
    }
}

/** Screen and camera over Wi-Fi: the only setting that needs a command on the Mac. */
@Composable
fun WirelessScreenRow() {
    val context = LocalContext.current
    if (!context.declares(Manifest.permission.WRITE_SECURE_SETTINGS)) return
    SetupRow(R.string.row_screen_wifi, R.string.setup_screen_wifi, Icons.Rounded.Wifi, Setup.current.wirelessAdb) {
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("adb", WirelessAdb.GRANT_COMMAND))
        NotchLink.banner = context.getString(R.string.banner_command_copied)
    }
}

/** Reaching the Mac from another network. Opens Tailscale, or where to get it. */
@Composable
fun AwayRow() {
    val context = LocalContext.current
    SetupRow(R.string.row_away, R.string.setup_away, Icons.Rounded.VpnLock, Setup.current.tailscale, divider = false) {
        context.open(context.packageManager.getLaunchIntentForPackage("com.tailscale.ipn")
            ?: web("https://tailscale.com/download/android"))
    }
}

/**
 * Tailscale gives out addresses from 100.64.0.0 to 100.127.255.255. Other VPNs work too, but many can't reach the Mac,
 * so only this one counts as set up.
 */
fun isTailscale(address: String): Boolean {
    val parts = address.split('.').map { it.toIntOrNull() }
    return parts.size == 4 && parts[0] == 100 && parts[1] in 64..127
}

/** A setting with its state: a check when it's on; the reason to turn it on and "Turn On" when it isn't. */
@Composable
private fun SetupRow(title: Int, why: Int, icon: ImageVector, ok: Boolean, divider: Boolean = true, onClick: () -> Unit) {
    val c = LocalColors.current
    ListRow(
        stringResource(title), icon, subtitle = if (ok) null else stringResource(why), divider = divider,
        onClick = onClick,
        trailing = {
            Crossfade(ok, label = "setup") { isOn ->
                if (isOn) {
                    Icon(Icons.Rounded.CheckCircle, stringResource(R.string.setup_on), Modifier.size(22.dp), tint = c.signal)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.setup_turn_on), style = Type.subhead.copy(fontWeight = FontWeight.SemiBold),
                            color = c.orange)
                    }
                }
            }
        },
    )
}

/** Whether this version of the app can ask for `permission`: the Google Play one leaves some out (see src/play). */
private fun Context.declares(permission: String) = packageManager
    .getPackageInfo(packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().contains(permission)

/** Opens a system screen; vendors remove some of them, and that must not close the app. */
fun Context.open(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure { NotchLink.banner = getString(R.string.banner_no_app) }
}
