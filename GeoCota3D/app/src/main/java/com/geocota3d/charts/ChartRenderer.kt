package com.geocota3d.charts

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import androidx.annotation.WorkerThread
import org.mapsforge.core.model.Tile
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.rendertheme.AssetsRenderTheme
import org.mapsforge.map.datastore.MapDataStore
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.layer.labels.MapDataStoreLabelStore
import org.mapsforge.map.layer.renderer.DatabaseRenderer
import org.mapsforge.map.layer.renderer.RendererJob
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import java.io.ByteArrayOutputStream

/**
 * Dibuja teselas XYZ de 256 px a partir de las cartas Mapsforge instaladas, con el estilo
 * náutico de assets/charts/nautical.xml. El visor 3D las pide como /charts/{z}/{x}/{y}.png.
 *
 * world.map sólo se usa para zoom ≤ 7: a más zoom su costa gruesa taparía las cartas.
 */
class ChartRenderer(private val context: Context, private val store: ChartStore) {

    private class Engine(
        val version: Int,
        val dataStore: MapDataStore,
        val renderer: DatabaseRenderer,
        val theme: RenderThemeFuture,
        val display: DisplayModel,
        val files: List<MapFile>,
    )

    private val lock = Any()
    private var low: Engine? = null
    private var high: Engine? = null
    private val cache = LruCache<String, ByteArray>(8 * 1024 * 1024).also { }
    private var cacheVersion = -1

    init {
        AndroidGraphicFactory.createInstance(context.applicationContext as android.app.Application)
        // Grosor de líneas y textos pensado para teselas de 256 px vistas en el visor.
        DisplayModel.setDeviceScaleFactor(1.6f)
    }

    @WorkerThread
    fun tile(z: Int, x: Int, y: Int): ByteArray? = synchronized(lock) {
        if (!store.hasCharts) return null
        if (cacheVersion != store.version) {
            cache.evictAll()
            cacheVersion = store.version
        }
        val key = "$z/$x/$y"
        cache.get(key)?.let { return it }
        val engine = engineFor(z) ?: return null
        val t = Tile(x, y, z.toByte(), 256)
        val job = RendererJob(t, engine.dataStore, engine.theme, engine.display, 1f, false, false)
        val tb = runCatching { engine.renderer.executeJob(job) }
            .onFailure { Log.w("ChartRenderer", "Error dibujando $key", it) }.getOrNull() ?: return null
        try {
            val bmp = AndroidGraphicFactory.getBitmap(tb)
            val bytes = ByteArrayOutputStream().use { bos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
                bos.toByteArray()
            }
            cache.put(key, bytes)
            return bytes
        } finally {
            tb.decrementRefCount()
        }
    }

    private fun engineFor(z: Int): Engine? {
        val lowZoom = z <= 7
        val current = if (lowZoom) low else high
        if (current != null && current.version == store.version) return current
        current?.let { close(it) }
        val charts = store.charts.value.filter {
            if (lowZoom) it.kind == ChartKind.WORLD || it.kind == ChartKind.CHART
            else it.kind != ChartKind.WORLD
        }
        if (charts.isEmpty()) return null
        val files = charts.mapNotNull { c -> runCatching { MapFile(c.file) }.getOrNull() }
        val multi = MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL)
        files.forEach { multi.addMapDataStore(it, false, false) }
        val display = DisplayModel().apply { setFixedTileSize(256) }
        val theme = RenderThemeFuture(
            AndroidGraphicFactory.INSTANCE,
            AssetsRenderTheme(context.assets, "charts/", "nautical.xml"),
            display,
        )
        theme.run() // carga el estilo en este hilo
        val labels = MapDataStoreLabelStore(multi, theme, 1f, display, AndroidGraphicFactory.INSTANCE)
        val renderer = DatabaseRenderer(multi, AndroidGraphicFactory.INSTANCE, null, labels, true, false, null)
        return Engine(store.version, multi, renderer, theme, display, files).also {
            if (lowZoom) low = it else high = it
        }
    }

    private fun close(e: Engine) {
        runCatching { e.dataStore.close() }
        runCatching { e.theme.decrementRefCount() }
    }
}
