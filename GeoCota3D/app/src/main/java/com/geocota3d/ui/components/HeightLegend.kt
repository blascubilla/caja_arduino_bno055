package com.geocota3d.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.geocota3d.geo.ColorRamp
import com.geocota3d.ui.Fmt

@Composable
fun HeightLegend(
    min: Double,
    max: Double,
    modifier: Modifier = Modifier,
    lowLabel: String = "bajo (riesgo de agua)",
    highLabel: String = "alto (seguro)",
) {
    val stops = ColorRamp.argbStops.map { (t, c) -> t to Color(c) }.toTypedArray()
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Brush.horizontalGradient(colorStops = stops))
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${Fmt.height1(min)} · $lowLabel", style = MaterialTheme.typography.labelSmall)
            Text("$highLabel · ${Fmt.height1(max)}", style = MaterialTheme.typography.labelSmall)
        }
    }
}
