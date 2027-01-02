// Voice notes for the Mac: record as many as needed, listen to them, delete the bad ones and send the rest together.
// They arrive as numbered .m4a files in one folder inside Downloads, with enough quality to edit. Opened from HomeScreen.
package ar.talarico.notchlink

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Letting go sooner than this is a tap: it keeps recording with no finger on the button until the next tap. */
private const val TAP_MS = 350L
/** Anything shorter was a mistake. */
private const val SHORTEST_MS = 700L
private val DISCARD_DISTANCE = 96.dp

/** Minutes and seconds of a recording, e.g. "0:07". */
fun recordingTime(millis: Long) = "%d:%02d".format(Locale.ROOT, millis / 60_000, millis / 1000 % 60)

/** Where note number `position` (from 1) goes on the Mac. The Mac creates the folder; two digits keep them in order. */
fun notePath(folder: String, position: Int) = "$folder/%02d.m4a".format(Locale.ROOT, position)

/** A finished recording that is still on the phone. */
private class Note(val file: File, val millis: Long)

/** Records one file at a time from the microphone. */
private class VoiceRecorder(private val folder: File) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var started = 0L

    val elapsed get() = SystemClock.elapsedRealtime() - started
    /** Loudest sound since the last call, from 0 to 1. */
    val level get() = runCatching { recorder?.maxAmplitude }.getOrNull()?.let { it / 32767f } ?: 0f

    /** false if the microphone can't be used now, for example during a call. */
    fun start(): Boolean {
        folder.mkdirs()
        // The list is ordered by name, so the names must sort in the order they were recorded.
        val target = File(folder, "${System.currentTimeMillis()}.m4a")
        @Suppress("DEPRECATION")  // the one that takes a context needs Android 12
        val new = MediaRecorder()
        return runCatching {
            // Unlike MIC, this source comes without the noise suppression and volume changes phones add for calls.
            new.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            new.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            new.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            new.setAudioChannels(1)
            new.setAudioSamplingRate(48_000)
            new.setAudioEncodingBitRate(256_000)  // each phone lowers it to its own limit, often 96 kbps
            new.setOutputFile(target)
            new.prepare()
            new.start()
            recorder = new
            file = target
            started = SystemClock.elapsedRealtime()
        }.onFailure {
            new.release()
            target.delete()
        }.isSuccess
    }

    /** Ends the recording and returns it. With `keep` false, or if it was too short or empty, deletes it: null. */
    fun stop(keep: Boolean): Note? {
        val millis = elapsed
        val done = runCatching { recorder?.stop() }.isSuccess  // it throws if nothing was recorded yet
        recorder?.release()
        recorder = null
        val recorded = file ?: return null
        file = null
        if (keep && done && millis >= SHORTEST_MS && recorded.length() > 0) return Note(recorded, millis)
        recorded.delete()
        return null
    }
}

class VoiceActivity : ComponentActivity() {
    // Not in the cache: the system may empty it, and these recordings exist nowhere else until they are sent.
    private val folder by lazy { File(filesDir, "voice") }
    private val recorder by lazy { VoiceRecorder(folder) }
    private val notes = mutableStateListOf<Note>()
    private var recording by mutableStateOf(false)
    /** The current recording goes on without a finger on the button. */
    private var handsFree by mutableStateOf(false)
    /** How far left the finger went, in pixels: 0 or negative. */
    private var slide by mutableFloatStateOf(0f)
    /** Notes on their way to the Mac; empty if none. They are deleted once it has them. */
    private var sending by mutableStateOf(emptyList<Note>())
    private var player: MediaPlayer? = null
    private var playing by mutableStateOf<Note?>(null)
    /** Note the user asked to delete, until they confirm. */
    private var deleting by mutableStateOf<Note?>(null)

