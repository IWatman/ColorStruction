package com.colorstruction.ui.scheme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.colorstruction.R
import com.colorstruction.color.*
import com.colorstruction.ui.picker.WheelGeometry
import com.colorstruction.ui.picker.WheelPoint

internal fun Color.ink() = if (luminance() > 0.179f) Color.Black else Color.White

private fun wheelColor(degrees: Double) = Color(hsvToRgb(Hsv(wheelToHsv(degrees), 1.0, 1.0)).toArgbInt())

private val spectrum = Brush.sweepGradient(List(121) { wheelColor(it * 3.0 + 90.0) })

private fun WheelPoint.offset() = Offset(x, y)

@Composable
internal fun HarmonyWheel(
    draft: SchemeDraft,
    base: Rgb,
    onChange: (SchemeDraft) -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latest by rememberUpdatedState(draft)
    val update by rememberUpdatedState(onChange)
    val description = stringResource(R.string.scheme_wheel)
    val baseColor = Color(base.toArgbInt())
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.fillMaxSize()
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val geometry = WheelGeometry(minOf(size.width, size.height).toFloat())
                        val distance = (down.position - Offset(geometry.centerX, geometry.centerY)).getDistance()
                        if (distance !in geometry.outerRadius * 0.52f..geometry.outerRadius) return@awaitEachGesture
                        val start = latest
                        val markers = start.offsets.map { geometry.hueMarker((start.hue + it).toFloat()).offset() }
                        val nearest = markers.indices.minBy { (markers[it] - down.position).getDistance() }
                        val grabbed = (markers[nearest] - down.position).getDistance() <= 22.dp.toPx()
                        val handle = if (grabbed) nearest else 0
                        fun degrees(position: Offset) = geometry.hueAt(WheelPoint(position.x, position.y)).toDouble()
                        // Keep the grab point under the finger without moving a handle on a tap.
                        val offset = if (grabbed) start.hue + start.offsets[handle] - degrees(down.position) else 0.0
                        fun adjust(position: Offset) {
                            update(start.moveHandle(handle, degrees(position) + offset))
                        }
                        down.consume()
                        if (!grabbed) adjust(down.position)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            adjust(change.position)
                            change.consume()
                        }
                    }
                },
        ) {
            val geometry = WheelGeometry(size.minDimension)
            val radius = geometry.outerRadius
            drawCircle(spectrum, radius)
            drawCircle(
                Brush.radialGradient(
                    0.52f to Color.White.copy(alpha = 0.60f),
                    0.94f to Color.Transparent,
                    radius = radius,
                ),
            )
            val points = draft.offsets.map { geometry.hueMarker((draft.hue + it).toFloat()).offset() }
            if (points.size > 1) {
                val ordered = draft.offsets.indices.sortedBy { draft.offsets[it].mod(360.0) }
                for (i in ordered.indices) {
                    val from = points[ordered[i]]
                    val to = points[ordered[(i + 1) % ordered.size]]
                    drawLine(Color.Black.copy(alpha = 0.32f), from, to, 3.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.9f), from, to, 1.5.dp.toPx())
                }
            }
            points.indices.reversed().forEach { index ->
                val r = if (index == 0) minOf(12.dp.toPx(), geometry.ringThickness / 2) else 9.dp.toPx()
                val point = points[index]
                drawCircle(Color.Black.copy(alpha = 0.65f), r, point)
                drawCircle(Color.White, r - 1.5.dp.toPx(), point)
                drawCircle(wheelColor(draft.hue + draft.offsets[index]), r - 4.dp.toPx(), point)
                if (index == 0) drawCircle(Color.Black, 2.5.dp.toPx(), point)
            }
            drawCircle(Color.White, radius * 0.52f, style = Stroke(2.dp.toPx()))
        }
        Column(
            modifier = Modifier.fillMaxSize(0.52f).clip(CircleShape).background(baseColor)
                .clickable(onClick = onEdit),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(base.toHex(), color = baseColor.ink(), style = MaterialTheme.typography.titleSmall)
            Icon(
                Icons.Default.Tune, stringResource(R.string.scheme_tune),
                Modifier.padding(top = 4.dp).size(20.dp), tint = baseColor.ink(),
            )
        }
    }
}
