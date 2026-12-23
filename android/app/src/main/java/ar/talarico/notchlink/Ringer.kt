// "Make it ring": the Mac makes a misplaced phone sound at full volume, even on silent. NotchLinkService starts it when
// the "ring" command arrives and stops it from RingActivity, the notification or the Mac; it also stops by itself after a minute.
package ar.talarico.notchlink

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.provider.Settings

class Ringer(private val context: Context, private val onStop: () -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var previousVolume = 0

    /** Rings until [stop] or for a minute. Does nothing if it is already ringing. Call it on the main thread. */
    fun start() {
        if (player != null) return
        // The alarm stream is the one that still sounds on silent and in Do Not Disturb.
        previousVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        setVolume(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM))
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            isLooping = true
            // Fails if the user's ringtone file no longer exists: the notification still shows up.
            runCatching {
                setDataSource(context, Settings.System.DEFAULT_RINGTONE_URI)
                prepare()
                start()
            }
        }
        handler.postDelayed(::stop, 60_000)
    }

    /** Stops the sound and puts the alarm volume back where it was. */
    fun stop() {
        handler.removeCallbacksAndMessages(null)
        val ringing = player ?: return
        ringing.release()
        player = null
        setVolume(previousVolume)
        onStop()
    }

    // Do Not Disturb can forbid volume changes; ringing at the current volume is better than failing.
    private fun setVolume(level: Int) {
        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, level, 0) }
    }
}
