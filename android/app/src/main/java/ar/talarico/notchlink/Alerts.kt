// What appears over a screen: incoming request, yes/no questions, explanations and the banner at the top.
// Used by HomeScreen and ShareActivity.
package ar.talarico.notchlink

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Smartphone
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Explanation shown by the ⓘ buttons (title, text); null when closed. Rendered by [InfoAlert]. */
var infoShown by mutableStateOf<Pair<String, String>?>(null)

/** The card opened by an ⓘ button. Put it once at the top level of the screen, above the content. */
@Composable
fun InfoAlert() {
    val c = LocalColors.current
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
        AlertButton(stringResource(R.string.close), c.label, bold = true) { infoShown = null }
    }
}

/** The explanation before asking for notification access is on screen. Opened by MacContentRows, closed by [ConsentAlert]. */
var consentShown by mutableStateOf(false)

/**
 * Says what notification access is for and what happens to what it reads, before opening the system's screen. Google
 * Play requires it. Put it once at the top level of each screen that uses MacContentRows.
 */
@Composable
fun ConsentAlert() {
    val c = LocalColors.current
    val context = LocalContext.current
    BackHandler(consentShown) { consentShown = false }
    AlertCard(consentShown) {
        Text(
            stringResource(R.string.consent_title),
            style = Type.headline,
            color = c.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
        )
        Text(
            stringResource(R.string.consent_text),
            style = Type.footnote,
            color = c.label,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
        )
        AlertButton(stringResource(R.string.consent_agree), c.label, bold = true) {
            consentShown = false
            context.open(NotificationForwarder.settings(context))
        }
        AlertButton(stringResource(R.string.consent_decline), c.label) { consentShown = false }
    }
}

/**
 * Asks for a star, once, after several transfers that went well (`NotchLink.starDue`). Any answer closes it for good.
 * The Google Play version offers to rate it there first.
 */
@Composable
fun StarAlert() {
    val c = LocalColors.current
    val context = LocalContext.current
    // Waits for the transfer on screen to finish. Copies from the store can be rated; the others, only starred.
    val visible = NotchLink.starDue && NotchLink.transfer == null
    BackHandler(visible) { NotchLink.starAnswered() }
    AlertCard(visible) {
        Text(
            stringResource(R.string.star_title),
            style = Type.headline,
            color = c.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
        )
        Text(
            stringResource(R.string.star_text),
            style = Type.footnote,
            color = c.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 20.dp),
        )
        if (FROM_PLAY) {
            AlertButton(stringResource(R.string.row_rate), c.label, bold = true) {
                NotchLink.starAnswered()
                context.open(web(PLAY_LISTING))
            }
        }
        AlertButton(stringResource(R.string.row_github), c.label, bold = !FROM_PLAY) {
            NotchLink.starAnswered()
            context.open(web(GITHUB))
        }
        AlertButton(stringResource(R.string.consent_decline), c.label) { NotchLink.starAnswered() }
    }
}

/** Incoming request as an alert: who, what and stacked buttons. */
@Composable
fun IncomingAlert(request: Incoming?) {
    val c = LocalColors.current
    val context = LocalContext.current
    AlertCard(request != null) {
        val req = request ?: return@AlertCard
        val deviceIcon = if (req.sender.info.isMobile) Icons.Rounded.Smartphone else Icons.Rounded.Laptop
        val what = req.files.singleOrNull()?.fileName
            ?: pluralStringResource(R.plurals.files_count, req.files.size, req.files.size)
        val size = Formatter.formatShortFileSize(context, req.totalSize)
        Box(
            Modifier
                .padding(top = 20.dp)
                .size(52.dp)
                .clip(CircleShape)
                .background(c.fill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(deviceIcon, null, tint = c.label, modifier = Modifier.size(26.dp))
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
        AlertButton(stringResource(R.string.alert_accept), c.label, bold = true) { NotchLink.decide(true) }
        AlertButton(stringResource(R.string.alert_accept_always), c.label) { NotchLink.decide(true, always = true) }
        AlertButton(stringResource(R.string.alert_decline), c.red) { NotchLink.decide(false) }
    }
}

/**
 * Yes/no question before an action that can't be undone.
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
    val c = LocalColors.current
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
        AlertButton(stringResource(R.string.cancel), c.label, bold = true, onClick = onDismiss)
    }
}

/** Dimmed backdrop and centered card shared by the alerts. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun AlertCard(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalColors.current
    AnimatedVisibility(visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        Box(Modifier.fillMaxSize().background(c.dim), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .animateEnterExit(
                        enter = scaleIn(spring(dampingRatio = 0.72f, stiffness = 520f), initialScale = 1.12f),
                        exit = scaleOut(tween(160), targetScale = 0.94f),
                    )
                    .width(310.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(c.card),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content,
            )
        }
    }
}

@Composable
private fun AlertButton(title: String, color: Color, bold: Boolean = false, onClick: () -> Unit) {
    val c = LocalColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.separator))
    Box(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .background(if (pressed) c.fill else Color.Transparent)
            .clickable(interaction, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val weight = if (bold) FontWeight.SemiBold else FontWeight.Normal
        Text(title, style = Type.body.copy(fontWeight = weight), color = color)
    }
}

/** Notice that slides in from the top and leaves on its own. */
@Composable
fun Banner() {
    val c = LocalColors.current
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
                Box(Modifier.size(8.dp).background(c.signal, CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(shown.value ?: "", style = Type.subhead.copy(fontWeight = FontWeight.Medium), color = c.label)
            }
        }
    }
}
