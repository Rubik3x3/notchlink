// iOS-styled UI building blocks (Apple system colors, grouped lists, switch, alert, banner) and the AirDrop-style
// share sheet. Used by MainActivity and ShareActivity.
package ar.talarico.notchlink

import android.text.format.Formatter
import android.util.Size
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// MARK: iOS system colors (light / dark)

data class IosColors(
    val background: Color,
    val card: Color,
    val label: Color,
    val secondary: Color,
    val tertiary: Color,
    val separator: Color,
    val fill: Color,
    val blue: Color,
    val green: Color,
    val red: Color,
    val orange: Color,
    val dim: Color,
)

private val Light = IosColors(
    background = Color(0xFFF2F2F7), card = Color.White, label = Color.Black,
    secondary = Color(0x993C3C43), tertiary = Color(0x4D3C3C43), separator = Color(0x4A3C3C43),
    fill = Color(0x1F787880), blue = Color(0xFF007AFF), green = Color(0xFF34C759), red = Color(0xFFFF3B30),
    orange = Color(0xFFFF9500), dim = Color(0x66000000),
)

private val Dark = IosColors(
    background = Color.Black, card = Color(0xFF1C1C1E), label = Color.White,
    secondary = Color(0x99EBEBF5), tertiary = Color(0x4DEBEBF5), separator = Color(0x99545458),
    fill = Color(0x3D787880), blue = Color(0xFF0A84FF), green = Color(0xFF30D158), red = Color(0xFFFF453A),
    orange = Color(0xFFFF9F0A), dim = Color(0x99000000),
)

val LocalIos = staticCompositionLocalOf { Light }

@Composable
fun IosTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIos provides if (isSystemInDarkTheme()) Dark else Light, content = content)
}

/** Typography with iOS sizes (Large Title, Headline, Body, Footnote…). */
object Type {
    val largeTitle = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp)
    val title = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    val headline = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
    val body = TextStyle(fontSize = 17.sp, letterSpacing = (-0.4).sp)
    val subhead = TextStyle(fontSize = 15.sp, letterSpacing = (-0.2).sp)
    val footnote = TextStyle(fontSize = 13.sp, letterSpacing = (-0.1).sp)
    val caption = TextStyle(fontSize = 12.sp)
}

// MARK: Grouped lists

/**
 * Settings-style grouped list section: uppercase header, rounded card and footnote.
 * `info` puts an ⓘ next to the header that opens the explanation, so long help text doesn't crowd the screen.
 * `index` is its position on the screen: sections appear one after another when the screen opens.
 */
@Composable
fun Section(
    header: String? = null,
    footer: String? = null,
    info: String? = null,
    index: Int = 0,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalIos.current
    // Header, footer and the large title share one inset (20 dp from the screen edge) so their text lines up.
    Column(Modifier.appear(index).padding(horizontal = 16.dp)) {
        if (header != null) {
            Row(
                Modifier.padding(start = 4.dp, top = 24.dp, bottom = 6.dp).heightIn(min = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(header.uppercase(), style = Type.footnote, color = c.secondary, modifier = Modifier.weight(1f))
                if (info != null) InfoButton(header, info)
            }
        } else {
            Spacer(Modifier.height(24.dp))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.card)
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            content = content,
        )
        if (footer != null) {
            Text(
                footer,
                style = Type.footnote,
                color = c.secondary,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
            )
        }
    }
}

/** Fades and lifts a view in when it first appears; `index` delays it so a column of views enters in a cascade. */
@Composable
fun Modifier.appear(index: Int): Modifier {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(45L * index)
        shown = true
    }
    val progress by animateFloatAsState(
        if (shown) 1f else 0f,
        spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow),
        label = "appear",
    )
    return graphicsLayer {
        alpha = progress
        translationY = (1 - progress) * 18.dp.toPx()
    }
}

/** Explanation shown by the ⓘ buttons (title, text); null when closed. Rendered by [InfoAlert]. */
var infoShown by mutableStateOf<Pair<String, String>?>(null)

