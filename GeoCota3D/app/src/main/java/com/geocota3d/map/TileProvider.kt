package com.geocota3d.map

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import androidx.annotation.WorkerThread
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Mapa offline importado (.mbtiles). */
data class OfflineMap(
    val file: File,
    val name: String,
    val format: String,
    val minZoom: Int?,
    val maxZoom: Int?,
    val bounds: String?,
    val sizeBytes: Long,
    /** "tms" (estándar MBTiles) o "xyz" (algunas herramientas lo escriben así). */
    val scheme: String = "tms",
)

/** Evento de diagnóstico: de dónde salió (o no) cada tesela pedida por el visor. */
data class TileEvent(
    val z: Int, val x: Int, val y: Int,
    val lat: Double, val lon: Double,
    val source: String,
    val bytes: Int,
    val detail: String? = null,
)

private class OpenMap(val db: SQLiteDatabase, val xyz: Boolean, val bounds: DoubleArray?, val name: String)

/**
 * Proveedor de teselas para el visor 3D. El WebView pide `…/tiles/{z}/{x}/{y}.png` y esta
 * clase responde, en orden:
 *  1. Mapas offline importados (.mbtiles), p. ej. una zona de Paraguay.
 *  2. Caché local de teselas ya vistas (sirve sin conexión).
 *  3. Descarga de tile.openstreetmap.org (si hay internet) y se guarda en la caché.
 *  4. Si falta la tesela en el zoom pedido, se recorta y amplía una de menor zoom (overzoom).
 *
 * Política de OSM: no se hace descarga masiva/precarga; sólo se guardan las teselas que el
 * usuario efectivamente mira, con User-Agent identificable, y se renuevan cada [MAX_AGE_MS].
 */
class TileProvider(context: Context) {
    private val mapsDir = File(context.filesDir, "maps").apply { mkdirs() }
    private val cacheDir = File(context.filesDir, "tile-cache").apply { mkdirs() }
    private val dbs = LinkedHashMap<File, SQLiteDatabase>()
    private val openMaps = LinkedHashMap<File, OpenMap>()
    private val events = ArrayDeque<TileEvent>()

    /** Últimas teselas servidas (más reciente primero), para la pantalla de diagnóstico. */
    @Synchronized
    fun recentEvents(): List<TileEvent> = events.toList().asReversed()

    /** Bytes de la última tesela servida con éxito (vista previa en el diagnóstico). */
    @Volatile var lastTileBytes: ByteArray? = null
        private set

    @Synchronized
    private fun log(e: TileEvent) {
        events.addLast(e)
        while (events.size > 40) events.removeFirst()
        Log.d("TileProvider", "${e.z}/${e.x}/${e.y} (${"%.5f".format(java.util.Locale.US, e.lat)}, ${"%.5f".format(java.util.Locale.US, e.lon)}) ← ${e.source} ${e.bytes} B ${e.detail ?: ""}")
    }
    @Volatile private var lastNetworkFailMs = 0L

    // ------------------------------------------------------------ mapas importados

    @Synchronized
    fun listMaps(): List<OfflineMap> = mapsDir.listFiles { f -> f.extension.equals("mbtiles", true) }
        .orEmpty().sortedBy { it.name }.mapNotNull { f ->
            runCatching {
                val meta = HashMap<String, String>()
                db(f)?.rawQuery("SELECT name, value FROM metadata", null)?.use { c ->
                    while (c.moveToNext()) meta[c.getString(0)] = c.getString(1) ?: ""
                }
                OfflineMap(
                    file = f,
                    name = meta["name"]?.takeIf { it.isNotBlank() } ?: f.nameWithoutExtension,
                    format = meta["format"] ?: "png",
                    minZoom = meta["minzoom"]?.toIntOrNull(),
                    maxZoom = meta["maxzoom"]?.toIntOrNull(),
                    bounds = meta["bounds"],
                    sizeBytes = f.length(),
                    scheme = meta["scheme"]?.lowercase()?.takeIf { it == "xyz" } ?: "tms",
                )
            }.getOrNull()
        }

