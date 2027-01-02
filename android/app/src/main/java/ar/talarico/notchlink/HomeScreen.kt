// Main screen: the notch with the connection or transfer, what to send, the Mac's controls, received files and settings.
// Shown by MainActivity once the first-run screens are done.
package ar.talarico.notchlink

import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DesktopMac
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.concurrent.thread
import org.json.JSONObject

const val GITHUB = "https://github.com/Rubik3x3/notchlink"
const val PLAY_LISTING = "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

/** This is the Google Play version, the only one that can be rated there. */
val FROM_PLAY = BuildConfig.BUILD_TYPE == "play"

/** Opens an address in the browser, or in the app that handles it. Use it with `context.open`. */
fun web(address: String) = Intent(Intent.ACTION_VIEW, Uri.parse(address))

@Composable
fun HomeScreen() {
    val c = LocalColors.current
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
        // The list starts under the header, so it scrolls behind the header's rounded corners.
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(-HEADER_RADIUS)) {
            Box(Modifier.zIndex(1f)) {
                IslandHeader(onPair = { context.startActivity(Intent(context, PairActivity::class.java)) })
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                Spacer(Modifier.height(HEADER_RADIUS))
                // With nobody around, the header already says what is going on.
                if (NotchLink.peers.isNotEmpty()) {
                    Section(stringResource(R.string.section_nearby), info = stringResource(R.string.footer_tap_device), index = 1) {
                        DeviceRow(NotchLink.peers, NotchLink.transfer) { peer ->
                            target = peer
                            pickFiles.launch("*/*")
                        }
                    }
                }

                Section(index = 2) {
                    ListRow(stringResource(R.string.row_photos_videos), Icons.Rounded.PhotoLibrary) {
                        pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    }
                    ListRow(stringResource(R.string.row_files), Icons.Rounded.Folder) { pickFiles.launch("*/*") }
                    ListRow(stringResource(R.string.row_scan), Icons.Rounded.DocumentScanner) {
                        context.startActivity(Intent(context, ScanActivity::class.java))
                    }
                    ListRow(stringResource(R.string.row_voice), Icons.Rounded.Mic) {
                        context.startActivity(Intent(context, VoiceActivity::class.java))
                    }
                    ListRow(stringResource(R.string.row_clipboard), Icons.Rounded.ContentPaste, divider = false) {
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
                        ListRow(stringResource(R.string.row_open_downloads), Icons.Rounded.Download, divider = false) {
                            context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
                        }
                    }
                }

                Section(stringResource(R.string.section_settings), index = 5) {
                    ListRow(stringResource(R.string.row_name), Icons.Rounded.Smartphone, value = NotchLink.alias) {
                        context.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
                    }
                    WirelessScreenRow()
                    AwayRow()
                }
                Section(stringResource(R.string.section_notch), index = 5) { MacContentRows() }
                Section(stringResource(R.string.section_background), index = 5) { BackgroundRows() }

                val securityInfo = if (NotchLink.privateMode) R.string.footer_private_on else R.string.footer_private_off
                Section(stringResource(R.string.section_security), info = stringResource(securityInfo), index = 6) {
                    ToggleRow(stringResource(R.string.row_private_mode), Icons.Rounded.Lock, NotchLink.privateMode) { on ->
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
                    ToggleRow(
                        stringResource(R.string.row_auto_accept), Icons.Rounded.VerifiedUser, NotchLink.autoAccept,
                        divider = NotchLink.trusted.isNotEmpty(),
                    ) { on ->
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
                Section(stringResource(R.string.section_about), index = 7) {
                    ListRow(
                        "NotchLink ${BuildConfig.VERSION_NAME}",
                        Icons.Rounded.Info,
                        subtitle = stringResource(R.string.about_license),
                    ) { context.open(web("$GITHUB/blob/main/LICENSE")) }
                    if (FROM_PLAY) {
                        ListRow(stringResource(R.string.row_rate), Icons.Rounded.ThumbUp) { context.open(web(PLAY_LISTING)) }
                    }
                    ListRow(stringResource(R.string.row_github), Icons.Rounded.StarOutline) { context.open(web(GITHUB)) }
                    ListRow(stringResource(R.string.row_contribute), Icons.Rounded.Code) {
                        context.open(web("$GITHUB/blob/main/CONTRIBUTING.md"))
                    }
                    ListRow(stringResource(R.string.row_privacy_policy), Icons.Rounded.Policy, divider = false) {
                        context.open(web("https://ux.ar/apps/privacy/notchlink/"))
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        // Under the others: it waits for whatever the user is doing.
        StarAlert()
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
        ConsentAlert()
        Banner()
    }
}

/** Mac controls: screen control, screenless remote buttons. */
@Composable
private fun MacSection(mac: Peer, online: Boolean, index: Int) {
    val c = LocalColors.current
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
        ListRow(stringResource(R.string.row_control), Icons.Rounded.DesktopMac) {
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
                RoundButton(icon, stringResource(label), size = 36.dp, tint = if (online) c.label else c.tertiary) { command(name) }
            }
        }
    }
}

/** A question before something that lowers security or can't be undone, and what to do if the answer is yes. */
private class Confirm(val title: String, val message: String, val action: String, val run: () -> Unit)
