package com.geocota3d

import android.app.Application
import com.geocota3d.data.AppDatabase
import com.geocota3d.charts.ChartRenderer
import com.geocota3d.charts.ChartStore
import com.geocota3d.data.TrackRepository
import com.geocota3d.map.TileProvider
import com.geocota3d.recording.NotificationHelper
import com.geocota3d.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Contenedor de dependencias manual (sin framework de DI para mantener el build simple). */
class GeoCotaApp : Application() {
    lateinit var repository: TrackRepository
        private set
    lateinit var settings: AppSettings
        private set
    lateinit var tiles: TileProvider
        private set
    lateinit var charts: ChartStore
        private set

    /** Dibujante de cartas Mapsforge: se crea al primer uso (inicializa la librería gráfica). */
    val chartRenderer: ChartRenderer by lazy { ChartRenderer(this, charts) }

    /** Ámbito de la aplicación para trabajos que deben sobrevivir a una pantalla. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.build(this)
        repository = TrackRepository(db.trackDao())
        settings = AppSettings(this)
        tiles = TileProvider(this)
        charts = ChartStore(this)
        NotificationHelper.createChannel(this)
        // Al arrancar el proceso no hay grabación activa: cerrar lo que haya quedado abierto.
        appScope.launch { repository.recoverUnfinished() }
    }
}
