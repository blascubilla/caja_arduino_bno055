package com.geocota3d.recording

import com.geocota3d.data.AltitudeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class RecStatus { IDLE, CALIBRATING, RECORDING, PAUSED, SAVING }

data class LivePoint(val lat: Double, val lon: Double, val h: Double, val d: Double)

data class RecordingState(
    val status: RecStatus = RecStatus.IDLE,
    val trackId: Long? = null,
    val startedAtMs: Long = 0,
    val elapsedMs: Long = 0,
    val distanceM: Double = 0.0,
    val currentRelM: Double? = null,
    val minRelM: Double? = null,
    val maxRelM: Double? = null,
    val source: AltitudeSource? = null,
    val hasBarometer: Boolean = false,
    val pressureHpa: Double? = null,
    val gpsHorizontalAccM: Float? = null,
    val gpsVerticalAccM: Float? = null,
    val lastFixAgeS: Int? = null,
    val sampleCount: Int = 0,
    val calibrationProgress: Float = 0f,
    val waitingForGps: Boolean = false,
    val rebasing: Boolean = false,
    val driftCorrectionM: Double = 0.0,
    val message: String? = null,
    /** Versión de [points]: cambia cuando se agregan puntos o se re-referencia el 0 m. */
    val pointsVersion: Int = 0,
    val points: List<LivePoint> = emptyList(),
    /** Track recién guardado (para abrir el visor al terminar). */
    val lastFinishedTrackId: Long? = null,
)

/** Estado observable compartido entre el servicio y la UI (mismo proceso). */
object RecordingStore {
    private val _state = MutableStateFlow(RecordingState())
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    fun update(transform: (RecordingState) -> RecordingState) = _state.update(transform)

    fun consumeFinished() = _state.update { it.copy(lastFinishedTrackId = null) }
}
