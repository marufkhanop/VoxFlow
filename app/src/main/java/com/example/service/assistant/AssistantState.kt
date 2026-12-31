package com.example.service.assistant

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AssistantPhase {
    STOPPED,
    ACTIVE_HIDDEN,
    ACTIVE_IDLE,
    RECORDING,
    PROCESSING,
    TRANSCRIPT_BOX,
    ERROR,
}

data class AssistantSnapshot(
    val phase: AssistantPhase = AssistantPhase.STOPPED,
    val lastStatusMessage: String? = null,
    val lastError: String? = null,
    val lastTranscription: String? = null,
) {
    val isRunning: Boolean
        get() = phase != AssistantPhase.STOPPED

    val isBubbleVisible: Boolean
        get() = phase == AssistantPhase.ACTIVE_IDLE ||
            phase == AssistantPhase.RECORDING ||
            phase == AssistantPhase.PROCESSING ||
            phase == AssistantPhase.TRANSCRIPT_BOX ||
            phase == AssistantPhase.ERROR
}

object AssistantStateHolder {
    private val _state = MutableStateFlow(AssistantSnapshot())
    val state: StateFlow<AssistantSnapshot> = _state.asStateFlow()

    fun update(transform: (AssistantSnapshot) -> AssistantSnapshot) {
        _state.value = transform(_state.value)
    }

    fun reset() {
        _state.value = AssistantSnapshot()
    }
}
