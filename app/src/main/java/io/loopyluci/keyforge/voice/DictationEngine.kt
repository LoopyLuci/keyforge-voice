package io.loopyluci.keyforge.voice

import kotlinx.coroutines.flow.StateFlow

data class DictationState(
    val isListening: Boolean = false,
    val isPreparing: Boolean = false,
    val prepareStage: String = "",
    val partialText: String = "",
    val error: String? = null,
    val level: Float = 0f
)

interface DictationEngine {
    val state: StateFlow<DictationState>
    fun start(onFinalSegment: (String) -> Unit)
    fun stop()
    fun release()
}