    private val askForMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) NotchLink.banner = getString(R.string.voice_permission)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotchLink.init(this)
        NotchLinkService.start(this)
        notes += folder.listFiles().orEmpty().sortedBy { it.name }.mapNotNull { file ->
            // One without a duration was cut short when the app died, and can't be played.
            duration(file)?.let { Note(file, it) }
        }
        setContent { NotchTheme { Screen() } }
    }

    override fun onStart() {
        super.onStart()
        NotchLink.setVisible(true)
    }

    override fun onStop() {
        end(keep = true)  // the user left or a call came in: what was said is not lost
        stopPlaying()
        NotchLink.setVisible(false)
        super.onStop()
    }

    private fun duration(file: File): Long? {
        val reader = MediaMetadataRetriever()
        return runCatching {
            reader.setDataSource(file.path)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
        }.getOrNull().also { reader.release() }
    }

    private fun begin(): Boolean {
        if (sending.isNotEmpty()) return false
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askForMicrophone.launch(Manifest.permission.RECORD_AUDIO)
            return false
        }
        stopPlaying()
        recording = recorder.start()
        if (recording) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else NotchLink.banner = getString(R.string.voice_permission)
        return recording
    }

    private fun end(keep: Boolean) {
        if (!recording) return
        recording = false
        handsFree = false
        slide = 0f
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        recorder.stop(keep)?.let { notes += it }
    }

    private fun play(note: Note) {
        val again = playing == note
        stopPlaying()
        if (again) return
        player = runCatching {
            MediaPlayer().apply {
                setDataSource(note.file.path)
                setOnCompletionListener { stopPlaying() }
                prepare()
                start()
            }
        }.getOrNull()
        if (player != null) playing = note
    }

    private fun stopPlaying() {
        player?.release()
        player = null
        playing = null
    }

    private fun send() {
        stopPlaying()
        val mac = NotchLink.trustedMac()
        if (mac == null) {
            NotchLink.banner = getString(R.string.clipboard_mac_not_found)
            return
        }
        val name = "${getString(R.string.row_voice)} ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ROOT).format(Date())}"
        val files = notes.mapIndexed { i, note ->
            val info = FileInfo(UUID.randomUUID().toString(), notePath(name, i + 1), note.file.length(), "audio/mp4")
            Outgoing(info, Uri.fromFile(note.file))
        }
        if (NotchLink.send(files, mac)) sending = notes.toList()
        else NotchLink.banner = getString(R.string.error_busy, mac.info.alias)
    }

    private fun delete(note: Note) {
        if (playing == note) stopPlaying()
        notes -= note
        note.file.delete()
    }

    @Composable
    private fun Screen() {
        val c = LocalColors.current
        val transfer = NotchLink.transfer
        // The notes stay here until the Mac has them, so a failed send can be tried again.
        LaunchedEffect(transfer?.phase) {
            if (sending.isEmpty()) return@LaunchedEffect
            when (transfer?.phase) {
                Phase.Done -> {
                    sending.forEach(::delete)
                    sending = emptyList()
                    NotchLink.banner = getString(R.string.voice_sent)
                }
                Phase.Failed, null -> {
                    sending = emptyList()
                    NotchLink.banner = transfer?.message ?: getString(R.string.send_failed)
                }
                else -> Unit
            }
        }
        Box(Modifier.fillMaxSize().background(c.background)) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(Icons.Rounded.Close, stringResource(R.string.close), size = 44.dp) { finish() }
                    Text(stringResource(R.string.row_voice), style = Type.title, color = c.label, modifier = Modifier.padding(start = 16.dp))
                }
                if (notes.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 40.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.voice_empty), style = Type.subhead, color = c.secondary, textAlign = TextAlign.Center)
                    }
                } else {
                    val scroll = rememberScrollState()
                    LaunchedEffect(scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }  // show the note just added
                    Column(Modifier.weight(1f).verticalScroll(scroll).padding(bottom = 16.dp)) {
                        Section { notes.forEachIndexed { i, note -> NoteRow(note, i + 1, last = i == notes.lastIndex) } }
                    }
                }
                Controls()
            }
            // Remembers the last one asked about, so its number doesn't change while the question goes away.
            val asked = remember { mutableStateOf(0) }
            deleting?.let { asked.value = notes.indexOf(it) + 1 }
            ConfirmAlert(
                deleting != null,
                stringResource(R.string.voice_delete_title, asked.value),
                stringResource(R.string.voice_delete_message),
                stringResource(R.string.voice_delete),
                onConfirm = {
                    deleting?.let(::delete)
                    deleting = null
                },
                onDismiss = { deleting = null },
            )
            Banner()
        }
    }

    @Composable
    private fun NoteRow(note: Note, position: Int, last: Boolean) {
        val c = LocalColors.current
        val isPlaying = playing == note
        ListRow(
            stringResource(R.string.voice_number, position),
            subtitle = recordingTime(note.millis),
            divider = !last,
            leading = {
                val icon = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow
                RoundButton(icon, stringResource(R.string.remote_playpause), size = 44.dp) { if (!recording) play(note) }
            },
            trailing = {
                if (sending.isEmpty()) {
                    RoundButton(Icons.Rounded.DeleteOutline, stringResource(R.string.voice_delete), size = 44.dp, tint = c.secondary) {
                        deleting = note
                    }
                }
            },
        )
    }

    /** Bottom of the screen: send, what the microphone hears and the record button. */
    @Composable
    private fun Controls() {
        val c = LocalColors.current
        var millis by remember { mutableStateOf(0L) }
        val levels = remember { mutableStateListOf<Float>() }
        LaunchedEffect(recording) {
            levels.clear()
            millis = 0
            while (recording) {
                millis = recorder.elapsed
                levels += recorder.level
                delay(70)
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(c.card)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Always the same height, so the button doesn't move under the finger when recording starts.
            Box(Modifier.fillMaxWidth().height(84.dp), contentAlignment = Alignment.Center) {
                when {
                    recording -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(recordingTime(millis), style = Type.display, color = c.label)
                        Waves(levels, Modifier.fillMaxWidth().height(44.dp))
                    }
                    sending.isNotEmpty() -> Text(stringResource(R.string.device_sending), style = Type.body, color = c.secondary)
                    notes.isNotEmpty() -> PillButton(pluralStringResource(R.plurals.voice_send, notes.size, notes.size), primary = true, onClick = ::send)
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (handsFree) {
                    Box(Modifier.align(Alignment.CenterStart)) {
                        RoundButton(Icons.Rounded.DeleteOutline, stringResource(R.string.voice_delete), size = 56.dp, tint = c.red) { end(keep = false) }
                    }
                }
                RecordButton(levels.lastOrNull() ?: 0f)
            }
            Text(
                stringResource(if (handsFree) R.string.voice_stop_hint else if (recording) R.string.voice_cancel else R.string.voice_hint),
                style = Type.footnote,
                color = c.secondary,
                textAlign = TextAlign.Center,
                minLines = 2,  // some take two lines: the button must not move when the text changes
            )
        }
    }

    /** Hold and let go, or tap to start and tap to end. Holding and sliding left throws the recording away. */
    @Composable
    private fun RecordButton(level: Float) {
        val c = LocalColors.current
        val haptics = LocalHapticFeedback.current
        val label = stringResource(if (recording) R.string.voice_stop else R.string.voice_record)
        val halo by animateFloatAsState(if (recording) 1.08f + sqrt(level) * 0.4f else 1f, label = "level")
        Box(
            Modifier
                .offset { IntOffset(slide.roundToInt(), 0) }
                .semantics {
                    role = Role.Button
                    contentDescription = label
                    onClick {  // TalkBack can't hold and slide
                        if (recording) end(keep = true) else handsFree = begin()
                        true
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (recording) {
                            if (waitForUpOrCancellation() != null) end(keep = true)
                            return@awaitEachGesture
                        }
                        if (!begin()) return@awaitEachGesture
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        while (recording) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                if (recorder.elapsed < TAP_MS) handsFree = true else end(keep = true)
                                break
                            }
                            slide = (slide + change.position.x - down.position.x).coerceAtMost(0f)
                            if (slide < -DISCARD_DISTANCE.toPx()) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                end(keep = false)
                            }
                            change.consume()
                        }
                        slide = 0f
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(84.dp).scale(halo).background(c.red.copy(alpha = if (recording) 0.25f else 0f), CircleShape))
            Box(Modifier.size(84.dp).background(c.red, CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (handsFree) Icons.Rounded.Stop else Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }
    }

    /** What the microphone heard in the last seconds, newest on the right. */
    @Composable
    private fun Waves(levels: List<Float>, modifier: Modifier) {
        val color = LocalColors.current.red
        Canvas(modifier) {
            val bar = 3.dp.toPx()
            val step = bar * 2
            levels.takeLast((size.width / step).toInt()).asReversed().forEachIndexed { i, level ->
                // The square root makes a normal voice visible: it rarely goes over a third of the maximum.
                val height = (size.height * sqrt(level)).coerceAtLeast(bar)
                drawRoundRect(
                    color,
                    Offset(size.width - (i + 1) * step, (size.height - height) / 2),
                    Size(bar, height),
                    CornerRadius(bar / 2),
                )
            }
        }
    }
}
