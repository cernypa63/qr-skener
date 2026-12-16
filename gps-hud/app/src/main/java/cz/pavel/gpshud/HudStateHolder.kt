package cz.pavel.gpshud

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HudLiveState(
    val isRunning: Boolean = false,
    val hasFix: Boolean = false,
    val speedKmh: Int = 0,
    val altitudeMeters: Int? = null,
    val altitudeSource: AltitudeSource = AltitudeSource.NONE,
    val accuracyMeters: Float? = null,
    val errorMessage: String? = null
)

object HudStateHolder {
    private val _state = MutableStateFlow(HudLiveState())
    val state: StateFlow<HudLiveState> = _state.asStateFlow()

    fun update(transform: (HudLiveState) -> HudLiveState) {
        _state.value = transform(_state.value)
    }

    fun resetStopped(errorMessage: String? = null) {
        _state.value = HudLiveState(isRunning = false, errorMessage = errorMessage)
    }
}
