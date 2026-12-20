package com.geocota3d.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Settings(
    /** Compensar deriva barométrica contra GNSS durante la grabación. */
    val driftCompensation: Boolean = false,
    /** Temperatura del aire para la fórmula hipsométrica (°C). */
    val airTempC: Double = 15.0,
    /** Mostrar mapa base (teselas OpenStreetMap, requiere internet). */
    val showMapTiles: Boolean = true,
    /** Ofrecer automáticamente cierre de bucle al finalizar si se volvió al origen. */
    val autoLoopClosure: Boolean = true,
    /** Exageración vertical por defecto del visor. */
    val defaultExaggeration: Float = 5f,
    /** Nombre de quien graba: se guarda en cada track y viaja al compartir. */
    val userName: String = "",
)

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("geocota_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Settings> = _state.asStateFlow()

    private fun read() = Settings(
        driftCompensation = prefs.getBoolean("drift", false),
        airTempC = prefs.getFloat("temp", 15f).toDouble(),
        showMapTiles = prefs.getBoolean("tiles", true),
        autoLoopClosure = prefs.getBoolean("loop", true),
        defaultExaggeration = prefs.getFloat("exag", 5f),
        userName = prefs.getString("user", "") ?: "",
    )

    fun update(transform: (Settings) -> Settings) {
        val s = transform(_state.value)
        prefs.edit()
            .putBoolean("drift", s.driftCompensation)
            .putFloat("temp", s.airTempC.toFloat())
            .putBoolean("tiles", s.showMapTiles)
            .putBoolean("loop", s.autoLoopClosure)
            .putFloat("exag", s.defaultExaggeration)
            .putString("user", s.userName)
            .apply()
        _state.value = s
    }
}
