package com.geocota3d.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Fuente que produjo la altura relativa de un track. */
enum class AltitudeSource { BAROMETER, GPS, DEM, IMPORTED }

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long? = null,
    @ColumnInfo(name = "distance_m") val distanceM: Double = 0.0,
    @ColumnInfo(name = "min_rel_alt_m") val minRelAltM: Double = 0.0,
    @ColumnInfo(name = "max_rel_alt_m") val maxRelAltM: Double = 0.0,
    @ColumnInfo(name = "sample_count") val sampleCount: Int = 0,
    @ColumnInfo(name = "altitude_source") val altitudeSource: AltitudeSource,
    /** Presión de referencia (promedio de calibración) en hPa, si hubo barómetro. */
    @ColumnInfo(name = "base_pressure_hpa") val basePressureHpa: Double? = null,
    @ColumnInfo(name = "ref_lat") val refLat: Double? = null,
    @ColumnInfo(name = "ref_lon") val refLon: Double? = null,
    /** Corrección de cierre de bucle aplicada (m que se repartieron). */
    @ColumnInfo(name = "loop_closure_m") val loopClosureM: Double? = null,
    @ColumnInfo(name = "finished") val finished: Boolean = false,
    /** Quién grabó el track (nombre configurado en Ajustes; viaja en GPX/GeoJSON). */
    @ColumnInfo(name = "author") val author: String? = null,
)

@Entity(
    tableName = "samples",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index(value = ["track_id", "seq"], unique = true)],
)
data class SampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "track_id") val trackId: Long,
    val seq: Int,
    val timestamp: Long,
    val lat: Double,
    val lon: Double,
    @ColumnInfo(name = "speed_mps") val speedMps: Float? = null,
    /** Altitud cruda del GNSS (elipsoidal WGS84 según Android). */
    @ColumnInfo(name = "altitude_raw_gps") val altitudeRawGps: Double? = null,
    @ColumnInfo(name = "vertical_accuracy_m") val verticalAccuracyM: Float? = null,
    @ColumnInfo(name = "horizontal_accuracy_m") val horizontalAccuracyM: Float? = null,
    @ColumnInfo(name = "pressure_hpa") val pressureHpa: Double? = null,
    /** Altura relativa filtrada respecto del punto 0 (m). */
    @ColumnInfo(name = "altitude_rel_m") val altitudeRelM: Double,
    /** Altura relativa sin filtrar (para diagnóstico y re-procesado). */
    @ColumnInfo(name = "altitude_rel_raw_m") val altitudeRelRawM: Double,
    @ColumnInfo(name = "distance_m") val distanceM: Double,
    @ColumnInfo(name = "dem_altitude_m") val demAltitudeM: Double? = null,
)