@Composable
private fun InfoButton(title: String, text: String) {
    val c = LocalIos.current
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .pressable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                infoShown = title to text
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.Info, title, tint = c.blue, modifier = Modifier.size(19.dp))
    }
}

/** The card opened by an ⓘ button. Put it once at the top level of the screen, above the content. */
@Composable
fun InfoAlert() {
    val c = LocalIos.current
    // Keeps the last text so it doesn't vanish while the card animates out.
    val last = remember { mutableStateOf<Pair<String, String>?>(null) }
    infoShown?.let { last.value = it }
    AlertCard(infoShown != null) {
        val (title, text) = last.value ?: return@AlertCard
        Text(
            title,
            style = Type.headline,
            color = c.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
        )
        Text(
            text,
            style = Type.footnote,
            color = c.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 20.dp),
        )
        AlertButton(stringResource(R.string.close), c.blue, bold = true) { infoShown = null }
    }
}

/** List row: icon in a colored square, title, value on the right and a chevron when tappable. */
@Composable
fun ListRow(
    title: String,
    icon: ImageVector? = null,
    iconColor: Color = LocalIos.current.blue,
    value: String? = null,
    divider: Boolean = true,
    titleColor: Color = LocalIos.current.label,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = LocalIos.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    // The highlight shows at once on touch and fades out on release, as on iOS.
    val highlight by animateColorAsState(
        if (pressed) c.fill else Color.Transparent,
        tween(if (pressed) 60 else 280),
        label = "row",
    )
    val clickModifier = if (onClick != null) {
        Modifier.clickable(interaction, indication = null) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
    } else {
        Modifier
    }
    Box(Modifier.fillMaxWidth().background(highlight).then(clickModifier)) {
        Row(Modifier.padding(start = 16.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                leading != null -> {
                    leading()
                    Spacer(Modifier.width(12.dp))
                }
                icon != null -> {
                    Box(
                        Modifier.size(29.dp).clip(RoundedCornerShape(7.dp)).background(iconColor),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                }
            }
            Box(Modifier.weight(1f)) {
                Row(Modifier.padding(end = 16.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = Type.body,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (value != null) Text(value, style = Type.body, color = c.secondary, maxLines = 1)
                    trailing?.invoke()
                    if (onClick != null && trailing == null) {
                        Icon(
                            Icons.Rounded.ChevronRight,
                            null,
                            tint = c.tertiary,
                            modifier = Modifier.padding(start = 4.dp).size(22.dp),
                        )
                    }
                }
                if (divider) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(c.separator),
                    )
                }
            }
        }
    }
}

/** iOS switch: green, 51×31, spring animation. */
@Composable
fun IosSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalIos.current
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val track by animateColorAsState(if (checked) c.green else c.fill, label = "track")
    // While the finger is down the thumb stretches toward the middle, then springs to its side.
    val thumb by animateDpAsState(
        if (pressed) 33.dp else 27.dp,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "stretch",
    )
    val offset by animateDpAsState(
        if (checked) 47.dp - thumb else 0.dp,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "thumb",
    )
    Box(
        Modifier
            .size(51.dp, 31.dp)
            .clip(CircleShape)
            .background(track)
            .clickable(interaction, indication = null) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onChange(!checked)
            }
            .padding(2.dp)
    ) {
        Box(
            Modifier
                .offset(x = offset)
                .size(thumb, 27.dp)
                .shadow(3.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

/** Makes a view shrink when pressed (like iOS) instead of showing Android's ripple. */
@Composable
fun Modifier.pressable(onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.94f else 1f,
        spring(stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    return this.scale(scale).clickable(interaction, indication = null, onClick = onClick)
}

// MARK: Devices (AirDrop-style bubbles)

/** A device bubble, with a progress ring while a transfer with it is in progress. */
@Composable
fun DeviceBubble(
    peer: Peer,
    transfer: Transfer?,
    size: Dp = 64.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = LocalIos.current
    // The transfer, only if it is a send to this device.
    val mine = transfer?.takeIf { it.peerId == peer.id && it.sending }
    val deviceIcon = if (peer.info.isMobile) Icons.Rounded.PhoneIphone else Icons.Rounded.Laptop
    val statusText = when (mine?.phase) {
        Phase.Waiting -> stringResource(R.string.device_waiting)
        Phase.Running -> stringResource(R.string.device_sending)
        Phase.Done -> stringResource(R.string.transfer_sent)
        Phase.Failed -> mine.message ?: stringResource(R.string.send_failed)
        null -> peer.info.deviceModel ?: ""
    }
    val statusColor = when (mine?.phase) {
        Phase.Failed -> c.red
        Phase.Done -> c.blue
        else -> c.secondary
    }
    Column(modifier.width(size + 24.dp).pressable(onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size + 10.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0xFFA6ABB7), Color(0xFF848993)))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(deviceIcon, null, tint = Color.White, modifier = Modifier.size(size * 0.48f))
            }
            if (mine != null) ProgressRing(mine, size + 10.dp)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            peer.info.alias,
            style = Type.caption.copy(fontWeight = FontWeight.Medium),
            color = c.label,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            statusText,
            style = Type.caption,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            color = statusColor,
        )
    }
}

