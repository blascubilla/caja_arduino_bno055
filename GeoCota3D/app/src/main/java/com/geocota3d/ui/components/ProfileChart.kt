package com.geocota3d.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geocota3d.geo.ColorRamp
import com.geocota3d.ui.Fmt
import com.geocota3d.ui.theme.Palette
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/** Serie del perfil: distancia (m) y altura relativa (m). NaN en h corta la línea. */
class ProfileSeries(
    val d: List<Double>,
    val h: List<Double>,
    val primary: Boolean = true,
    val color: Color = Color.White,
)

/**
 * Perfil altimétrico 2D (distancia vs. altura relativa) con relleno coloreado por cota,
 * marcas de mínimo/máximo, nivel de agua simulado y cursor sincronizado con el visor 3D.
 */
@Composable
fun ProfileChart(
    series: List<ProfileSeries>,
    scaleMin: Double,
    scaleMax: Double,
    selectedIndex: Int?,
    waterLevel: Double?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val primary = series.firstOrNull { it.primary }
    val pad = paddedRange(scaleMin, scaleMax)

    Canvas(
        modifier
            .pointerInput(primary) {
                detectTapGestures { pos ->
                    primary?.let { indexAt(it, pos.x, LEFT_PAD.toPx(), size.width.toFloat())?.let(onSelect) }
                }
            }
            .pointerInput(primary) {
                detectHorizontalDragGestures { change, _ ->
                    primary?.let { indexAt(it, change.position.x, LEFT_PAD.toPx(), size.width.toFloat())?.let(onSelect) }
                }
            }
    ) {
        if (primary == null || primary.d.size < 2) {
            drawText(measurer, "El perfil aparece con 2 o más puntos", Offset(16f, size.height / 2 - 10f),
                TextStyle(color = Color(0xFF8B949E), fontSize = 12.sp))
            return@Canvas
        }
        val left = LEFT_PAD.toPx()
        val bottom = size.height - BOTTOM_PAD.toPx()
        val top = 6f
        val maxD = max(series.maxOf { it.d.lastOrNull() ?: 0.0 }, 1.0)
        val lo = pad.first
        val hi = pad.second
        fun x(d: Double) = (left + (d / maxD) * (size.width - left - 4f)).toFloat()
        fun y(h: Double) = (bottom - (h - lo) / (hi - lo) * (bottom - top)).toFloat()

        drawGrid(measurer, lo, hi, maxD, left, top, bottom, ::x, ::y)

        // Relleno coloreado por cota (decimado a ~1 segmento por píxel).
        val n = primary.d.size
        val step = max(1, n / max(1, (size.width - left).toInt()))
        var i = 0
        while (i < n - 1) {
            val j = minOf(i + step, n - 1)
            val hAvg = (primary.h[i] + primary.h[j]) / 2
            if (!hAvg.isNaN()) {
                val c = Color(ColorRamp.argb(hAvg, scaleMin, scaleMax))
                val p = Path().apply {
                    moveTo(x(primary.d[i]), bottom)
                    lineTo(x(primary.d[i]), y(primary.h[i]))
                    lineTo(x(primary.d[j]), y(primary.h[j]))
                    lineTo(x(primary.d[j]), bottom)
                    close()
                }
                drawPath(p, c.copy(alpha = 0.55f))
            }
            i = j
        }

        waterLevel?.let { w ->
            val wy = y(w).coerceIn(top, bottom)
            drawRect(Palette.water.copy(alpha = 0.22f), Offset(left, wy), androidx.compose.ui.geometry.Size(size.width - left, bottom - wy))
            drawLine(Palette.water, Offset(left, wy), Offset(size.width, wy), strokeWidth = 2f)
        }

        series.forEach { s -> drawSeries(s, ::x, ::y) }

        // Mínimo y máximo absolutos de la serie principal.
        val valid = primary.h.indices.filter { !primary.h[it].isNaN() }
        if (valid.isNotEmpty()) {
            val mi = valid.minBy { primary.h[it] }
            val ma = valid.maxBy { primary.h[it] }
            marker(measurer, x(primary.d[mi]), y(primary.h[mi]), Palette.low, "MÍN ${Fmt.height1(primary.h[mi])}", below = true)
            marker(measurer, x(primary.d[ma]), y(primary.h[ma]), Palette.high, "MÁX ${Fmt.height1(primary.h[ma])}", below = false)
        }

        selectedIndex?.takeIf { it in 0 until n }?.let { si ->
            val sx = x(primary.d[si])
            drawLine(Palette.highlight, Offset(sx, top), Offset(sx, bottom), strokeWidth = 2f)
            if (!primary.h[si].isNaN()) drawCircle(Palette.highlight, 6f, Offset(sx, y(primary.h[si])))
        }
    }
}

