// The first-run screens: pair the Mac, choose what shows up in its notch, and keep the phone connected. Every step can
// be skipped and everything in them is also in the app's settings. Shown once by MainActivity.
package ar.talarico.notchlink

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val STEPS = 3

/** `onPair` opens the scanner; `onDone` is called after the last step. */
@Composable
fun Onboarding(onPair: () -> Unit, onDone: () -> Unit) {
    val c = LocalColors.current
    val pager = rememberPagerState { STEPS }
    val scope = rememberCoroutineScope()
    fun next() {
        if (pager.currentPage == STEPS - 1) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
    }
    BackHandler(pager.currentPage > 0) { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }
    val paired = NotchLink.trusted.isNotEmpty()
    // Coming back from the scanner with the Mac paired: on to the next step.
    LaunchedEffect(paired) { if (paired && pager.currentPage == 0) pager.animateScrollToPage(1) }

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            when (page) {
                0 -> Step(R.string.welcome_title, R.string.welcome_text) {
                    if (paired) PairedNote() else Box(Modifier.padding(horizontal = 24.dp)) {
                        PillButton(stringResource(R.string.pair_button), primary = true, icon = Icons.Rounded.QrCodeScanner,
                            onClick = onPair)
                    }
                }
                1 -> Step(R.string.welcome_content_title, R.string.welcome_content_text) { Section { MacContentRows() } }
                else -> Step(R.string.welcome_background_title, R.string.welcome_background_text) { Section { BackgroundRows() } }
            }
        }
        Row(Modifier.fillMaxWidth().padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(STEPS) { Dot(it == pager.currentPage) }
            }
            val last = pager.currentPage == STEPS - 1
            val skip = pager.currentPage == 0 && !paired
            val label = if (last) R.string.welcome_done else if (skip) R.string.welcome_skip else R.string.welcome_next
            PillButton(stringResource(label), primary = !skip) { next() }
        }
    }
    ConsentAlert()
}

@Composable
private fun Step(title: Int, text: Int, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalColors.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.appear(0).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(40.dp))
            Mark()
            Spacer(Modifier.height(40.dp))
            Text(stringResource(title), style = Type.display, color = c.label)
            Text(stringResource(text), style = Type.body.copy(lineHeight = Type.title.fontSize * 1.2f), color = c.secondary,
                modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
        }
        content()
    }
}

/** The brand mark: a notch with the green dot. Always black, so it gets a light tile in dark mode. */
@Composable
private fun Mark() {
    Box(
        Modifier.size(88.dp).clip(RoundedCornerShape(24.dp)).background(Color.White),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            Modifier
                .padding(top = 26.dp)
                .size(58.dp, 26.dp)
                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp, bottomStart = 11.dp, bottomEnd = 11.dp))
                .background(Color(0xFF0B0B0F)),
        ) {
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 11.dp).size(8.dp).background(Color(0xFF30D158), CircleShape))
        }
    }
}

@Composable
private fun PairedNote() {
    val c = LocalColors.current
    Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(24.dp), tint = c.signal)
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.paired_with, NotchLink.mac()?.info?.alias ?: "Mac"), style = Type.headline, color = c.label)
    }
}

@Composable
private fun Dot(selected: Boolean) {
    val c = LocalColors.current
    val width by animateDpAsState(if (selected) 22.dp else 7.dp, label = "dot")
    val color by animateColorAsState(if (selected) c.accent else c.tertiary, label = "color")
    Box(Modifier.size(width, 7.dp).background(color, CircleShape))
}
