// Building blocks shared by every screen: grouped lists, rows, switch, buttons and the radar.
package ar.talarico.notchlink

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Settings-style grouped list section: header, rounded card and footnote.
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
    val c = LocalColors.current
    // Header, footer and the large title share one inset (20 dp from the screen edge) so their text lines up.
    Column(Modifier.appear(index).padding(horizontal = 16.dp)) {
        if (header != null) {
            Row(
                Modifier.padding(start = 4.dp, top = 24.dp, bottom = 6.dp).heightIn(min = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(header, style = Type.subhead.copy(fontWeight = FontWeight.SemiBold), color = c.secondary, modifier = Modifier.weight(1f))
                if (info != null) InfoButton(header, info)
            }
        } else {
            Spacer(Modifier.height(24.dp))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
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

@Composable
private fun InfoButton(title: String, text: String) {
    val c = LocalColors.current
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
        Icon(Icons.Outlined.Info, title, tint = c.secondary, modifier = Modifier.size(19.dp))
    }
}

/**
 * List row: icon on a quiet tile, title with an optional explanation under it, a value on the right, and a chevron when
 * tapping it leads somewhere (`onClick` without `trailing`).
 */
@Composable
fun ListRow(
    title: String,
    icon: ImageVector? = null,
    subtitle: String? = null,
    value: String? = null,
    divider: Boolean = true,
    titleColor: Color = LocalColors.current.label,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = LocalColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    // The highlight shows at once on touch and fades out on release.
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
    Column(Modifier.fillMaxWidth().background(highlight).then(clickModifier)) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(14.dp))
            } else if (icon != null) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(c.fill),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, tint = c.label, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.body, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = Type.footnote, color = c.secondary)
            }
            Spacer(Modifier.width(12.dp))
            if (value != null) Text(value, style = Type.subhead, color = c.secondary, maxLines = 1)
            trailing?.invoke()
            if (onClick != null && trailing == null) {
                Icon(Icons.Rounded.ChevronRight, null, tint = c.tertiary, modifier = Modifier.padding(start = 4.dp).size(22.dp))
            }
        }
        if (divider) Box(Modifier.padding(start = 66.dp).fillMaxWidth().height(0.5.dp).background(c.separator))
    }
}

/** List row with a switch. Tapping anywhere on it changes it. */
@Composable
fun ToggleRow(
    title: String,
    icon: ImageVector,
    checked: Boolean,
    subtitle: String? = null,
    divider: Boolean = true,
    onChange: (Boolean) -> Unit,
) = ListRow(title, icon, subtitle = subtitle, divider = divider, onClick = { onChange(!checked) }, trailing = {
    Toggle(checked, title, onChange)
})

/** On/off switch with a springy thumb. `label` is what TalkBack reads. */
@Composable
private fun Toggle(checked: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val c = LocalColors.current
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val track by animateColorAsState(if (checked) c.accent else c.tertiary, label = "track")
    // While the finger is down the thumb stretches toward the middle, then springs to its side.
    val thumb by animateDpAsState(
        if (pressed) 28.dp else 22.dp,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "stretch",
    )
    val offset by animateDpAsState(
        if (checked) 42.dp - thumb else 0.dp,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "thumb",
    )
    Box(
        Modifier
            .size(48.dp, 28.dp)
            .clip(CircleShape)
            .background(track)
            .toggleable(checked, interaction, indication = null, role = Role.Switch) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onChange(it)
            }
            .semantics { contentDescription = label }
            .padding(3.dp),
    ) {
        Box(Modifier.offset(x = offset).size(thumb, 22.dp).background(if (checked) c.onAccent else Color.White, CircleShape))
    }
}

/** Makes a view shrink when pressed instead of showing Android's ripple. */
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

/** Rounded button with text. `primary` is the main action of the screen; the others are quiet. */
@Composable
fun PillButton(title: String, primary: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val c = LocalColors.current
    val haptics = LocalHapticFeedback.current
    val foreground = if (primary) c.onAccent else c.label
    Row(
        Modifier
            .pressable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .clip(CircleShape)
            .background(if (primary) c.accent else c.fill)
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp), tint = foreground)
            Spacer(Modifier.width(10.dp))
        }
        Text(title, style = Type.headline, color = foreground)
    }
}

/** Round button with an icon. `label` is what TalkBack reads. */
@Composable
fun RoundButton(icon: ImageVector, label: String, size: Dp, tint: Color = LocalColors.current.label, onClick: () -> Unit) {
    Box(
        Modifier.pressable(onClick).size(size).clip(CircleShape).background(LocalColors.current.fill),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(size * 0.52f))
    }
}

/** Waves that expand while searching. */
@Composable
fun Radar(size: Dp) {
    val color = LocalColors.current.label
    val wave = rememberInfiniteTransition(label = "radar").animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(2200, easing = LinearEasing)),
        label = "wave",
    )
    Canvas(Modifier.size(size)) {
        val radius = this.size.minDimension / 2
        for (i in 0 until 3) {
            val progress = (wave.value + i / 3f) % 1f
            drawCircle(color.copy(alpha = (1 - progress) * 0.4f), radius * (0.25f + 0.75f * progress), style = Stroke(1.5.dp.toPx()))
        }
        drawCircle(color, radius * 0.2f)
    }
}