    /** Copia un .mbtiles elegido por el usuario y valida que tenga la tabla de teselas. */
    @WorkerThread
    fun importMbtiles(context: Context, uri: Uri, displayName: String): OfflineMap {
        val safe = displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]+"), "_").ifBlank { "mapa" }
        val dest = File(mapsDir, "$safe.mbtiles")
        val tmp = File(mapsDir, "$safe.mbtiles.part")
        context.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { input.copyTo(it, 1 shl 16) }
        } ?: error("No se pudo leer el archivo")
        val ok = runCatching {
            SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
                d.rawQuery("SELECT 1 FROM tiles LIMIT 1", null).use { it.moveToFirst() }
            }
        }.getOrDefault(false)
        if (!ok) {
            tmp.delete()
            error("No es un MBTiles válido (falta la tabla 'tiles' o está vacía)")
        }
        synchronized(this) {
            openMaps.remove(dest)
            dbs.remove(dest)?.close()
            dest.delete()
            tmp.renameTo(dest)
        }
        return listMaps().first { it.file == dest }
    }

    @Synchronized
    fun deleteMap(map: OfflineMap) {
        openMaps.remove(map.file)
        dbs.remove(map.file)?.close()
        map.file.delete()
    }

    // ------------------------------------------------------------ caché

    fun cacheSizeBytes(): Long = cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearCache() {
        cacheDir.deleteRecursively()
        cacheDir.mkdirs()
    }

    /** Recorta la caché borrando primero las teselas menos usadas recientemente. */
    @WorkerThread
    fun trimCache(maxBytes: Long = MAX_CACHE_BYTES) {
        val files = cacheDir.walkTopDown().filter { it.isFile }.toMutableList()
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        files.sortBy { it.lastModified() }
        for (f in files) {
            if (total <= maxBytes * 0.8) break
            total -= f.length()
            f.delete()
        }
    }

    // ------------------------------------------------------------ servir teselas

    /** Devuelve los bytes de la tesela XYZ o null. Se llama desde el hilo de red del WebView. */
    @WorkerThread
    fun tile(z: Int, x: Int, y: Int): ByteArray? {
        val (lat, lon) = TileMath.tileCenter(z, x, y)
        exact(z, x, y, allowNetwork = true)?.let { (bytes, src) ->
            log(TileEvent(z, x, y, lat, lon, src, bytes.size))
            lastTileBytes = bytes
            return bytes
        }
        // Overzoom: ampliar una tesela de menor zoom ya disponible (offline o en caché).
        for (k in 1..MAX_OVERZOOM) {
            if (z - k < 0) break
            val a = TileMath.ancestor(z, x, y, k)
            val (parent, src) = exact(a.z, a.x, a.y, allowNetwork = false) ?: continue
            val out = crop(parent, a) ?: continue
            log(TileEvent(z, x, y, lat, lon, "ampliada desde z${a.z} ($src)", out.size))
            lastTileBytes = out
            return out
        }
        log(TileEvent(z, x, y, lat, lon, "FALTA", 0, lastError))
        return null
    }

    @Volatile private var lastError: String? = null

    private fun exact(z: Int, x: Int, y: Int, allowNetwork: Boolean): Pair<ByteArray, String>? {
        fromMbtiles(z, x, y)?.let { return it }
        val f = File(cacheDir, "$z/$x/$y.tile")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < MAX_AGE_MS
        if (fresh) return (f.readBytes() to "caché").also { f.setLastModified(System.currentTimeMillis()) }
        if (allowNetwork) download(z, x, y)?.let { bytes ->
            runCatching {
                f.parentFile?.mkdirs()
                f.writeBytes(bytes)
                if (++writes % 200 == 0) trimCache()
            }
            return bytes to "OpenStreetMap"
        }
        // Sin red: usar la copia vieja si existe.
        return if (f.exists()) f.readBytes() to "caché (vieja)" else null
    }

    @Volatile private var writes = 0

    @Synchronized
    private fun fromMbtiles(z: Int, x: Int, y: Int): Pair<ByteArray, String>? {
        for (f in mapsDir.listFiles { file -> file.extension.equals("mbtiles", true) }.orEmpty()) {
            val m = openMap(f) ?: continue
            // Sólo usar el mapa dentro de su zona declarada (evita teselas de otro lugar).
            if (m.bounds != null && !TileMath.tileIntersects(z, x, y, m.bounds)) continue
            val row = if (m.xyz) y else TileMath.xyzToTmsRow(z, y)
            m.db.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=? LIMIT 1",
                arrayOf(z.toString(), x.toString(), row.toString()),
            ).use { c -> if (c.moveToFirst()) return c.getBlob(0) to "mapa ${m.name}" }
        }
        return null
    }

    private fun openMap(f: File): OpenMap? = openMaps[f] ?: run {
        val d = db(f) ?: return null
        val meta = HashMap<String, String>()
        runCatching {
            d.rawQuery("SELECT name, value FROM metadata", null).use { c ->
                while (c.moveToNext()) meta[c.getString(0)] = c.getString(1) ?: ""
            }
        }
        val bounds = meta["bounds"]?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() }
            ?.takeIf { it.size == 4 }?.toDoubleArray()
        OpenMap(d, meta["scheme"].equals("xyz", true), bounds, meta["name"] ?: f.nameWithoutExtension)
            .also { openMaps[f] = it }
    }

    private fun db(f: File): SQLiteDatabase? = dbs[f] ?: runCatching {
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).also { dbs[f] = it }
    }.getOrNull()

    private fun download(z: Int, x: Int, y: Int): ByteArray? {
        // Tras un fallo de red, no reintentar cada tesela durante 30 s (modo offline rápido).
        if (System.currentTimeMillis() - lastNetworkFailMs < 30_000) return null
        return try {
            val c = URL(String.format(java.util.Locale.US, OSM_URL, z, x, y)).openConnection() as HttpURLConnection
            c.connectTimeout = 6000
            c.readTimeout = 10000
            c.setRequestProperty("User-Agent", USER_AGENT)
            try {
                val code = c.responseCode
                if (code != 200) {
                    lastError = "OSM respondió HTTP $code"
                    null
                } else c.inputStream.use { it.readBytes() }.also { lastError = null }
            } finally {
                c.disconnect()
            }
        } catch (e: java.io.IOException) {
            lastNetworkFailMs = System.currentTimeMillis()
            lastError = "Sin conexión: ${e.javaClass.simpleName}"
            Log.i("TileProvider", "Sin red para teselas: ${e.message}")
            null
        }
    }

    private fun crop(parent: ByteArray, a: TileMath.Ancestor): ByteArray? {
        val bmp = BitmapFactory.decodeByteArray(parent, 0, parent.size) ?: return null
        val w = bmp.width
        val src = Rect(
            (a.left * w).toInt(), (a.top * w).toInt(),
            ((a.left + a.size) * w).toInt().coerceAtLeast((a.left * w).toInt() + 1),
            ((a.top + a.size) * w).toInt().coerceAtLeast((a.top * w).toInt() + 1),
        )
        val out = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(out).drawBitmap(bmp, src, Rect(0, 0, 256, 256), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        bmp.recycle()
        return ByteArrayOutputStream().use { bos ->
            out.compress(Bitmap.CompressFormat.PNG, 100, bos)
            out.recycle()
            bos.toByteArray()
        }
    }

    companion object {
        private const val OSM_URL = "https://tile.openstreetmap.org/%d/%d/%d.png"
        private const val USER_AGENT = "GeoCota3D/1.0 (Android; personal flood-mapping app)"
        private const val MAX_AGE_MS = 7L * 24 * 3600 * 1000
        private const val MAX_OVERZOOM = 5
        const val MAX_CACHE_BYTES = 200L * 1024 * 1024
    }
}