private fun paddedRange(min: Double, max: Double): Pair<Double, Double> {
    val range = max(max - min, 0.5)
    return (min - range * 0.08) to (max + range * 0.12)
}

private val LEFT_PAD = 44.dp
private val BOTTOM_PAD = 18.dp

private fun indexAt(s: ProfileSeries, px: Float, left: Float, width: Float): Int? {
    if (s.d.size < 2) return null
    val maxD = max(s.d.last(), 1.0)
    val d = ((px - left) / (width - left - 4f)).coerceIn(0f, 1f) * maxD
    var lo = 0
    var hi = s.d.lastIndex
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (s.d[mid] < d) lo = mid + 1 else hi = mid
    }
    if (lo > 0 && d - s.d[lo - 1] < s.d[lo] - d) lo--
    return lo
}

private fun DrawScope.drawGrid(
    measurer: TextMeasurer, lo: Double, hi: Double, maxD: Double,
    left: Float, top: Float, bottom: Float,
    x: (Double) -> Float, y: (Double) -> Float,
) {
    val gridColor = Color(0xFF30363D)
    val labelStyle = TextStyle(color = Color(0xFF8B949E), fontSize = 10.sp)
    val stepH = niceStep(hi - lo, 4)
    var h = ceil(lo / stepH) * stepH
    while (h <= hi) {
        val yy = y(h)
        drawLine(if (h == 0.0) Color(0xFF8B949E) else gridColor, Offset(left, yy), Offset(size.width, yy), 1f)
        val txt = String.format(Locale.US, if (stepH < 1) "%+.1f" else "%+.0f", h)
        drawText(measurer, txt, Offset(2f, yy - 14f), labelStyle)
        h += stepH
    }
    val stepD = niceStep(maxD, 4)
    var d = 0.0
    while (d <= maxD) {
        val xx = x(d)
        drawLine(gridColor, Offset(xx, top), Offset(xx, bottom), 1f)
        drawText(measurer, Fmt.distance(d), Offset(xx + 2f, bottom + 2f), labelStyle)
        d += stepD
    }
}

private fun DrawScope.drawSeries(s: ProfileSeries, x: (Double) -> Float, y: (Double) -> Float) {
    val path = Path()
    var penDown = false
    for (k in s.d.indices) {
        val h = s.h[k]
        if (h.isNaN()) { penDown = false; continue }
        if (!penDown) path.moveTo(x(s.d[k]), y(h)) else path.lineTo(x(s.d[k]), y(h))
        penDown = true
    }
    drawPath(
        path, s.color,
        style = Stroke(
            width = (if (s.primary) 2.dp else 1.5.dp).toPx(),
            pathEffect = if (s.primary) null else PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
        ),
    )
}

private fun DrawScope.marker(m: TextMeasurer, x: Float, y: Float, c: Color, label: String, below: Boolean) {
    drawCircle(c, 7f, Offset(x, y))
    drawCircle(Color.White, 7f, Offset(x, y), style = Stroke(2f))
    val layout = m.measure(label, TextStyle(color = c, fontSize = 10.sp))
    val tx = (x - layout.size.width / 2).coerceIn(0f, size.width - layout.size.width)
    val ty = if (below) y + 8f else y - layout.size.height - 8f
    drawText(layout, topLeft = Offset(tx, ty.coerceIn(0f, size.height - layout.size.height)))
}

private fun niceStep(range: Double, targetTicks: Int): Double {
    if (range <= 0) return 1.0
    val raw = range / targetTicks
    val mag = 10.0.pow(floor(log10(raw)))
    val norm = raw / mag
    val nice = when {
        norm < 1.5 -> 1.0
        norm < 3.5 -> 2.0
        norm < 7.5 -> 5.0
        else -> 10.0
    }
    return nice * mag
}
