// The notch at the top of the phone's home screen, the counterpart of the one on the Mac: black, hanging from the edge
// of the screen, it says whether the Mac is connected and grows to show the transfer in progress. Used by HomeScreen.
package ar.talarico.notchlink

import android.os.Build
import android.text.format.Formatter
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Radius of the header's bottom corners. */
val HEADER_RADIUS = 34.dp

private enum class HeaderState { Transfer, Connected, Offline, Unpaired }

/** `onPair` opens the scanner. */
@Composable
fun IslandHeader(onPair: () -> Unit) = NotchTheme(dark = true) {
    val c = LocalColors.current
    val mac = NotchLink.mac()
    // The transfer is cleared before its exit animation ends: keep the last one to draw meanwhile.
    var last by remember { mutableStateOf<Transfer?>(null) }
    NotchLink.transfer?.let { last = it }
    val state = when {
        NotchLink.transfer != null -> HeaderState.Transfer
        mac == null || NotchLink.trusted.isEmpty() -> HeaderState.Unpaired
        NotchLink.peers.any { it.id == mac.id } -> HeaderState.Connected
        else -> HeaderState.Offline
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = HEADER_RADIUS, bottomEnd = HEADER_RADIUS))
            .background(Color.Black)
            .statusBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        AnimatedContent(
            state,
            transitionSpec = {
                fadeIn(tween(220, delayMillis = 80)) togetherWith fadeOut(tween(120)) using
                    SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow) }
            },
            label = "header",
        ) { shown ->
            when (shown) {
                HeaderState.Transfer -> last?.let { TransferStatus(it) }
                HeaderState.Connected -> Status(mac?.info?.alias.orEmpty(), stringResource(R.string.status_connected), c.signal)
                HeaderState.Offline ->
                    Status(mac?.info?.alias.orEmpty(), stringResource(R.string.status_looking), c.tertiary, searching = true)
                HeaderState.Unpaired -> Column(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.pair_title), style = Type.display, color = c.label)
                    Text(
                        stringResource(R.string.pair_hint),
                        style = Type.subhead,
                        color = c.secondary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                    )
                    PillButton(stringResource(R.string.pair_button), primary = true, onClick = onPair)
                }
            }
        }
    }
}

@Composable
private fun Status(name: String, status: String, dot: Color, searching: Boolean = false) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = Type.display, color = c.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, style = Type.subhead, color = c.secondary)
        }
        Spacer(Modifier.width(16.dp))
        if (searching) Radar(44.dp) else Box(Modifier.size(12.dp).background(dot, androidx.compose.foundation.shape.CircleShape))
    }
}

/** Progress of the current transfer. The ring fills up and turns into a check, as on the Mac. */
@Composable
private fun TransferStatus(t: Transfer) {
    val c = LocalColors.current
    val context = LocalContext.current
    val done = t.phase == Phase.Done
    val failed = t.phase == Phase.Failed
    val doneSize = Formatter.formatShortFileSize(context, (t.progress * t.total).toLong())
    val totalSize = Formatter.formatShortFileSize(context, t.total)
    val detail = when (t.phase) {
        Phase.Waiting -> stringResource(R.string.transfer_waiting, t.peerName)
        Phase.Done -> stringResource(if (t.sending) R.string.transfer_sent else R.string.transfer_saved)
        Phase.Failed -> t.message ?: stringResource(R.string.send_failed)
        Phase.Running -> {
            val sizes = stringResource(R.string.size_of, doneSize, totalSize)
            val speed = t.speed?.let { stringResource(R.string.transfer_speed, Formatter.formatShortFileSize(context, it.toLong())) }
            listOfNotNull(sizes, speed).joinToString(" · ")
        }
    }
    // Feel the end of a transfer without looking: a firm tap when it's done, a double one if it failed.
    val view = LocalView.current
    LaunchedEffect(t.phase) {
        if (Build.VERSION.SDK_INT < 30) return@LaunchedEffect
        when (t.phase) {
            Phase.Done -> view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            Phase.Failed -> view.performHapticFeedback(HapticFeedbackConstants.REJECT)
            else -> Unit
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        StatusBadge(t)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = Type.headline, color = c.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = Type.footnote, color = if (failed) c.red else c.secondary, maxLines = 2)
        }
        if (t.phase == Phase.Running) {
            Text(
                stringResource(R.string.percent, (t.progress * 100).toInt()),
                style = Type.title.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                color = c.label,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        if (t.sending && !done && !failed) {
            Spacer(Modifier.width(12.dp))
            RoundButton(Icons.Rounded.Close, stringResource(R.string.cancel), size = 36.dp) { NotchLink.cancelSend() }
        }
    }
}

@Composable
private fun StatusBadge(t: Transfer) {
    val c = LocalColors.current
    val finished = t.phase == Phase.Done || t.phase == Phase.Failed
    val color = when (t.phase) {
        Phase.Failed -> c.red
        Phase.Done -> c.signal
        else -> c.label
    }
    val progress by animateFloatAsState(if (finished) 1f else t.progress, tween(250), label = "progress")
    val fill by animateColorAsState(if (finished) color else c.fill, tween(250), label = "fill")
    // A small bounce when it completes.
    val scale by animateFloatAsState(if (finished) 1f else 0.92f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "scale")
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(48.dp)) {
            drawCircle(fill, radius = size.minDimension / 2 * scale)
            if (!finished) {
                val stroke = 3.5.dp.toPx()
                drawArc(
                    color, -90f, 360f * progress, false,
                    topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        AnimatedContent(t.phase, label = "icon") { phase ->
            val icon = when (phase) {
                Phase.Done -> Icons.Rounded.Check
                Phase.Failed -> Icons.Rounded.PriorityHigh
                else -> if (t.sending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward
            }
            Icon(icon, null, Modifier.size(22.dp), tint = if (phase == Phase.Done || phase == Phase.Failed) Color.Black else c.label)
        }
    }
}
