package com.geocota3d.io

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.geocota3d.data.TrackEntity
import com.geocota3d.data.TrackRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream

sealed interface ImportOutcome {
    val fileName: String
    data class Imported(override val fileName: String, val trackId: Long, val name: String, val author: String?, val points: Int) : ImportOutcome
    data class Duplicate(override val fileName: String, val existingId: Long, val name: String) : ImportOutcome
    data class Failed(override val fileName: String, val error: String) : ImportOutcome
}

/** Importa GPX/GeoJSON desde un Uri (selector de archivos, WhatsApp, Drive…). */
object TrackImporter {

    suspend fun import(context: Context, repo: TrackRepository, uri: Uri): List<ImportOutcome> = withContext(Dispatchers.IO) {
        val fileName = displayName(context, uri) ?: uri.lastPathSegment ?: "archivo"
        runCatching {
            val base = fileName.substringBeforeLast('.')
            val tracks = context.contentResolver.openInputStream(uri)?.use { raw ->
                val input = BufferedInputStream(raw, 1 shl 16)
                input.mark(64)
                val head = ByteArray(64)
                val n = input.read(head)
                input.reset()
                val text = String(head, 0, maxOf(n, 0), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
                if (text.startsWith("{")) listOf(GeoJsonImporter.read(input, base)) else GpxImporter.readAll(input, base)
            } ?: error("No se pudo abrir el archivo")
            tracks.map { imported -> save(repo, fileName, imported) }
        }.getOrElse { listOf(ImportOutcome.Failed(fileName, it.message ?: it.javaClass.simpleName)) }
    }

    private suspend fun save(repo: TrackRepository, fileName: String, imported: ImportedTrack): ImportOutcome {
        repo.findSame(imported.startedAt, imported.samples.size)?.let {
            return ImportOutcome.Duplicate(fileName, it.id, it.name)
        }
        val id = repo.importTrack(
            TrackEntity(
                name = imported.name,
                startedAt = imported.startedAt,
                endedAt = imported.samples.last().timestamp,
                altitudeSource = imported.source,
                basePressureHpa = imported.basePressureHpa,
                refLat = imported.samples.first().lat,
                refLon = imported.samples.first().lon,
                author = imported.author,
            ),
            imported.samples,
        )
        return ImportOutcome.Imported(fileName, id, imported.name, imported.author, imported.samples.size)
    }

    suspend fun importAll(context: Context, repo: TrackRepository, uris: List<Uri>): List<ImportOutcome> =
        uris.flatMap { import(context, repo, it) }

    fun summary(results: List<ImportOutcome>): String {
        val ok = results.filterIsInstance<ImportOutcome.Imported>()
        val dup = results.count { it is ImportOutcome.Duplicate }
        val bad = results.filterIsInstance<ImportOutcome.Failed>()
        return buildString {
            append("Importados: ${ok.size}")
            if (dup > 0) append(" · ya estaban: $dup")
            if (bad.isNotEmpty()) append(" · con error: ${bad.size}")
            ok.take(15).forEach { append("\n✔ ${it.name}${it.author?.let { a -> " (de $a)" } ?: ""} · ${it.points} pts") }
            if (ok.size > 15) append("\n… y ${ok.size - 15} más")
            bad.forEach { append("\n✘ ${it.fileName}: ${it.error}") }
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
