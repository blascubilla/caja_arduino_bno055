package com.geocota3d.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class Converters {
    @TypeConverter
    fun fromSource(s: AltitudeSource): String = s.name

    @TypeConverter
    fun toSource(s: String): AltitudeSource = AltitudeSource.valueOf(s)
}

@Database(entities = [TrackEntity::class, SampleEntity::class], version = 2, exportSchema = true)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "geocota.db")
                .addMigrations(MIGRATION_1_2)
                .build()

        /** v2: autor del track (para combinar recorridos de varias personas). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN author TEXT")
            }
        }
    }
}
