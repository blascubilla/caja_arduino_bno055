package com.geocota3d.ui.viewer

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import com.geocota3d.GeoCotaApp
import com.geocota3d.map.TileMath
import com.geocota3d.map.TileProvider
import java.io.ByteArrayInputStream
import java.util.Locale

/** Controla el visor Three.js que corre dentro del WebView. */
class ViewerController {
    internal var webView: WebView? = null
    var ready by mutableStateOf(false)
        internal set
    var lastError by mutableStateOf<String?>(null)
        internal set

    private fun call(js: String) {
        if (ready) webView?.evaluateJavascript(js, null)
    }

    fun load(payloadJson: String) = call("GeoCota.load($payloadJson)")
    fun setExaggeration(v: Float) = call(String.format(Locale.US, "GeoCota.setExaggeration(%.2f)", v))
    fun setView(mode: ViewMode) = call("GeoCota.setView('${mode.js}')")
    fun highlight(track: Int, index: Int) = call("GeoCota.highlight($track,$index)")
    fun clearHighlight() = call("GeoCota.clearHighlight()")
    fun setMapVisible(b: Boolean) = call("GeoCota.setMapVisible($b)")
    fun setWaterLevel(h: Double?) =
        call(if (h == null) "GeoCota.setWaterLevel(null)" else String.format(Locale.US, "GeoCota.setWaterLevel(%.3f)", h))
}

enum class ViewMode(val js: String, val label: String) {
    ORBIT("orbit", "Orbital"),
    TOP("top", "Cenital"),
    SIDE("side", "Perfil"),
}

/** Puente JS → Kotlin. Los métodos llegan en un hilo del WebView: se re-postean al principal. */
class ViewerBridge(
    private val onReady: () -> Unit,
    private val onPoint: (Int, Int) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onReady() { main.post(onReady) }

    @JavascriptInterface
    fun onPointSelected(track: Int, index: Int) { main.post { onPoint(track, index) } }

    @JavascriptInterface
    fun onJsError(msg: String) {
        Log.w("GeoCotaViewer", msg)
        main.post { onError(msg) }
    }
}

/** Responde una tesela desde el TileProvider (corre en un hilo de red del WebView). */
private fun tileResponse(tiles: TileProvider, path: String): WebResourceResponse {
    val zxy = TileMath.parsePath(path)
    val bytes = zxy?.let { (z, x, y) -> runCatching { tiles.tile(z, x, y) }.getOrNull() }
    return if (bytes != null) {
        WebResourceResponse(
            TileMath.mimeOf(bytes), null, 200, "OK",
            mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "max-age=86400"),
            ByteArrayInputStream(bytes),
        )
    } else {
        WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }
}

/** Tesela de carta náutica dibujada con Mapsforge a partir de los .map importados. */
private fun chartResponse(app: GeoCotaApp, path: String): WebResourceResponse {
    val bytes = TileMath.parsePath(path)?.let { (z, x, y) ->
        runCatching { app.chartRenderer.tile(z, x, y) }.getOrNull()
    }
    return if (bytes != null) {
        WebResourceResponse("image/png", null, 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(bytes))
    } else {
        WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }
}

/**
 * Visor 3D. Los archivos de assets/viewer se sirven vía WebViewAssetLoader con un origen
 * https virtual (appassets.androidplatform.net): así funcionan los módulos ES de Three.js
 * (que file:// bloquea) y las teselas de mapa con CORS, sin servidor y sin internet
 * para el visor en sí.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Viewer3D(
    controller: ViewerController,
    onPointSelected: (track: Int, index: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val onPoint by rememberUpdatedState(onPointSelected)
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val tiles = (ctx.applicationContext as GeoCotaApp).tiles
            val loader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
                .addPathHandler("/tiles/") { path -> tileResponse(tiles, path) }
                .addPathHandler("/charts/") { path -> chartResponse(ctx.applicationContext as GeoCotaApp, path) }
                .build()
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(0xFF0D1117.toInt())
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mediaPlaybackRequiresUserGesture = true
                webViewClient = object : WebViewClientCompat() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                        loader.shouldInterceptRequest(request.url)

                    // Mantener cualquier navegación dentro del visor desactivada.
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
                }
                addJavascriptInterface(
                    ViewerBridge(
                        onReady = { controller.ready = true },
                        onPoint = { t, i -> onPoint(t, i) },
                        onError = { controller.lastError = it },
                    ),
                    "Android",
                )
                controller.ready = false
                controller.webView = this
                loadUrl("https://appassets.androidplatform.net/assets/viewer/index.html")
            }
        },
        onRelease = { wv ->
            if (controller.webView === wv) {
                controller.webView = null
                controller.ready = false
            }
            wv.removeJavascriptInterface("Android")
            wv.destroy()
        },
    )
}
