// Look of the Android app, taken from the brand (docs/brand): ink and paper, with green only for "connected" and "done".
// Every screen reads its colors from LocalColors and its text styles from Type.
package ar.talarico.notchlink

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

data class NotchColors(
    val background: Color,
    val card: Color,
    val label: Color,
    val secondary: Color,
    val tertiary: Color,
    val separator: Color,
    /** Quiet surfaces on top of a card: icon tiles, secondary buttons, tracks. */
    val fill: Color,
    /** Main buttons and what is selected; `onAccent` is the text on it. */
    val accent: Color,
    val onAccent: Color,
    /** Connected, live or done. Never decoration. */
    val signal: Color,
    val red: Color,
    val orange: Color,
    /** Behind sheets and alerts. */
    val dim: Color,
)

private val Ink = Color(0xFF0B0B0F)
private val Paper = Color(0xFFF4F4F6)

private val Light = NotchColors(
    background = Paper, card = Color.White, label = Ink,
    secondary = Color(0xFF62626B), tertiary = Color(0xFFB4B4BC), separator = Color(0x140B0B0F),
    fill = Color(0x0F0B0B0F), accent = Ink, onAccent = Color.White, signal = Color(0xFF1FA845),
    red = Color(0xFFD92D20), orange = Color(0xFFB45309), dim = Color(0x73000000),
)

private val Dark = NotchColors(
    background = Color(0xFF131317), card = Color(0xFF1E1E23), label = Paper,
    secondary = Color(0xFFA0A0AA), tertiary = Color(0xFF5C5C66), separator = Color(0x14FFFFFF),
    fill = Color(0x14FFFFFF), accent = Paper, onAccent = Ink, signal = Color(0xFF30D158),
    red = Color(0xFFFF6961), orange = Color(0xFFFFB340), dim = Color(0xA6000000),
)

val LocalColors = staticCompositionLocalOf { Light }

/** Provides the colors to `content`. `dark` is for what is always on black, like the notch and the Mac's screen. */
@Composable
fun NotchTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalColors provides if (dark) Dark else Light, content = content)
}

object Type {
    val display = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    val title = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val headline = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 16.sp)
    val subhead = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val footnote = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val caption = TextStyle(fontSize = 12.sp)
}
