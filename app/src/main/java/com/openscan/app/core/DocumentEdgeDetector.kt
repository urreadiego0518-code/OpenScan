package com.openscan.app.core

import androidx.camera.core.ImageProxy
import com.openscan.app.domain.Corner
import com.openscan.app.domain.Quad
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Resultado de la detección de documento sobre un fotograma. */
data class EdgeDetectionResult(
    val quad: Quad? = null,
    val confidence: Float = 0f
) {
    val hasDocument: Boolean get() = quad != null && confidence > 0f
}

/**
 * Detector ligero de cuadriláteros de documentos 100% local (sin OpenCV ni ML Kit).
 * Trabaja sobre el plano de luminancia (Y) submuestreado para mantener bajo uso de CPU y memoria.
 */
object DocumentEdgeDetector {

    private const val MAX_ANALYSIS_SIDE = 160
    private const val MIN_AREA_FRACTION = 0.08f
    private const val MAX_AREA_FRACTION = 0.96f

    /** Analiza directamente un [ImageProxy] en formato YUV_420_888 de CameraX. */
    fun detect(image: ImageProxy): EdgeDetectionResult {
        val plane = image.planes.firstOrNull() ?: return EdgeDetectionResult()
        val buffer = plane.buffer
        buffer.rewind()
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        return detectFromLuma(
            luma = bytes,
            width = image.width,
            height = image.height,
            rowStride = plane.rowStride,
            rotationDegrees = image.imageInfo.rotationDegrees
        )
    }

    /**
     * Detecta un cuadrilátero convexo sobre un búfer de luminancia `Y` (8 bits por píxel).
     * Devuelve esquinas normalizadas (0..1) ya rotadas según [rotationDegrees] para alinearlas con la vista.
     */
    fun detectFromLuma(
        luma: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int = width,
        rotationDegrees: Int = 0
    ): EdgeDetectionResult {
        if (width < 16 || height < 16 || rowStride < width) return EdgeDetectionResult()
        val needed = (height - 1) * rowStride + width
        if (luma.size < needed) return EdgeDetectionResult()

        val scale = min(1f, MAX_ANALYSIS_SIDE.toFloat() / max(width, height))
        val sw = max(16, (width * scale).toInt())
        val sh = max(16, (height * scale).toInt())
        val gray = IntArray(sw * sh)

        for (y in 0 until sh) {
            val sy = ((y.toLong() * (height - 1)) / max(1, sh - 1)).toInt()
            val srcRow = sy * rowStride
            val dstRow = y * sw
            for (x in 0 until sw) {
                val sx = ((x.toLong() * (width - 1)) / max(1, sw - 1)).toInt()
                gray[dstRow + x] = luma[srcRow + sx].toInt() and 0xFF
            }
        }

        // Gradiente Sobel aproximado (|Gx| + |Gy|) sobre la imagen submuestreada.
        val grad = IntArray(sw * sh)
        var gradSum = 0L
        var gradMax = 0
        var interiorCount = 0
        for (y in 1 until sh - 1) {
            val rUp = (y - 1) * sw
            val rMid = y * sw
            val rDown = (y + 1) * sw
            for (x in 1 until sw - 1) {
                val gx =
                    -gray[rUp + x - 1] + gray[rUp + x + 1] -
                        2 * gray[rMid + x - 1] + 2 * gray[rMid + x + 1] -
                        gray[rDown + x - 1] + gray[rDown + x + 1]
                val gy =
                    -gray[rUp + x - 1] - 2 * gray[rUp + x] - gray[rUp + x + 1] +
                        gray[rDown + x - 1] + 2 * gray[rDown + x] + gray[rDown + x + 1]
                val mag = abs(gx) + abs(gy)
                grad[rMid + x] = mag
                gradSum += mag
                if (mag > gradMax) gradMax = mag
                interiorCount++
            }
        }

        if (interiorCount == 0 || gradMax < 100) return EdgeDetectionResult()
        val meanGrad = gradSum.toFloat() / interiorCount
        val threshold = max(110f, meanGrad * 3.0f).coerceAtMost(gradMax * 0.65f)

        // Recolecta puntos de borde fuertes ignorando el marco extremo de 2 px.
        val edgePoints = ArrayList<Point2>(1024)
        for (y in 2 until sh - 2) {
            val row = y * sw
            for (x in 2 until sw - 2) {
                if (grad[row + x] >= threshold) {
                    edgePoints.add(Point2(x.toFloat(), y.toFloat()))
                }
            }
        }

        if (edgePoints.size < 20) return EdgeDetectionResult()

        val hull = convexHull(edgePoints)
        if (hull.size < 4) return EdgeDetectionResult()

        val rawCorners = extractFourCorners(hull) ?: return EdgeDetectionResult()
        val ordered = orderCorners(rawCorners)

        val normalized = ordered.map { p ->
            rotateNormalized(
                x = (p.x / (sw - 1).coerceAtLeast(1)).coerceIn(0f, 1f),
                y = (p.y / (sh - 1).coerceAtLeast(1)).coerceIn(0f, 1f),
                rotationDegrees = rotationDegrees
            )
        }

        val quad = Quad(
            topLeft = normalized[0],
            topRight = normalized[1],
            bottomRight = normalized[2],
            bottomLeft = normalized[3]
        )

        if (!quad.isValid()) return EdgeDetectionResult()

        val area = polygonArea(quad.toList())
        if (area < MIN_AREA_FRACTION || area > MAX_AREA_FRACTION) {
            return EdgeDetectionResult()
        }

        val confidence = scoreQuad(quad, area, gradMax, meanGrad)
        return EdgeDetectionResult(quad = quad, confidence = confidence)
    }

