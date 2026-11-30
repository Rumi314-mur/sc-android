package com.screenrecorder.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screenrecorder.app.model.AudioSourceOption
import com.screenrecorder.app.model.RecordingItem
import com.screenrecorder.app.ui.MainViewModel
import com.screenrecorder.app.ui.screens.HomeScreen
import com.screenrecorder.app.ui.screens.RecordingsScreen
import com.screenrecorder.app.ui.theme.ScreenRecorderTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private var hasPromptedNotifications = false

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startRecording(result.resultCode, data)
        } else {
            viewModel.reportMessage("Screen capture permission was denied.")
        }
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            continueStartFlowAfterAudioCheck()
        } else {
            viewModel.reportMessage(
                "Microphone permission was denied. Switch to Silent or grant permission in Settings."
            )
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Proceed with screen capture consent regardless; recording still works,
        // though the notification Stop control requires notification permission on Android 13+.
        launchScreenCaptureConsent()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            ScreenRecorderTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(uiState.userMessage) {
                    val message = uiState.userMessage
                    if (message != null) {
                        snackbarHostState.showSnackbar(message)
                        viewModel.dismissMessage()
                    }
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Filled.FiberManualRecord,
                                        contentDescription = "Record"
                                    )
                                },
                                label = { Text("Record") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = {
                                    selectedTab = 1
                                    viewModel.refreshRecordings()
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Filled.VideoLibrary,
                                        contentDescription = "Recordings"
                                    )
                                },
                                label = { Text("Recordings") }
                            )
                        }
                    }
                ) { innerPadding ->
                    when (selectedTab) {
                        0 -> HomeScreen(
                            uiState = uiState,
                            onStartClick = { initiateRecordingFlow() },
                            onStopClick = { viewModel.stopRecording() },
                            onSelectAudioSource = { viewModel.selectAudioSource(it) },
                            onSelectResolution = { viewModel.selectResolution(it) },
                            onDismissError = { viewModel.dismissErrorState() },
                            modifier = Modifier.padding(innerPadding)
                        )
                        else -> RecordingsScreen(
                            recordings = uiState.recordings,
                            sortOrder = uiState.sortOrder,
                            onToggleSortOrder = { viewModel.toggleSortOrder() },
                            onPlay = { playRecording(it) },
                            onShare = { shareRecording(it) },
                            onRename = { item, newName -> viewModel.renameRecording(item, newName) },
                            onDelete = { viewModel.deleteRecording(it) },
                            onLoadThumbnail = { viewModel.loadThumbnail(it) },
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStorage()
        viewModel.refreshRecordings()
    }

    private fun initiateRecordingFlow() {
        val state = viewModel.uiState.value
        if (!state.hasSufficientStorage) {
            viewModel.reportMessage(
                "Insufficient storage space. Free up at least 100 MB before recording."
            )
            return
        }

        val needsMic = state.config.audioSource == AudioSourceOption.MICROPHONE
        if (needsMic && !hasPermission(Manifest.permission.RECORD_AUDIO)) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        continueStartFlowAfterAudioCheck()
    }

    private fun continueStartFlowAfterAudioCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(Manifest.permission.POST_NOTIFICATIONS) &&
            !hasPromptedNotifications
        ) {
            hasPromptedNotifications = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        launchScreenCaptureConsent()
    }

    private fun launchScreenCaptureConsent() {
        try {
            val projectionManager =
                getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            // Explicitly request fresh consent for every recording session.
            screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
        } catch (e: Exception) {
            viewModel.reportMessage(
                "Unable to request screen capture permission: ${e.message ?: "unknown error"}"
            )
        }
    }

    private fun playRecording(item: RecordingItem) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(item.uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            viewModel.reportMessage("No video player app found to play this recording.")
        } catch (_: Exception) {
            viewModel.reportMessage("Unable to open recording.")
        }
    }

    private fun shareRecording(item: RecordingItem) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(shareIntent, "Share recording"))
        } catch (_: Exception) {
            viewModel.reportMessage("Unable to share recording.")
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            permission
        ) == PackageManager.PERMISSION_GRANTED
    }
}
