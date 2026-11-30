package com.screenrecorder.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.screenrecorder.app.model.AudioSourceOption
import com.screenrecorder.app.model.RecordingState
import com.screenrecorder.app.model.ResolutionOption
import com.screenrecorder.app.ui.MainUiState
import com.screenrecorder.app.ui.theme.RecordRed
import com.screenrecorder.app.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: MainUiState,
    onStartClick: () -> Unit,
    onStopClick: () -> Unit,
    onSelectAudioSource: (AudioSourceOption) -> Unit,
    onSelectResolution: (ResolutionOption) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val recordingState = uiState.recordingState
    val isRecording = recordingState is RecordingState.Recording
    val isBusy = recordingState is RecordingState.Starting ||
        recordingState is RecordingState.Stopping
    val controlsEnabled = !isRecording && !isBusy

    val statusText = when (recordingState) {
        is RecordingState.Idle -> "Ready to record"
        is RecordingState.Starting -> "Starting..."
        is RecordingState.Recording -> "Recording"
        is RecordingState.Stopping -> "Saving recording..."
        is RecordingState.Error -> "Error"
    }

    val timerText = when (recordingState) {
        is RecordingState.Recording -> Formatters.formatElapsedSeconds(recordingState.elapsedSeconds)
        else -> "00:00:00"
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = "Screen Recorder",
                    fontWeight = FontWeight.SemiBold
                )
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            StorageIndicatorCard(
                availableBytes = uiState.availableStorageBytes,
                hasSufficientStorage = uiState.hasSufficientStorage
            )

            if (recordingState is RecordingState.Error) {
                ErrorBannerCard(
                    message = recordingState.message,
                    onDismiss = onDismissError
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Status & Timer
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isRecording) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(RecordRed)
                        )
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isRecording) RecordRed else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = timerText,
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // Large Red Record / Stop Button
            RecordActionButton(
                isRecording = isRecording,
                enabled = !isBusy,
                onClick = {
                    if (isRecording) onStopClick() else onStartClick()
                }
            )

            Text(
                text = if (isRecording) "Tap to stop and save" else "Tap to start recording",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Settings Section
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Audio Source Selector
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Audio source",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val audioOptions = AudioSourceOption.entries
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            audioOptions.forEachIndexed { index, option ->
                                SegmentedButton(
                                    selected = uiState.config.audioSource == option,
                                    onClick = { onSelectAudioSource(option) },
                                    enabled = controlsEnabled,
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = audioOptions.size
                                    ),
                                    icon = {
                                        Icon(
                                            imageVector = if (option == AudioSourceOption.MICROPHONE) {
                                                Icons.Filled.Mic
                                            } else {
                                                Icons.Filled.MicOff
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                ) {
                                    Text(option.label)
                                }
                            }
                        }
                    }

                    // Resolution Selector
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Resolution",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${uiState.config.frameRate} FPS · H.264 MP4",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val resolutionOptions = ResolutionOption.entries
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            resolutionOptions.forEachIndexed { index, option ->
                                SegmentedButton(
                                    selected = uiState.config.resolution == option,
                                    onClick = { onSelectResolution(option) },
                                    enabled = controlsEnabled,
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = resolutionOptions.size
                                    )
                                ) {
                                    Text(option.label)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun RecordActionButton(
    isRecording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val buttonDescription = if (isRecording) "Stop recording" else "Start recording"
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(
            width = 4.dp,
            color = if (enabled) RecordRed else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .size(104.dp)
            .semantics { contentDescription = buttonDescription }
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isRecording) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (enabled) RecordRed else MaterialTheme.colorScheme.outline)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(if (enabled) RecordRed else MaterialTheme.colorScheme.outline)
                )
            }
        }
    }
}

@Composable
private fun StorageIndicatorCard(
    availableBytes: Long,
    hasSufficientStorage: Boolean
) {
    val containerColor = if (hasSufficientStorage) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (hasSufficientStorage) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Storage,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "Available storage: ${Formatters.formatFileSize(availableBytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = contentColor
                )
                if (!hasSufficientStorage) {
                    Text(
                        text = "Low storage. Free up at least 100 MB to record.",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBannerCard(
    message: String,
    onDismiss: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Dismiss",
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}
