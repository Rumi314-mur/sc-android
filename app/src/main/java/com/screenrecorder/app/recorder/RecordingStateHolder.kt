package com.screenrecorder.app.recorder

import com.screenrecorder.app.model.RecordingEvent
import com.screenrecorder.app.model.RecordingState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-scoped state holder decoupling [com.screenrecorder.app.service.ScreenRecordService]
 * from Activity lifecycle changes, configuration changes, and app minimization.
 */
object RecordingStateHolder {

    private val _state = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<RecordingEvent>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<RecordingEvent> = _events.asSharedFlow()

    fun updateState(newState: RecordingState) {
        _state.value = newState
    }

    fun emitEvent(event: RecordingEvent) {
        _events.tryEmit(event)
    }

    fun clearError() {
        if (_state.value is RecordingState.Error) {
            _state.value = RecordingState.Idle
        }
    }

    fun isBusy(): Boolean {
        return when (_state.value) {
            is RecordingState.Starting,
            is RecordingState.Recording,
            is RecordingState.Stopping -> true
            is RecordingState.Idle,
            is RecordingState.Error -> false
        }
    }
}
