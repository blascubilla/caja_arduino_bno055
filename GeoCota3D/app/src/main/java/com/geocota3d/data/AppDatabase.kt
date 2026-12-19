package com.geocota3d.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class Converters {
    @TypeConverter
    fun fromSource(s: AltitudeSource): String = s.name

    @TypeConverter
    fun toSource(s: String): AltitudeSource = AltitudeSource.valueOf(s)
}

@Database(entities = [TrackEntity::class, SampleEntity::class], version = 1, exportSchema = true)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "geocota.db")
                .build()
    }
}
