// Bottom sheet to choose which device gets some files. Used by ShareActivity and HomeScreen.
package ar.talarico.notchlink

import android.net.Uri
import android.text.format.Formatter
import android.util.Size
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Bottom sheet with the row of devices. Used when sharing from another app and when picking files
 * inside NotchLink. Calls `onDismiss` on close, or shortly after a successful send.
 */
@Composable
fun ShareSheet(files: List<Outgoing>, visible: Boolean, onDismiss: () -> Unit) {
    val c = LocalColors.current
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
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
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
                    RoundButton(Icons.Rounded.Close, stringResource(R.string.close), size = 32.dp, onClick = onDismiss)
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.separator))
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
    val c = LocalColors.current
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
