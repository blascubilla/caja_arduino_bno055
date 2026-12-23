package com.geocota3d.charts

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.WorkerThread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Cartas Mapsforge (.map) instaladas por el usuario. Se importan sueltas o dentro de un .zip
 * (p. ej. el paquete iTrip: cartas por río + sondeos + balizamiento + world.map).
 */
class ChartStore(context: Context) {
    private val dir = File(context.filesDir, "charts").apply { mkdirs() }
    private val _charts = MutableStateFlow(scan())
    val charts: StateFlow<List<ChartInfo>> = _charts.asStateFlow()

    /** Cambia cada vez que se agregan o borran cartas (para invalidar el dibujante). */
    @Volatile var version = 0
        private set

    private fun scan(): List<ChartInfo> =
        dir.listFiles { f -> f.extension.equals("map", true) }.orEmpty()
            .mapNotNull { MapsforgeHeader.read(it) }
            .sortedWith(compareBy({ it.kind.ordinal }, { it.name }))

    private fun refresh() {
        version++
        _charts.value = scan()
    }

    val soundingFiles: List<File> get() = charts.value.filter { it.kind == ChartKind.SOUNDINGS }.map { it.file }
    val hasCharts: Boolean get() = charts.value.any { it.kind != ChartKind.WORLD }

    /** Importa un .map o un .zip con .map adentro. Devuelve los nombres importados. */
    @WorkerThread
    fun import(context: Context, uri: Uri): List<String> {
        val name = displayName(context, uri) ?: "carta"
        val imported = ArrayList<String>()
        val input = context.contentResolver.openInputStream(uri) ?: error("No se pudo abrir $name")
        input.use { raw ->
            val bis = raw.buffered()
            bis.mark(4)
            val sig = ByteArray(4).also { bis.read(it) }
            bis.reset()
            val isZip = sig[0] == 'P'.code.toByte() && sig[1] == 'K'.code.toByte()
            if (isZip) {
                ZipInputStream(bis).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        // Sólo el nombre del archivo: evita rutas peligrosas ("../") dentro del zip.
                        val base = e.name.substringAfterLast('/').substringAfterLast('\\')
                        if (e.isDirectory || !base.endsWith(".map", true)) continue
                        if (install(safeName(base)) { out -> zip.copyTo(out, 1 shl 16) }) imported += base
                    }
                }
            } else {
                if (install(safeName(name.let { if (it.endsWith(".map", true)) it else "$it.map" })) { out ->
                        bis.copyTo(out, 1 shl 16)
                    }
                ) imported += name
            }
        }
        if (imported.isEmpty()) error("No se encontró ningún mapa Mapsforge (.map) válido en $name")
        refresh()
        return imported
    }

    private fun install(fileName: String, write: (java.io.OutputStream) -> Unit): Boolean {
        val tmp = File(dir, "$fileName.part")
        tmp.outputStream().use(write)
        if (!MapsforgeHeader.isMapsforge(tmp)) {
            tmp.delete()
            return false
        }
        val dest = File(dir, fileName)
        dest.delete()
        return tmp.renameTo(dest)
    }

    fun delete(chart: ChartInfo) {
        chart.file.delete()
        refresh()
    }

    private fun safeName(n: String) =
        n.replace(Regex("[^A-Za-z0-9_.-]+"), "_").trim('.', '_').ifEmpty { "carta.map" }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
