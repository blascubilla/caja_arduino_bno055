package com.geocota3d.io

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.geocota3d.data.TrackRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Comparte tracks como GPX (formato completo de GeoCota: altura relativa, presión,
 * autor…) usando el menú "Compartir" de Android: WhatsApp, Telegram, Gmail, Drive, etc.
 * Quien lo recibe toca el archivo › "Abrir con GeoCota 3D" y se importa solo.
 */
object TrackSharer {

    suspend fun share(context: Context, repo: TrackRepository, trackIds: List<Long>) {
        val uris = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "shared").apply {
                deleteRecursively()
                mkdirs()
            }
            trackIds.mapNotNull { id ->
                val t = repo.getTrack(id) ?: return@mapNotNull null
                val samples = repo.getSamples(id)
                val base = listOfNotNull(t.name, t.author).joinToString("_")
                    .replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').ifEmpty { "track$id" }
                val f = File(dir, "$base.gpx")
                f.outputStream().use { GpxExporter.write(t, samples, it) }
                FileProvider.getUriForFile(context, "${context.packageName}.files", f)
            }
        }
        if (uris.isEmpty()) return
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
        }
        intent.type = "application/gpx+xml"
        intent.putExtra(Intent.EXTRA_SUBJECT, "Tracks de GeoCota 3D")
        intent.putExtra(
            Intent.EXTRA_TEXT,
            "Recorrido(s) de GeoCota 3D. Abrí el archivo con GeoCota 3D para sumarlo a tu mapa de zona.",
        )
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Compartir tracks").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
