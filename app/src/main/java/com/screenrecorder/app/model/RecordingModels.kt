package com.screenrecorder.app.model

import android.net.Uri

enum class AudioSourceOption(val label: String) {
    SILENT("Silent"),
    MICROPHONE("Microphone")
}

enum class ResolutionOption(
    val shortSidePx: Int,
    val label: String,
    val targetBitRateBps: Int
) {
    HD_720P(shortSidePx = 720, label = "720p", targetBitRateBps = 5_000_000),
    FHD_1080P(shortSidePx = 1080, label = "1080p", targetBitRateBps = 8_000_000)
}

data class RecordingConfig(
    val resolution: ResolutionOption = ResolutionOption.FHD_1080P,
    val audioSource: AudioSourceOption = AudioSourceOption.SILENT,
    val frameRate: Int = 30
)

sealed class RecordingState {
    data object Idle : RecordingState()
    data object Starting : RecordingState()
    data class Recording(
        val startTimeElapsedRealtimeMs: Long,
        val elapsedSeconds: Long = 0L,
        val config: RecordingConfig
    ) : RecordingState()
    data object Stopping : RecordingState()
    data class Error(val message: String) : RecordingState()
}

sealed class RecordingEvent {
    data class RecordingSaved(val displayName: String) : RecordingEvent()
    data class RecordingDiscarded(val reason: String) : RecordingEvent()
    data class ErrorOccurred(val message: String) : RecordingEvent()
}

data class RecordingItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSeconds: Long
)

enum class SortOrder(val label: String) {
    NEWEST_FIRST("Newest first"),
    OLDEST_FIRST("Oldest first")
}
