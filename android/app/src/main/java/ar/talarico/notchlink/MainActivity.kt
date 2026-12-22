// iOS-styled main screen: nearby devices (AirDrop-style bubbles), send actions, current transfer, received files and
// settings. Also starts NotchLinkService so the phone stays visible.
package ar.talarico.notchlink

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.ClipData
import android.os.PowerManager
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DesktopMac
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import org.json.JSONObject
import android.view.HapticFeedbackConstants
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotchLink.init(this)
        NotchLinkService.start(this)
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent { IosTheme { MainScreen() } }
    }

    override fun onResume() {
        super.onResume()
        notificationAccess = NotificationForwarder.enabled(this)
        setup = Setup(
            notifications = getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
            battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
            wirelessAdb = WirelessAdb.available(this),
            autostart = Autostart.allowed(this),
        )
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

@Composable
private fun MainScreen() {
    val c = LocalIos.current
    val context = LocalContext.current
    var staged by remember { mutableStateOf(emptyList<Outgoing>()) }
    var sheet by remember { mutableStateOf(false) }
    // If a bubble was tapped, the picked files go straight to that device; otherwise the sheet opens to choose one.
    var target by remember { mutableStateOf<Peer?>(null) }
    // Pending question before something that lowers security or can't be undone; null = none.
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    fun chosen(uris: List<Uri>) {
        val files = uris.map { Outgoing.file(context, it) }
        val peer = target
        target = null
        if (files.isEmpty()) return
        if (peer != null) {
            NotchLink.send(files, peer)
        } else {
            staged = files
            sheet = true
        }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { chosen(it) }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { chosen(it) }

    Box(Modifier.fillMaxSize().background(c.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Text(
                stringResource(R.string.app_name),
                style = Type.largeTitle,
                color = c.label,
                modifier = Modifier.appear(0).padding(start = 20.dp, top = 16.dp),
            )
            Row(
                Modifier.appear(0).padding(start = 20.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(c.green))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.visible_as, NotchLink.alias), style = Type.subhead, color = c.secondary)
            }

            Section(stringResource(R.string.section_nearby), info = stringResource(R.string.footer_tap_device), index = 1) {
                DeviceRow(NotchLink.peers, NotchLink.transfer) { peer ->
                    target = peer
                    pickFiles.launch("*/*")
                }
            }

            Section(index = 2) {
                ListRow(stringResource(R.string.row_photos_videos), Icons.Rounded.PhotoLibrary, c.blue) {
                    pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
                ListRow(stringResource(R.string.row_files), Icons.Rounded.Folder, c.orange) { pickFiles.launch("*/*") }
                ListRow(stringResource(R.string.row_clipboard), Icons.Rounded.ContentPaste, c.green, divider = false) {
                    val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                    val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (text.isNullOrEmpty()) {
                        NotchLink.banner = context.getString(R.string.clipboard_empty)
                    } else {
                        staged = listOf(Outgoing.text(text))
                        sheet = true
                    }
                }
            }

            // The Mac on the network, or the last one seen (asleep: "Control" wakes it).
            NotchLink.mac()?.let { mac ->
                val online = NotchLink.peers.any { it.id == mac.id }
                MacSection(mac, online = online, index = 3)
            }

            AnimatedVisibility(
                NotchLink.transfer != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                NotchLink.transfer?.let { TransferCard(it) }
            }

            if (NotchLink.recent.isNotEmpty()) {
                Section(stringResource(R.string.section_received), index = 4) {
                    NotchLink.recent.take(6).forEach { file ->
                        ListRow(
                            file.name,
                            value = Formatter.formatShortFileSize(context, file.size),
                            leading = { Thumbnail(file.uri, 36.dp) },
                        ) {
                            runCatching {
                                val view = Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(file.uri, file.mime)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                context.startActivity(view)
                            }.onFailure { NotchLink.banner = context.getString(R.string.banner_no_app) }
                        }
                    }
                    ListRow(stringResource(R.string.row_open_downloads), Icons.Rounded.Download, c.blue, divider = false) {
                        context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
                    }
                }
            }

            Section(stringResource(R.string.section_settings), footer = setupFooter(), index = 5) {
                ListRow(stringResource(R.string.row_name), Icons.Rounded.Smartphone, c.blue, value = NotchLink.alias) {
                    context.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
                }
                SetupRow(
                    stringResource(R.string.row_transfer_alerts), Icons.Rounded.Notifications, c.red, setup.notifications,
                ) {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }
                SetupRow(
                    stringResource(R.string.row_background_receive), Icons.Rounded.BatteryChargingFull, c.orange, setup.battery,
                ) {
                    val appSettings = Uri.parse("package:${context.packageName}")
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appSettings))
                }
                if (Autostart.exists(context)) {
                    SetupRow(stringResource(R.string.row_autostart), Icons.Rounded.RestartAlt, c.green, setup.autostart) {
                        runCatching { context.startActivity(Autostart.settings()) }
                    }
                }
                SetupRow(
                    stringResource(R.string.row_screen_wifi), Icons.Rounded.ScreenShare, c.blue, setup.wirelessAdb,
                    divider = false,
                ) {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("adb", WirelessAdb.GRANT_COMMAND))
                    NotchLink.banner = context.getString(R.string.banner_command_copied)
                }
            }

            val securityInfo = if (NotchLink.privateMode) R.string.footer_private_on else R.string.footer_private_off
            Section(stringResource(R.string.section_security), info = stringResource(securityInfo), index = 6) {
                ListRow(stringResource(R.string.row_private_mode), Icons.Rounded.Lock, c.blue, trailing = {
                    IosSwitch(NotchLink.privateMode) { on ->
                        if (on) {
                            NotchLink.updatePrivateMode(true)
                        } else {
                            // Turning it off exposes the phone, so ask first.
                            confirm = Confirm(
                                context.getString(R.string.confirm_private_off_title),
                                context.getString(R.string.confirm_private_off_message),
                                context.getString(R.string.confirm_private_off_action),
                            ) { NotchLink.updatePrivateMode(false) }
                        }
                    }
                })
                ListRow(
                    stringResource(R.string.row_auto_accept),
                    Icons.Rounded.VerifiedUser,
                    c.orange,
                    divider = NotchLink.trusted.isNotEmpty(),
                    trailing = {
                        IosSwitch(NotchLink.autoAccept) { on ->
                            if (!on) {
                                NotchLink.updateAutoAccept(false)
                            } else {
                                confirm = Confirm(
                                    context.getString(R.string.confirm_auto_accept_title),
                                    context.getString(R.string.confirm_auto_accept_message),
                                    context.getString(R.string.confirm_auto_accept_action),
                                ) { NotchLink.updateAutoAccept(true) }
                            }
                        }
                    },
                )
                if (NotchLink.trusted.isNotEmpty()) {
                    ListRow(
                        stringResource(R.string.row_forget_trusted),
                        titleColor = c.red,
                        value = "${NotchLink.trusted.size}",
                        divider = false,
                    ) {
                        val count = NotchLink.trusted.size
                        val message =
                            if (NotchLink.privateMode) R.plurals.confirm_forget_message_private
                            else R.plurals.confirm_forget_message
                        confirm = Confirm(
                            context.getString(R.string.confirm_forget_title),
                            context.resources.getQuantityString(message, count, count),
                            context.getString(R.string.confirm_forget_action),
                        ) { NotchLink.updateTrusted(emptySet()) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }

        // Content scrolls under the transparent status bar; this strip keeps the clock and icons readable.
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(c.background.copy(alpha = 0.94f)),
        )
        ShareSheet(staged, sheet) { sheet = false }
        IncomingAlert(NotchLink.incoming)
        // Remember the last question so its text doesn't vanish during the exit animation.
        val shown = remember { mutableStateOf<Confirm?>(null) }
        confirm?.let { shown.value = it }
        val question = shown.value
        ConfirmAlert(
            confirm != null,
            question?.title ?: "",
            question?.message ?: "",
            question?.action ?: "",
            onConfirm = { question?.run?.invoke() },
            onDismiss = { confirm = null },
        )
        InfoAlert()
        Banner()
    }
}

/** Mac controls: screen control, screenless remote buttons and notifications in its notch. */
@Composable
private fun MacSection(mac: Peer, online: Boolean, index: Int) {
    val c = LocalIos.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    fun command(name: String) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (!online) {
            NotchLink.banner = context.getString(R.string.mac_offline_banner, mac.info.alias)
            return
        }
        thread {
            runCatching { Client.notchlink(context, mac, JSONObject().put("command", name)) }
                .onFailure { NotchLink.onMain { NotchLink.banner = it.message } }
        }
    }
    Section(mac.info.alias, footer = if (online) null else stringResource(R.string.mac_offline_footer), index = index) {
        ListRow(stringResource(R.string.row_control), Icons.Rounded.DesktopMac, c.blue) {
            context.startActivity(MacScreenActivity.intent(context, mac))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Icon, the command name the Mac understands, and what TalkBack reads.
            listOf(
                Triple(Icons.Rounded.SkipPrevious, "previous", R.string.remote_previous),
                Triple(Icons.Rounded.PlayArrow, "playpause", R.string.remote_playpause),
                Triple(Icons.Rounded.SkipNext, "next", R.string.remote_next),
                Triple(Icons.Rounded.VolumeDown, "volumedown", R.string.remote_volume_down),
                Triple(Icons.Rounded.VolumeOff, "mute", R.string.remote_mute),
                Triple(Icons.Rounded.VolumeUp, "volumeup", R.string.remote_volume_up),
                Triple(Icons.Rounded.Lock, "lock", R.string.remote_lock),
                Triple(Icons.Rounded.Bedtime, "sleep", R.string.remote_sleep),
            ).forEach { (icon, name, label) ->
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(c.fill).pressable { command(name) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, stringResource(label), tint = if (online) c.blue else c.tertiary, modifier = Modifier.size(20.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(c.separator))
        ListRow(stringResource(R.string.row_mac_notifications), Icons.Rounded.Notifications, c.red, divider = false, trailing = {
            IosSwitch(notificationAccess) {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        })
    }
}

/** The user granted NotchLink notification access (re-checked when returning to the app, e.g. from Settings). */
private var notificationAccess by mutableStateOf(false)

/** Progress of the current transfer: thin bar, bytes, speed and cancel. */
@Composable
private fun TransferCard(t: Transfer) {
    val c = LocalIos.current
    val context = LocalContext.current
    val progress by animateFloatAsState(t.progress, tween(250), label = "progress")
    val color = when (t.phase) {
        Phase.Failed -> c.red
        Phase.Done -> c.green
        else -> c.blue
    }
    // Feel the end of a transfer without looking: a firm tap when it's done, a double one if it failed.
    val view = LocalView.current
    LaunchedEffect(t.phase) {
        if (android.os.Build.VERSION.SDK_INT < 30) return@LaunchedEffect
        when (t.phase) {
            Phase.Done -> view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            Phase.Failed -> view.performHapticFeedback(HapticFeedbackConstants.REJECT)
            else -> Unit
        }
    }
    val header =
        if (t.sending) stringResource(R.string.transfer_sending_to, t.peerName)
        else stringResource(R.string.transfer_receiving)
    Section(header) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.title, style = Type.headline, color = c.label, maxLines = 1, modifier = Modifier.weight(1f))
                Text(
                    stringResource(R.string.percent, (t.progress * 100).toInt()),
                    style = Type.subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = color,
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(c.fill)) {
                Box(
                    Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(color),
                )
            }
            Spacer(Modifier.height(8.dp))
            val doneSize = Formatter.formatShortFileSize(context, (t.progress * t.total).toLong())
            val totalSize = Formatter.formatShortFileSize(context, t.total)
            val detail = when (t.phase) {
                Phase.Waiting -> stringResource(R.string.transfer_waiting, t.peerName)
                Phase.Done -> stringResource(if (t.sending) R.string.transfer_sent else R.string.transfer_saved)
                Phase.Failed -> t.message ?: stringResource(R.string.send_failed)
                Phase.Running -> buildString {
                    append(stringResource(R.string.size_of, doneSize, totalSize))
                    t.speed?.let { bytesPerSecond ->
                        val speedText = Formatter.formatShortFileSize(context, bytesPerSecond.toLong())
                        append(" · ").append(stringResource(R.string.transfer_speed, speedText))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    detail,
                    style = Type.footnote,
                    color = if (t.phase == Phase.Failed) c.red else c.secondary,
                    modifier = Modifier.weight(1f),
                )
                if (t.sending && (t.phase == Phase.Waiting || t.phase == Phase.Running)) {
                    Text(
                        stringResource(R.string.cancel),
                        style = Type.subhead,
                        color = c.red,
                        modifier = Modifier.pressable { NotchLink.cancelSend() },
                    )
                }
            }
        }
    }
}

/** What still needs enabling on the phone. Checked in onResume, so it refreshes when returning from Settings. */
private data class Setup(
    val notifications: Boolean = true,
    val battery: Boolean = true,
    val wirelessAdb: Boolean = true,
    val autostart: Boolean = true,
)

private var setup by mutableStateOf(Setup())

/** Explains what is missing and how to enable it; null when everything is ready. */
@Composable
private fun setupFooter(): String? = listOfNotNull(
    stringResource(R.string.setup_notifications).takeIf { !setup.notifications },
    stringResource(R.string.setup_battery).takeIf { !setup.battery },
    stringResource(R.string.setup_autostart).takeIf { !setup.autostart },
    stringResource(R.string.setup_screen_wifi).takeIf { !setup.wirelessAdb },
).joinToString("\n\n").ifEmpty { null }

/** Settings row with a state: "On" in gray or "Turn On" in orange. Tapping it leads to where it is enabled. */
@Composable
private fun SetupRow(
    title: String,
    icon: ImageVector,
    color: Color,
    ok: Boolean,
    divider: Boolean = true,
    onClick: () -> Unit,
) {
    val c = LocalIos.current
    ListRow(title, icon, color, divider = divider, onClick = onClick, trailing = {
        androidx.compose.animation.Crossfade(ok, label = "setup") { isOn ->
            if (isOn) {
                Text(stringResource(R.string.setup_on), style = Type.body, color = c.secondary)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(c.orange))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.setup_turn_on),
                        style = Type.body.copy(fontWeight = FontWeight.SemiBold),
                        color = c.orange,
                    )
                }
            }
        }
    })
}

/** Confirmation question: title, detail, label of the red button and what to do if confirmed. */
private class Confirm(val title: String, val message: String, val action: String, val run: () -> Unit)
