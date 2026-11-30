package com.screenrecorder.app.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.screenrecorder.app.data.MediaStoreRepository
import com.screenrecorder.app.model.AudioSourceOption
import com.screenrecorder.app.model.RecordingConfig
import com.screenrecorder.app.model.RecordingEvent
import com.screenrecorder.app.model.RecordingItem
import com.screenrecorder.app.model.RecordingState
import com.screenrecorder.app.model.ResolutionOption
import com.screenrecorder.app.model.SortOrder
import com.screenrecorder.app.recorder.RecordingStateHolder
import com.screenrecorder.app.recorder.StorageHelper
import com.screenrecorder.app.service.ScreenRecordService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val recordingState: RecordingState = RecordingState.Idle,
    val config: RecordingConfig = RecordingConfig(),
    val availableStorageBytes: Long = 0L,
    val hasSufficientStorage: Boolean = true,
    val recordings: List<RecordingItem> = emptyList(),
    val sortOrder: SortOrder = SortOrder.NEWEST_FIRST,
    val isLoadingRecordings: Boolean = false,
    val userMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = MediaStoreRepository(appContext)
    private val thumbnailCache = LruCache<Long, Bitmap>(24)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        observeRecordingState()
        observeRecordingEvents()
        refreshStorage()
        refreshRecordings()
    }

    private fun observeRecordingState() {
        viewModelScope.launch {
            RecordingStateHolder.state.collect { state ->
                _uiState.update { current ->
                    current.copy(recordingState = state)
                }
            }
        }
    }

    private fun observeRecordingEvents() {
        viewModelScope.launch {
            RecordingStateHolder.events.collect { event ->
                when (event) {
                    is RecordingEvent.RecordingSaved -> {
                        _uiState.update { it.copy(userMessage = "Saved ${event.displayName}") }
                        refreshStorage()
                        refreshRecordings()
                    }
                    is RecordingEvent.RecordingDiscarded -> {
                        _uiState.update { it.copy(userMessage = event.reason) }
                        refreshStorage()
                    }
                    is RecordingEvent.ErrorOccurred -> {
                        _uiState.update { it.copy(userMessage = event.message) }
                        refreshStorage()
                    }
                }
            }
        }
    }

    fun selectResolution(option: ResolutionOption) {
        if (RecordingStateHolder.isBusy()) return
        _uiState.update { it.copy(config = it.config.copy(resolution = option)) }
    }

    fun selectAudioSource(option: AudioSourceOption) {
        if (RecordingStateHolder.isBusy()) return
        _uiState.update { it.copy(config = it.config.copy(audioSource = option)) }
    }

    fun refreshStorage() {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { StorageHelper.getAvailableStorageBytes() }
            _uiState.update {
                it.copy(
                    availableStorageBytes = bytes,
                    hasSufficientStorage = bytes >= StorageHelper.MIN_REQUIRED_BYTES
                )
            }
        }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRecordings = true) }
            val items = repository.loadRecordings(_uiState.value.sortOrder)
            _uiState.update {
                it.copy(
                    recordings = items,
                    isLoadingRecordings = false
                )
            }
        }
    }

    fun toggleSortOrder() {
        val next = when (_uiState.value.sortOrder) {
            SortOrder.NEWEST_FIRST -> SortOrder.OLDEST_FIRST
            SortOrder.OLDEST_FIRST -> SortOrder.NEWEST_FIRST
        }
        _uiState.update { it.copy(sortOrder = next) }
        refreshRecordings()
    }

    fun startRecording(resultCode: Int, resultData: Intent) {
        if (RecordingStateHolder.isBusy()) return
        RecordingStateHolder.clearError()
        val intent = ScreenRecordService.createStartIntent(
            context = appContext,
            resultCode = resultCode,
            resultData = resultData,
            config = _uiState.value.config
        )
        ContextCompat.startForegroundService(appContext, intent)
    }

    fun stopRecording() {
        val state = _uiState.value.recordingState
        if (state !is RecordingState.Recording && state !is RecordingState.Starting) return
        val intent = ScreenRecordService.createStopIntent(appContext)
        appContext.startService(intent)
    }

    fun renameRecording(item: RecordingItem, newName: String) {
        viewModelScope.launch {
            val result = repository.renameVideo(item.uri, newName)
            result.onSuccess { updatedName ->
                _uiState.update { it.copy(userMessage = "Renamed to $updatedName") }
                refreshRecordings()
            }.onFailure { error ->
                _uiState.update {
                    it.copy(userMessage = error.message ?: "Could not rename recording.")
                }
            }
        }
    }

    fun deleteRecording(item: RecordingItem) {
        viewModelScope.launch {
            val deleted = repository.deleteVideo(item.uri)
            if (deleted) {
                thumbnailCache.remove(item.id)
                _uiState.update { it.copy(userMessage = "Deleted ${item.displayName}") }
                refreshRecordings()
                refreshStorage()
            } else {
                _uiState.update { it.copy(userMessage = "Could not delete ${item.displayName}") }
            }
        }
    }

    suspend fun loadThumbnail(item: RecordingItem): Bitmap? {
        thumbnailCache.get(item.id)?.let { return it }
        val loaded = repository.loadThumbnail(item.uri)
        if (loaded != null) {
            thumbnailCache.put(item.id, loaded)
        }
        return loaded
    }

    fun reportMessage(message: String) {
        _uiState.update { it.copy(userMessage = message) }
    }

    fun dismissMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    fun dismissErrorState() {
        RecordingStateHolder.clearError()
    }
}
