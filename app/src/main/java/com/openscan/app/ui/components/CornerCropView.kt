package com.openscan.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.openscan.app.domain.Corner
import com.openscan.app.domain.Quad
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Imagen con 4 esquinas arrastrables. Las esquinas son normalizadas (0..1) respecto a la imagen.
 * Rechaza movimientos que dejarían el cuadrilátero cruzado o degenerado.
 */
@Composable
fun CornerCropView(
    image: ImageBitmap,
    quad: Quad,
    onQuadChange: (Quad) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestQuad by rememberUpdatedState(quad)
    val latestChange by rememberUpdatedState(onQuadChange)
    val accent = MaterialTheme.colorScheme.tertiary
    val density = LocalDensity.current

    BoxWithConstraints(modifier) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val pad = with(density) { 28.dp.toPx() }
        val scale = min((boxW - 2 * pad) / image.width, (boxH - 2 * pad) / image.height)
            .coerceAtLeast(0.01f)
        val imgW = image.width * scale
        val imgH = image.height * scale
        val left = (boxW - imgW) / 2f
        val top = (boxH - imgH) / 2f

        var active by remember { mutableIntStateOf(-1) }
        var fingerPoint by remember { mutableStateOf(Offset.Zero) }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(left, top, imgW, imgH) {
                    val touchRadius = 48.dp.toPx()
                    detectDragGestures(
                        onDragStart = { start ->
                            var best = -1
                            var bestDistance = touchRadius
                            latestQuad.toList().forEachIndexed { i, c ->
                                val d = hypot(left + c.x * imgW - start.x, top + c.y * imgH - start.y)
                                if (d < bestDistance) {
                                    bestDistance = d
                                    best = i
                                }
                            }
                            active = best
                            if (best >= 0) {
                                val c = latestQuad.toList()[best]
                                fingerPoint = Offset(left + c.x * imgW, top + c.y * imgH)
                            }
                        },
                        onDragEnd = { active = -1 },
                        onDragCancel = { active = -1 },
                        onDrag = { change, drag ->
                            val i = active
                            if (i >= 0) {
                                change.consume()
                                fingerPoint += drag
                                val nx = ((fingerPoint.x - left) / imgW).coerceIn(0f, 1f)
                                val ny = ((fingerPoint.y - top) / imgH).coerceIn(0f, 1f)
                                val candidate = latestQuad.withCorner(i, Corner(nx, ny))
                                if (candidate.isValid()) latestChange(candidate)
                            }
                        }
                    )
                }
        ) {
            drawImage(
                image = image,
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(imgW.roundToInt(), imgH.roundToInt())
            )

            val pts = quad.toList().map { Offset(left + it.x * imgW, top + it.y * imgH) }

            // Oscurece lo que queda fuera del cuadrilátero (relleno par-impar).
            val outside = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(left, top, left + imgW, top + imgH))
                moveTo(pts[0].x, pts[0].y)
                for (i in 1..3) lineTo(pts[i].x, pts[i].y)
                close()
            }
            drawPath(outside, Color.Black.copy(alpha = 0.55f))

            val outline = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1..3) lineTo(pts[i].x, pts[i].y)
                close()
            }
            drawPath(outline, accent, style = Stroke(width = 2.5.dp.toPx()))

            pts.forEachIndexed { i, p ->
                val r = if (active == i) 16.dp.toPx() else 11.dp.toPx()
                drawCircle(Color.White, radius = r + 3.dp.toPx(), center = p)
                drawCircle(accent, radius = r, center = p)
            }
        }
    }
}
