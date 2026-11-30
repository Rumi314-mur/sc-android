package com.screenrecorder.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {

    @Test
    fun formatElapsedSecondsFormatsHoursMinutesSeconds() {
        assertEquals("00:00:00", Formatters.formatElapsedSeconds(0))
        assertEquals("00:05:09", Formatters.formatElapsedSeconds(309))
        assertEquals("01:02:03", Formatters.formatElapsedSeconds(3723))
    }

    @Test
    fun formatDurationMsHandlesMinutesAndHours() {
        assertEquals("00:00", Formatters.formatDurationMs(0))
        assertEquals("05:00", Formatters.formatDurationMs(300_000))
        assertEquals("1:01:05", Formatters.formatDurationMs(3_665_000))
    }

    @Test
    fun formatFileSizeFormatsUnitsCorrectly() {
        assertEquals("0 B", Formatters.formatFileSize(0))
        assertEquals("512 B", Formatters.formatFileSize(512))
        assertEquals("1 KB", Formatters.formatFileSize(1024))
        assertEquals("2.5 MB", Formatters.formatFileSize((2.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun createRecordingFileNameHasMp4Extension() {
        val name = Formatters.createRecordingFileName(1_700_000_000_000L)
        assertTrue(name.startsWith("ScreenRec_"))
        assertTrue(name.endsWith(".mp4"))
    }
}
