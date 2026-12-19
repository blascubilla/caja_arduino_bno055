package com.geocota3d.ui.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.geocota3d.ui.Fmt
import com.geocota3d.ui.theme.Palette
import java.util.Locale

/** Controles comunes del visor: vista, exageración vertical, mapa y nivel de agua simulado. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerControls(
    viewMode: ViewMode,
    onViewMode: (ViewMode) -> Unit,
    exaggeration: Float,
    onExaggeration: (Float) -> Unit,
    showMap: Boolean,
    onShowMap: (Boolean) -> Unit,
    waterOn: Boolean,
    onWaterOn: (Boolean) -> Unit,
    water: Double,
    onWater: (Double) -> Unit,
    waterRange: ClosedFloatingPointRange<Double>,
    waterInfo: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                ViewMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = viewMode == m,
                        onClick = { onViewMode(m) },
                        shape = SegmentedButtonDefaults.itemShape(i, ViewMode.entries.size),
                        icon = {},
                    ) { Text(m.label, style = MaterialTheme.typography.labelMedium) }
                }
            }
            Spacer(Modifier.width(8.dp))
            FilterChip(selected = showMap, onClick = { onShowMap(!showMap) }, label = { Text("Mapa") })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                String.format(Locale.US, "Exag. %2.0f×", exaggeration),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.width(72.dp),
            )
            Slider(
                value = exaggeration,
                onValueChange = { onExaggeration(Math.round(it).toFloat()) },
                valueRange = 1f..15f,
                steps = 13,
                modifier = Modifier.weight(1f),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = waterOn, onClick = { onWaterOn(!waterOn) }, label = { Text("Agua") })
            if (waterOn) {
                Text(Fmt.height1(water), style = MaterialTheme.typography.labelMedium, color = Palette.water)
                Slider(
                    value = water.toFloat(),
                    onValueChange = { onWater(it.toDouble()) },
                    valueRange = waterRange.start.toFloat()..waterRange.endInclusive.toFloat().coerceAtLeast(waterRange.start.toFloat() + 0.1f),
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(
                    "Simular un nivel de agua para ver qué tramos quedan cubiertos",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (waterOn && waterInfo != null) {
            Text(waterInfo, style = MaterialTheme.typography.bodySmall, color = Palette.water, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Distancia del recorrido por debajo de un nivel dado (m). */
fun distanceBelow(d: List<Double>, h: List<Double>, level: Double): Double {
    var acc = 0.0
    for (i in 1 until d.size) {
        val a = h[i - 1]
        val b = h[i]
        if (a.isNaN() || b.isNaN()) continue
        val seg = d[i] - d[i - 1]
        acc += when {
            a <= level && b <= level -> seg
            a > level && b > level -> 0.0
            else -> seg * (level - minOf(a, b)) / (kotlin.math.abs(b - a).takeIf { it > 1e-9 } ?: 1.0)
        }
    }
    return acc
}
