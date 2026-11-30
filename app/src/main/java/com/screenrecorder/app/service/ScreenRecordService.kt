package com.screenrecorder.app.service

import android.Manifest
import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.screenrecorder.app.data.MediaStoreRepository
import com.screenrecorder.app.data.PendingVideo
import com.screenrecorder.app.model.AudioSourceOption
import com.screenrecorder.app.model.RecordingConfig
import com.screenrecorder.app.model.RecordingEvent
import com.screenrecorder.app.model.RecordingState
import com.screenrecorder.app.model.ResolutionOption
import com.screenrecorder.app.recorder.RecordingStateHolder
import com.screenrecorder.app.recorder.StorageHelper
import com.screenrecorder.app.recorder.UnsupportedResolutionException
import com.screenrecorder.app.recorder.VideoProfileCalculator
import com.screenrecorder.app.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class ScreenRecordService : Service() {

    companion object {
        const val ACTION_START = "com.screenrecorder.app.action.START_RECORDING"
        const val ACTION_STOP = "com.screenrecorder.app.action.STOP_RECORDING"

        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_RESULT_DATA = "extra_result_data"
        private const val EXTRA_RESOLUTION = "extra_resolution"
        private const val EXTRA_AUDIO_SOURCE = "extra_audio_source"

        private const val VIRTUAL_DISPLAY_NAME = "ScreenRecorderVirtualDisplay"
        private const val AUDIO_BIT_RATE = 128_000
        private const val AUDIO_SAMPLE_RATE = 44_100
        private const val MIN_VALID_RECORDING_MS = 800L

        fun createStartIntent(
            context: Context,
            resultCode: Int,
            resultData: Intent,
            config: RecordingConfig
        ): Intent {
            return Intent(context, ScreenRecordService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, resultData)
                putExtra(EXTRA_RESOLUTION, config.resolution.name)
                putExtra(EXTRA_AUDIO_SOURCE, config.audioSource.name)
            }
        }

        fun createStopIntent(context: Context): Intent {
            return Intent(context, ScreenRecordService::class.java).apply {
                action = ACTION_STOP
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isTransitioning = AtomicBoolean(false)

    private lateinit var mediaStoreRepository: MediaStoreRepository

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var mediaRecorder: MediaRecorder? = null
    private var pendingVideo: PendingVideo? = null
    private var timerJob: Job? = null
    private var recordingStartElapsedMs: Long = 0L
    private var isRecorderStarted: Boolean = false
    private var activeConfig: RecordingConfig = RecordingConfig()

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            // Triggered when Android or the user terminates projection via system UI / screen lock policy.
            mainHandler.post {
                stopRecordingInternal(
                    fromProjectionCallback = true,
                    errorMessage = null
                )
            }
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            // Keep the active H.264 encoder surface intact; VirtualDisplay AUTO_MIRROR scales safely
            // without corrupting the MP4 bitstream on rotation or window resize.
        }
    }

    override fun onCreate() {
        super.onCreate()
        mediaStoreRepository = MediaStoreRepository(applicationContext)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStartAction(intent)
            ACTION_STOP -> stopRecordingInternal(fromProjectionCallback = false, errorMessage = null)
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep foreground recording running when the user removes the app from recent tasks.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (isRecorderStarted || mediaProjection != null || pendingVideo != null) {
            stopRecordingInternal(fromProjectionCallback = false, errorMessage = null)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun handleStartAction(intent: Intent) {
        if (RecordingStateHolder.isBusy() || !isTransitioning.compareAndSet(false, true)) {
            return
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData = getParcelableIntentExtra(intent, EXTRA_RESULT_DATA)
        val resolution = intent.getStringExtra(EXTRA_RESOLUTION)
            ?.let { runCatching { ResolutionOption.valueOf(it) }.getOrNull() }
            ?: ResolutionOption.FHD_1080P
        val audioSource = intent.getStringExtra(EXTRA_AUDIO_SOURCE)
            ?.let { runCatching { AudioSourceOption.valueOf(it) }.getOrNull() }
            ?: AudioSourceOption.SILENT

        val config = RecordingConfig(
            resolution = resolution,
            audioSource = audioSource,
            frameRate = 30
        )
        activeConfig = config
        RecordingStateHolder.updateState(RecordingState.Starting)

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            failBeforeRecording("Screen capture permission was denied.")
            return
        }

        if (!StorageHelper.hasSufficientStorage()) {
            failBeforeRecording("Insufficient storage space. At least 100 MB free is required.")
            return
        }

        val useMicrophone = config.audioSource == AudioSourceOption.MICROPHONE
        if (useMicrophone && !hasRecordAudioPermission()) {
            failBeforeRecording("Microphone permission is required for audio recording.")
            return
        }

        try {
            // 1. Start foreground service with exact required type BEFORE obtaining MediaProjection.
            val notification = NotificationHelper.buildRecordingNotification(
                context = this,
                audioSource = config.audioSource,
                startWallClockMs = System.currentTimeMillis()
            )
            startForegroundCompat(notification, includeMicrophone = useMicrophone)

            // 2. Obtain a fresh MediaProjection for this session (never reuse tokens).
            val projectionManager =
                getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = projectionManager.getMediaProjection(resultCode, resultData)
                ?: throw IllegalStateException("Failed to initialize screen capture session.")
            mediaProjection = projection

            // 3. Register callback BEFORE creating VirtualDisplay (mandatory on Android 14+).
            projection.registerCallback(projectionCallback, mainHandler)

            // 4. Resolve hardware-supported H.264 dimensions preserving screen aspect ratio.
            val profile = VideoProfileCalculator.resolveSupportedProfile(
                context = this,
                resolution = config.resolution,
                frameRate = config.frameRate
            )

            // 5. Allocate MediaStore MP4 entry and file descriptor.
            val fileName = Formatters.createRecordingFileName()
            val videoEntry = mediaStoreRepository.createPendingVideo(fileName)
            pendingVideo = videoEntry

            // 6. Configure and prepare MediaRecorder (H.264 + optional AAC -> MP4).
            val recorder = createMediaRecorder().apply {
                if (useMicrophone) {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                }
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setOutputFile(videoEntry.pfd.fileDescriptor)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setVideoSize(profile.width, profile.height)
                setVideoFrameRate(profile.frameRate)
                setVideoEncodingBitRate(profile.bitRate)
                if (useMicrophone) {
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioEncodingBitRate(AUDIO_BIT_RATE)
                    setAudioSamplingRate(AUDIO_SAMPLE_RATE)
                    setAudioChannels(1)
                }
                setOnErrorListener { _, what, extra ->
                    mainHandler.post {
                        stopRecordingInternal(
                            fromProjectionCallback = false,
                            errorMessage = "Recording stopped due to encoder error ($what/$extra)."
                        )
                    }
                }
                setOnInfoListener { _, what, _ ->
                    if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) {
                        mainHandler.post {
                            stopRecordingInternal(
                                fromProjectionCallback = false,
                                errorMessage = "Maximum file size reached. Recording saved."
                            )
                        }
                    }
                }
                prepare()
            }
            mediaRecorder = recorder

            // 7. Create VirtualDisplay attached to MediaRecorder's encoder Surface.
            virtualDisplay = projection.createVirtualDisplay(
                VIRTUAL_DISPLAY_NAME,
                profile.width,
                profile.height,
                profile.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder.surface,
                null,
                mainHandler
            ) ?: throw IllegalStateException("Failed to create virtual display.")

            // 8. Start encoding.
            recorder.start()
            isRecorderStarted = true
            recordingStartElapsedMs = SystemClock.elapsedRealtime()

            RecordingStateHolder.updateState(
                RecordingState.Recording(
                    startTimeElapsedRealtimeMs = recordingStartElapsedMs,
                    elapsedSeconds = 0L,
                    config = config
                )
            )
            startTimerLoop(config)
            isTransitioning.set(false)
        } catch (e: UnsupportedResolutionException) {
            cleanupAfterStartFailure(e.message ?: "Unsupported recording resolution.")
        } catch (e: SecurityException) {
            cleanupAfterStartFailure(
                "Permission error while starting screen recording: ${e.message ?: "access denied"}"
            )
        } catch (e: Exception) {
            cleanupAfterStartFailure(
                "Unable to initialize video encoder: ${e.message ?: "unknown error"}"
            )
        }
    }

    private fun stopRecordingInternal(
        fromProjectionCallback: Boolean,
        errorMessage: String?
    ) {
        if (!isTransitioning.compareAndSet(false, true)) {
            return
        }

        val currentState = RecordingStateHolder.state.value
        if (currentState !is RecordingState.Recording &&
            currentState !is RecordingState.Starting &&
            !isRecorderStarted &&
            mediaProjection == null
        ) {
            isTransitioning.set(false)
            stopSelf()
            return
        }

        RecordingStateHolder.updateState(RecordingState.Stopping)
        timerJob?.cancel()
        timerJob = null

        val elapsedMs = if (recordingStartElapsedMs > 0L) {
            SystemClock.elapsedRealtime() - recordingStartElapsedMs
        } else {
            0L
        }

        var stopSucceeded = false
        var shortRecordingDiscarded = false

        if (isRecorderStarted) {
            try {
                mediaRecorder?.stop()
                stopSucceeded = elapsedMs >= MIN_VALID_RECORDING_MS
                if (!stopSucceeded) {
                    shortRecordingDiscarded = true
                }
            } catch (_: RuntimeException) {
                // MediaRecorder.stop() throws RuntimeException when stopped immediately
                // before valid frames are written. Clean up without crashing.
                stopSucceeded = false
                shortRecordingDiscarded = true
            } catch (_: Exception) {
                stopSucceeded = false
            } finally {
                isRecorderStarted = false
            }
        }

        releaseMediaResources(stopProjection = !fromProjectionCallback)

        val videoEntry = pendingVideo
        pendingVideo = null

        if (videoEntry != null) {
            runCatching { videoEntry.pfd.close() }
            if (stopSucceeded) {
                mediaStoreRepository.finalizeVideo(videoEntry.uri)
                RecordingStateHolder.emitEvent(RecordingEvent.RecordingSaved(videoEntry.displayName))
            } else {
                mediaStoreRepository.deleteVideoSync(videoEntry.uri)
                if (shortRecordingDiscarded && errorMessage == null) {
                    RecordingStateHolder.emitEvent(
                        RecordingEvent.RecordingDiscarded(
                            "Recording was too short to save. Please record for at least 1 second."
                        )
                    )
                }
            }
        }

        stopForegroundCompat()

        if (errorMessage != null) {
            RecordingStateHolder.updateState(RecordingState.Error(errorMessage))
            RecordingStateHolder.emitEvent(RecordingEvent.ErrorOccurred(errorMessage))
        } else {
            RecordingStateHolder.updateState(RecordingState.Idle)
        }

        recordingStartElapsedMs = 0L
        isTransitioning.set(false)
        stopSelf()
    }

    private fun failBeforeRecording(message: String) {
        stopForegroundCompat()
        RecordingStateHolder.updateState(RecordingState.Error(message))
        RecordingStateHolder.emitEvent(RecordingEvent.ErrorOccurred(message))
        isTransitioning.set(false)
        stopSelf()
    }

    private fun cleanupAfterStartFailure(message: String) {
        timerJob?.cancel()
        timerJob = null
        isRecorderStarted = false
        releaseMediaResources(stopProjection = true)

        val videoEntry = pendingVideo
        pendingVideo = null
        if (videoEntry != null) {
            runCatching { videoEntry.pfd.close() }
            mediaStoreRepository.deleteVideoSync(videoEntry.uri)
        }

        stopForegroundCompat()
        RecordingStateHolder.updateState(RecordingState.Error(message))
        RecordingStateHolder.emitEvent(RecordingEvent.ErrorOccurred(message))
        recordingStartElapsedMs = 0L
        isTransitioning.set(false)
        stopSelf()
    }

    private fun releaseMediaResources(stopProjection: Boolean) {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { mediaRecorder?.reset() }
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null

        val projection = mediaProjection
        mediaProjection = null
        if (projection != null) {
            runCatching { projection.unregisterCallback(projectionCallback) }
            if (stopProjection) {
                runCatching { projection.stop() }
            }
        }
    }

    private fun startTimerLoop(config: RecordingConfig) {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive && isRecorderStarted) {
                val elapsedSec = ((SystemClock.elapsedRealtime() - recordingStartElapsedMs) / 1000L)
                    .coerceAtLeast(0L)
                RecordingStateHolder.updateState(
                    RecordingState.Recording(
                        startTimeElapsedRealtimeMs = recordingStartElapsedMs,
                        elapsedSeconds = elapsedSec,
                        config = config
                    )
                )
                delay(1000L)
            }
        }
    }

    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }

    private fun startForegroundCompat(notification: android.app.Notification, includeMicrophone: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var serviceTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (includeMicrophone && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NotificationHelper.NOTIFICATION_ID, notification, serviceTypes)
        } else {
            startForeground(NotificationHelper.NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    private fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun getParcelableIntentExtra(intent: Intent, key: String): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(key, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(key)
        }
    }
}