@Composable
private fun ProgressRing(t: Transfer, size: Dp) {
    val c = LocalIos.current
    val progress by animateFloatAsState(t.progress, tween(250, easing = LinearEasing), label = "ring")
    val spin = rememberInfiniteTransition(label = "spin").animateFloat(
        0f,
        360f,
        infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "spin",
    )
    val color = when (t.phase) {
        Phase.Failed -> c.red
        Phase.Done -> c.green
        else -> c.blue
    }
    Canvas(Modifier.size(size).rotate(if (t.phase == Phase.Waiting) spin.value else 0f)) {
        val stroke = 3.dp.toPx()
        drawCircle(color.copy(alpha = 0.18f), style = Stroke(stroke))
        val sweep = if (t.phase == Phase.Waiting) 70f else 360f * progress
        drawArc(color, -90f, sweep, false, style = Stroke(stroke, cap = StrokeCap.Round))
    }
    if (t.phase == Phase.Done) {
        Box(
            Modifier.offset(x = size / 3, y = size / 3).size(22.dp).background(c.green, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
        }
    }
}

/** Row of nearby devices, or the "searching" state. */
@Composable
fun DeviceRow(peers: List<Peer>, transfer: Transfer?, onTap: (Peer) -> Unit) {
    val c = LocalIos.current
    // Searching ↔ devices found cross-fade, and the card resizes smoothly between the two.
    AnimatedContent(
        peers.isEmpty(),
        transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) using SizeTransform(clip = false) },
        label = "devices",
    ) { empty ->
        if (empty) {
            // Nobody trusted yet: in private mode nothing can find this phone, so offer to pair instead of searching forever.
            val needsPairing = NotchLink.trusted.isEmpty() && NotchLink.privateMode
            val titleRes = when {
                needsPairing -> R.string.pair_title
                NotchLink.pairing -> R.string.pairing_title
                else -> R.string.looking_title
            }
            val hintRes = when {
                needsPairing -> R.string.pair_hint
                NotchLink.pairing -> R.string.pairing_hint
                else -> R.string.looking_hint
            }
            Column(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Radar()
                Spacer(Modifier.height(12.dp))
                Text(stringResource(titleRes), style = Type.headline, color = c.label)
                Text(
                    stringResource(hintRes),
                    style = Type.footnote,
                    color = c.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                )
                when {
                    needsPairing -> PillButton(stringResource(R.string.pair_button), c.blue, Color.White) {
                        NotchLink.startPairing()
                    }
                    NotchLink.pairing -> PillButton(stringResource(R.string.cancel), c.fill, c.blue) {
                        NotchLink.cancelPairing()
                    }
                }
            }
        } else {
            LazyRow(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(peers, key = { it.id }) { peer ->
                    DeviceBubble(peer, transfer, modifier = Modifier.animateItem()) { onTap(peer) }
                }
            }
        }
    }
}

/** Rounded filled button (the "Pair" call to action). */
@Composable
private fun PillButton(title: String, background: Color, foreground: Color, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .padding(top = 14.dp)
            .clip(CircleShape)
            .background(background)
            .pressable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 22.dp, vertical = 9.dp),
    ) {
        Text(title, style = Type.subhead.copy(fontWeight = FontWeight.SemiBold), color = foreground)
    }
}

