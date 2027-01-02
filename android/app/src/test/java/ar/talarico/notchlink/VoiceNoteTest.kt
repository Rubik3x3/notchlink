// The time shown while a voice note is being recorded and the names the notes get on the Mac (VoiceNote.kt).
package ar.talarico.notchlink

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceNoteTest {
    @Test
    fun recordingTimeKeepsTwoDigitsForSeconds() {
        assertEquals("0:00", recordingTime(999))
        assertEquals("0:07", recordingTime(7_400))
        assertEquals("1:05", recordingTime(65_000))
        assertEquals("12:00", recordingTime(720_000))
    }

    @Test
    fun notesSortInTheOrderTheyWereRecorded() {
        val names = (1..12).map { notePath("Voice notes 2026-12-31 19.05", it) }
        assertEquals("Voice notes 2026-12-31 19.05/01.m4a", names.first())
        assertEquals(names, names.sorted())
    }
}