    private fun scoreQuad(quad: Quad, area: Float, gradMax: Int, meanGrad: Float): Float {
        // 1. Puntuación por área (óptimo entre 20% y 80% del fotograma).
        val areaScore = when {
            area < 0.20f -> ((area - MIN_AREA_FRACTION) / (0.20f - MIN_AREA_FRACTION)).coerceIn(0f, 1f)
            area > 0.80f -> ((MAX_AREA_FRACTION - area) / (MAX_AREA_FRACTION - 0.80f)).coerceIn(0f, 1f)
            else -> 1f
        }

        // 2. Simetría de lados opuestos (qué tan cercano es a un rectángulo en perspectiva).
        val p = quad.toList()
        val top = dist(p[0], p[1])
        val right = dist(p[1], p[2])
        val bottom = dist(p[2], p[3])
        val left = dist(p[3], p[0])
        val horizRatio = if (max(top, bottom) > 1e-4f) min(top, bottom) / max(top, bottom) else 0f
        val vertRatio = if (max(left, right) > 1e-4f) min(left, right) / max(left, right) else 0f
        val symmetryScore = (horizRatio + vertRatio) / 2f

        // 3. Relación de contraste de bordes.
        val contrastRatio = (gradMax.toFloat() / max(1f, meanGrad * 6f)).coerceIn(0f, 1f)

        return (0.40f * areaScore + 0.35f * symmetryScore + 0.25f * contrastRatio).coerceIn(0f, 1f)
    }

    private data class Point2(val x: Float, val y: Float)

    private fun convexHull(points: List<Point2>): List<Point2> {
        val sorted = points.sortedWith(compareBy<Point2> { it.x }.thenBy { it.y })
        if (sorted.size <= 3) return sorted

        val lower = ArrayList<Point2>()
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.lastIndex)
            }
            lower.add(p)
        }

        val upper = ArrayList<Point2>()
        for (i in sorted.lastIndex downTo 0) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.lastIndex)
            }
            upper.add(p)
        }

        lower.removeAt(lower.lastIndex)
        upper.removeAt(upper.lastIndex)
        lower.addAll(upper)
        return lower
    }

    private fun extractFourCorners(hull: List<Point2>): List<Point2>? {
        if (hull.size < 4) return null
        if (hull.size == 4) return hull

        // Selecciona el primer par más lejano (diámetro aproximado del polígono).
        var a = 0
        var b = 1
        var maxDist = -1f
        for (i in hull.indices) {
            for (j in i + 1 until hull.size) {
                val dx = hull[i].x - hull[j].x
                val dy = hull[i].y - hull[j].y
                val d2 = dx * dx + dy * dy
                if (d2 > maxDist) {
                    maxDist = d2
                    a = i
                    b = j
                }
            }
        }

        // Busca los dos vértices más alejados a cada lado de la línea a-b.
        var c = -1
        var d = -1
        var maxPos = 0f
        var maxNeg = 0f
        for (i in hull.indices) {
            if (i == a || i == b) continue
            val value = cross(hull[a], hull[b], hull[i])
            if (value > maxPos) {
                maxPos = value
                c = i
            } else if (value < maxNeg) {
                maxNeg = value
                d = i
            }
        }

        if (c == -1 || d == -1) return null
        return listOf(hull[a], hull[c], hull[b], hull[d])
    }

    private fun orderCorners(points: List<Point2>): List<Point2> {
        val topLeft = points.minBy { it.x + it.y }
        val bottomRight = points.maxBy { it.x + it.y }
        val topRight = points.minBy { it.y - it.x }
        val bottomLeft = points.maxBy { it.y - it.x }
        return listOf(topLeft, topRight, bottomRight, bottomLeft)
    }

    private fun rotateNormalized(x: Float, y: Float, rotationDegrees: Int): Corner {
        val r = ((rotationDegrees % 360) + 360) % 360
        return when (r) {
            90 -> Corner(1f - y, x)
            180 -> Corner(1f - x, 1f - y)
            270 -> Corner(y, 1f - x)
            else -> Corner(x, y)
        }
    }

    private fun cross(o: Point2, a: Point2, b: Point2): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    private fun dist(a: Corner, b: Corner): Float =
        hypot(a.x - b.x, a.y - b.y)

    private fun polygonArea(points: List<Corner>): Float {
        var area = 0f
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            area += a.x * b.y - b.x * a.y
        }
        return abs(area) / 2f
    }
}
