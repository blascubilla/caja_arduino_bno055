package com.geocota3d.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Insert
    suspend fun insertTrack(track: TrackEntity): Long

    @Update
    suspend fun updateTrack(track: TrackEntity)

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteTrack(trackId: Long)

    @Query("SELECT * FROM tracks ORDER BY started_at DESC")
    fun observeTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    suspend fun getTrack(trackId: Long): TrackEntity?

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    fun observeTrack(trackId: Long): Flow<TrackEntity?>

    /** Para no importar dos veces el mismo track recibido por WhatsApp/Drive. */
    @Query("SELECT * FROM tracks WHERE started_at = :startedAt AND sample_count = :count LIMIT 1")
    suspend fun findSame(startedAt: Long, count: Int): TrackEntity?

    @Query("SELECT id FROM tracks WHERE finished = 0")
    suspend fun unfinishedTrackIds(): List<Long>

    @Insert
    suspend fun insertSample(sample: SampleEntity): Long

    @Insert
    suspend fun insertSamples(samples: List<SampleEntity>)

    @Update
    suspend fun updateSamples(samples: List<SampleEntity>)

    @Query("SELECT * FROM samples WHERE track_id = :trackId ORDER BY seq ASC")
    suspend fun getSamples(trackId: Long): List<SampleEntity>

    @Query("SELECT * FROM samples WHERE track_id = :trackId ORDER BY seq ASC")
    fun observeSamples(trackId: Long): Flow<List<SampleEntity>>

    /** Re-referencia el 0 m: resta [shift] a todas las alturas relativas del track. */
    @Query(
        "UPDATE samples SET altitude_rel_m = altitude_rel_m - :shift, " +
            "altitude_rel_raw_m = altitude_rel_raw_m - :shift WHERE track_id = :trackId"
    )
    suspend fun shiftAltitudes(trackId: Long, shift: Double)

    @Transaction
    suspend fun insertTrackWithSamples(track: TrackEntity, samples: List<SampleEntity>): Long {
        val id = insertTrack(track)
        insertSamples(samples.map { it.copy(id = 0, trackId = id) })
        return id
    }
}
