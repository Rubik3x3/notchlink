// Nearby devices as round icons with a progress ring. Used by the share sheet and the home screen.
package ar.talarico.notchlink

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A device bubble, with a progress ring while a transfer with it is in progress. */
@Composable
fun DeviceBubble(
    peer: Peer,
    transfer: Transfer?,
    size: Dp = 64.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = LocalColors.current
    // The transfer, only if it is a send to this device.
    val mine = transfer?.takeIf { it.peerId == peer.id && it.sending }
    val deviceIcon = if (peer.info.isMobile) Icons.Rounded.Smartphone else Icons.Rounded.Laptop
    val statusText = when (mine?.phase) {
        Phase.Waiting -> stringResource(R.string.device_waiting)
        Phase.Running -> stringResource(R.string.device_sending)
        Phase.Done -> stringResource(R.string.transfer_sent)
        Phase.Failed -> mine.message ?: stringResource(R.string.send_failed)
        null -> peer.info.deviceModel ?: ""
    }
    val statusColor = when (mine?.phase) {
        Phase.Failed -> c.red
        Phase.Done -> c.signal
        else -> c.secondary
    }
    Column(modifier.width(size + 24.dp).pressable(onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size + 10.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(c.fill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(deviceIcon, null, tint = c.label, modifier = Modifier.size(size * 0.48f))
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
    val c = LocalColors.current
    val progress by animateFloatAsState(t.progress, tween(250, easing = LinearEasing), label = "ring")
    val spin = rememberInfiniteTransition(label = "spin").animateFloat(
        0f,
        360f,
        infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "spin",
    )
    val color = when (t.phase) {
        Phase.Failed -> c.red
        Phase.Done -> c.signal
        else -> c.accent
    }
    Canvas(Modifier.size(size).rotate(if (t.phase == Phase.Waiting) spin.value else 0f)) {
        val stroke = 3.dp.toPx()
        drawCircle(color.copy(alpha = 0.18f), style = Stroke(stroke))
        val sweep = if (t.phase == Phase.Waiting) 70f else 360f * progress
        drawArc(color, -90f, sweep, false, style = Stroke(stroke, cap = StrokeCap.Round))
    }
    if (t.phase == Phase.Done) {
        Box(
            Modifier.offset(x = size / 3, y = size / 3).size(22.dp).background(c.signal, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
        }
    }
}

/** Row of nearby devices or, if there are none, what to do about it. Used by the share sheet and the home screen. */
@Composable
fun DeviceRow(peers: List<Peer>, transfer: Transfer?, onTap: (Peer) -> Unit) {
    val c = LocalColors.current
    val context = LocalContext.current
    // Searching ↔ devices found cross-fade, and the card resizes smoothly between the two.
    AnimatedContent(
        peers.isEmpty(),
        transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) using SizeTransform(clip = false) },
        label = "devices",
    ) { empty ->
        if (empty) {
            // Nobody trusted yet: in private mode nothing can find this phone, so offer to pair instead of searching forever.
            val needsPairing = NotchLink.trusted.isEmpty() && NotchLink.privateMode
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!needsPairing) Radar(72.dp)
                Text(
                    stringResource(if (needsPairing) R.string.pair_title else R.string.looking_title),
                    style = Type.headline,
                    color = c.label,
                )
                Text(
                    stringResource(if (needsPairing) R.string.pair_hint else R.string.looking_hint),
                    style = Type.footnote,
                    color = c.secondary,
                    textAlign = TextAlign.Center,
                )
                if (needsPairing) {
                    Spacer(Modifier.height(6.dp))
                    PillButton(stringResource(R.string.pair_button), primary = true) {
                        context.startActivity(Intent(context, PairActivity::class.java))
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