/** Waves that expand while searching (like AirDrop's radar). */
@Composable
private fun Radar() {
    val c = LocalIos.current
    val wave = rememberInfiniteTransition(label = "radar").animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(2200, easing = LinearEasing)),
        label = "wave",
    )
    Canvas(Modifier.size(84.dp)) {
        for (i in 0 until 3) {
            val waveProgress = (wave.value + i / 3f) % 1f
            drawCircle(
                c.blue.copy(alpha = (1 - waveProgress) * 0.35f),
                radius = size.minDimension / 2 * (0.25f + 0.75f * waveProgress),
                style = Stroke(2.dp.toPx()),
            )
        }
        drawCircle(c.blue, radius = 9.dp.toPx(), center = Offset(size.width / 2, size.height / 2))
    }
}

// MARK: Share sheet

/**
 * Bottom sheet like iOS's "Share" with the row of devices. Used when sharing from another app and when picking files
 * inside NotchLink. Calls `onDismiss` on close, or shortly after a successful send.
 */
@Composable
fun ShareSheet(files: List<Outgoing>, visible: Boolean, onDismiss: () -> Unit) {
    val c = LocalIos.current
    val transfer = NotchLink.transfer
    LaunchedEffect(transfer?.phase) {
        if (visible && transfer?.sending == true && transfer.phase == Phase.Done) {
            delay(1100)
            onDismiss()
        }
    }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(c.dim)
                    .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
            )
        }
        AnimatedVisibility(
            visible, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 380f)) { it },
            exit = slideOutVertically(tween(220)) { it },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                    .background(c.background)
                    // Swallows taps so they don't reach the dimmed backdrop and close the sheet.
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp)
            ) {
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .align(Alignment.CenterHorizontally)
                        .size(36.dp, 5.dp)
                        .clip(CircleShape)
                        .background(c.tertiary),
                )
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilePreview(files.firstOrNull())
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            shareTitle(files),
                            style = Type.headline,
                            color = c.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(shareSubtitle(files), style = Type.footnote, color = c.secondary, maxLines = 1)
                    }
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(c.fill).pressable(onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            stringResource(R.string.close),
                            tint = c.secondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.separator))
                Text(
                    stringResource(R.string.app_name),
                    style = Type.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = c.secondary,
                    modifier = Modifier.padding(start = 20.dp, top = 14.dp),
                )
                DeviceRow(NotchLink.peers, transfer) { peer -> NotchLink.send(files, peer) }
            }
        }
    }
}

@Composable
private fun shareSubtitle(files: List<Outgoing>): String {
    val context = LocalContext.current
    if (files.any { it.uri == null }) return stringResource(R.string.share_text_subtitle)
    return Formatter.formatShortFileSize(context, files.sumOf { it.info.size })
}

@Composable
private fun shareTitle(files: List<Outgoing>): String {
    val allImages = files.all { it.info.fileType.startsWith("image/") }
    return when {
        files.size == 1 && files[0].uri == null -> files[0].info.preview?.take(60) ?: stringResource(R.string.text)
        files.size == 1 -> files[0].info.fileName
        allImages -> pluralStringResource(R.plurals.photos_count, files.size, files.size)
        else -> pluralStringResource(R.plurals.files_count, files.size, files.size)
    }
}

/** Thumbnail of a file (photo, video, PDF…) or a generic icon. */
@Composable
fun FilePreview(file: Outgoing?, size: Dp = 48.dp) = Thumbnail(file?.uri, size)

@Composable
fun Thumbnail(uri: android.net.Uri?, size: Dp) {
    val c = LocalIos.current
    val context = LocalContext.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<android.graphics.Bitmap?>(null, uri) {
        value = if (uri == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.loadThumbnail(uri, Size(px, px), null) }.getOrNull()
            }
        }
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(c.fill), contentAlignment = Alignment.Center) {
        val thumbnail = bitmap
        if (thumbnail != null) {
            Image(thumbnail.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Rounded.InsertDriveFile, null, tint = c.secondary, modifier = Modifier.size(size * 0.5f))
        }
    }
}

