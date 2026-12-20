package com.geocota3d.data

import com.geocota3d.altitude.PostProcessing
import kotlinx.coroutines.flow.Flow

class TrackRepository(private val dao: TrackDao) {

    fun observeTracks(): Flow<List<TrackEntity>> = dao.observeTracks()
    fun observeTrack(id: Long): Flow<TrackEntity?> = dao.observeTrack(id)
    fun observeSamples(id: Long): Flow<List<SampleEntity>> = dao.observeSamples(id)

    suspend fun getTrack(id: Long) = dao.getTrack(id)
    suspend fun getSamples(id: Long) = dao.getSamples(id)

    suspend fun createTrack(
        name: String,
        startedAt: Long,
        source: AltitudeSource,
        basePressureHpa: Double?,
        author: String?,
    ): Long =
        dao.insertTrack(
            TrackEntity(
                name = name,
                startedAt = startedAt,
                altitudeSource = source,
                basePressureHpa = basePressureHpa,
                author = author,
            )
        )

    suspend fun findSame(startedAt: Long, sampleCount: Int) = dao.findSame(startedAt, sampleCount)

    suspend fun appendSample(sample: SampleEntity) {
        dao.insertSample(sample)
    }

    suspend fun shiftZero(trackId: Long, shift: Double, refLat: Double?, refLon: Double?) {
        dao.shiftAltitudes(trackId, shift)
        dao.getTrack(trackId)?.let { dao.updateTrack(it.copy(refLat = refLat, refLon = refLon)) }
    }

    suspend fun setReference(trackId: Long, lat: Double, lon: Double) {
        dao.getTrack(trackId)?.let { dao.updateTrack(it.copy(refLat = lat, refLon = lon)) }
    }

    /** Cierra el track: calcula estadísticas y lo marca como terminado. */
    suspend fun finalizeTrack(trackId: Long, endedAt: Long) {
        val track = dao.getTrack(trackId) ?: return
        val samples = dao.getSamples(trackId)
        if (samples.isEmpty()) {
            dao.deleteTrack(trackId)
            return
        }
        val st = PostProcessing.stats(samples)
        dao.updateTrack(
            track.copy(
                endedAt = endedAt,
                distanceM = st.distanceM,
                minRelAltM = st.minRelM,
                maxRelAltM = st.maxRelM,
                sampleCount = samples.size,
                finished = true,
            )
        )
    }

    /** Aplica cierre de bucle. Devuelve el error repartido (m). */
    suspend fun applyLoopClosure(trackId: Long): Double {
        val track = dao.getTrack(trackId) ?: return 0.0
        val (corrected, error) = PostProcessing.applyLoopClosure(dao.getSamples(trackId))
        dao.updateSamples(corrected)
        val st = PostProcessing.stats(corrected)
        dao.updateTrack(
            track.copy(
                minRelAltM = st.minRelM,
                maxRelAltM = st.maxRelM,
                loopClosureM = (track.loopClosureM ?: 0.0) + error,
            )
        )
        return error
    }

    /**
     * Sustituye la altura relativa por la del DEM (sólo cuando no hubo barómetro).
     * [demHeights] debe tener el mismo largo que las muestras.
     */
    suspend fun applyDem(trackId: Long, demHeights: List<Double>, replaceRelative: Boolean) {
        val track = dao.getTrack(trackId) ?: return
        val samples = dao.getSamples(trackId)
        if (samples.size != demHeights.size || samples.isEmpty()) return
        val updated = if (replaceRelative) {
            val times = samples.map { (it.timestamp - samples.first().timestamp) / 1000.0 }
            val rel = demHeights.map { it - demHeights.first() }
            val smooth = PostProcessing.smoothOffline(times, rel, 2.0)
            samples.mapIndexed { i, s ->
                s.copy(demAltitudeM = demHeights[i], altitudeRelM = smooth[i], altitudeRelRawM = rel[i])
            }
        } else {
            samples.mapIndexed { i, s -> s.copy(demAltitudeM = demHeights[i]) }
        }
        dao.updateSamples(updated)
        val st = PostProcessing.stats(updated)
        dao.updateTrack(
            track.copy(
                minRelAltM = st.minRelM,
                maxRelAltM = st.maxRelM,
                altitudeSource = if (replaceRelative) AltitudeSource.DEM else track.altitudeSource,
            )
        )
    }

    /** Cierra tracks que quedaron abiertos si el proceso murió durante una grabación. */
    suspend fun recoverUnfinished() {
        dao.unfinishedTrackIds().forEach { id ->
            val last = dao.getSamples(id).lastOrNull()
            finalizeTrack(id, last?.timestamp ?: System.currentTimeMillis())
        }
    }

    suspend fun rename(trackId: Long, name: String) {
        dao.getTrack(trackId)?.let { dao.updateTrack(it.copy(name = name)) }
    }

    suspend fun delete(trackId: Long) = dao.deleteTrack(trackId)

    /** Inserta un track importado (GPX / GeoJSON) con sus muestras. */
    suspend fun importTrack(track: TrackEntity, samples: List<SampleEntity>): Long {
        val st = PostProcessing.stats(samples)
        return dao.insertTrackWithSamples(
            track.copy(
                distanceM = st.distanceM,
                minRelAltM = st.minRelM,
                maxRelAltM = st.maxRelM,
                sampleCount = samples.size,
                finished = true,
            ),
            samples.mapIndexed { i, s -> s.copy(seq = i) },
        )
    }
}