// MARK: Alert and banner

/** Incoming request as an iOS alert: title, message and stacked buttons separated by hairlines. */
@Composable
fun IncomingAlert(request: Incoming?) {
    val c = LocalIos.current
    val context = LocalContext.current
    AlertCard(request != null) {
        val req = request ?: return@AlertCard
        val deviceIcon = if (req.sender.info.isMobile) Icons.Rounded.PhoneIphone else Icons.Rounded.Laptop
        val what = req.files.singleOrNull()?.fileName
            ?: pluralStringResource(R.plurals.files_count, req.files.size, req.files.size)
        val size = Formatter.formatShortFileSize(context, req.totalSize)
        Box(
            Modifier
                .padding(top = 20.dp)
                .size(52.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Color(0xFFA6ABB7), Color(0xFF848993)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(deviceIcon, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Text(
            req.sender.info.alias,
            style = Type.headline,
            color = c.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
        )
        Text(
            stringResource(R.string.alert_wants_to_share, what, size),
            style = Type.footnote,
            color = c.label,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 18.dp),
        )
        AlertButton(stringResource(R.string.alert_accept), c.blue, bold = true) { NotchLink.decide(true) }
        AlertButton(stringResource(R.string.alert_accept_always), c.blue) { NotchLink.decide(true, always = true) }
        AlertButton(stringResource(R.string.alert_decline), c.red) { NotchLink.decide(false) }
    }
}

/**
 * iOS-style yes/no question before an action that can't be undone.
 * Takes whether it is shown, title, detail, label of the destructive button, and what to do on confirm or dismiss.
 */
@Composable
fun ConfirmAlert(
    visible: Boolean,
    title: String,
    message: String,
    action: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalIos.current
    AlertCard(visible) {
        Text(
            title,
            style = Type.headline,
            color = c.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp),
        )
        Text(
            message,
            style = Type.footnote,
            color = c.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 18.dp),
        )
        AlertButton(action, c.red) {
            onConfirm()
            onDismiss()
        }
        AlertButton(stringResource(R.string.cancel), c.blue, bold = true, onClick = onDismiss)
    }
}

/** Dimmed backdrop and centered card shared by the iOS-style alerts. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun AlertCard(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalIos.current
    val cardColor = if (isSystemInDarkTheme()) Color(0xFF2C2C2E) else Color(0xFFF2F2F2)
    AnimatedVisibility(visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        Box(Modifier.fillMaxSize().background(c.dim), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .animateEnterExit(
                        enter = scaleIn(spring(dampingRatio = 0.72f, stiffness = 520f), initialScale = 1.12f),
                        exit = scaleOut(tween(160), targetScale = 0.94f),
                    )
                    .width(290.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cardColor),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content,
            )
        }
    }
}

@Composable
private fun AlertButton(title: String, color: Color, bold: Boolean = false, onClick: () -> Unit) {
    val c = LocalIos.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.separator))
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(if (pressed) c.fill else Color.Transparent)
            .clickable(interaction, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val weight = if (bold) FontWeight.SemiBold else FontWeight.Normal
        Text(title, style = Type.body.copy(fontWeight = weight), color = color)
    }
}

/** Notice that slides in from the top and leaves on its own (like an iOS notification). */
@Composable
fun Banner() {
    val c = LocalIos.current
    val text = NotchLink.banner
    val shown = remember { mutableStateOf<String?>(null) }
    if (text != null) shown.value = text
    LaunchedEffect(text) {
        if (text != null) {
            delay(2600)
            NotchLink.banner = null
        }
    }
    AnimatedVisibility(
        text != null,
        enter = slideInVertically(spring(dampingRatio = 0.75f)) { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
    ) {
        Box(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Row(
                Modifier
                    .shadow(16.dp, RoundedCornerShape(22.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .background(c.card)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).background(c.green, CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(shown.value ?: "", style = Type.subhead.copy(fontWeight = FontWeight.Medium), color = c.label)
            }
        }
    }
}
