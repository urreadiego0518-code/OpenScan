package com.openscan.app.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import com.openscan.app.domain.Quad
import com.openscan.app.domain.ScanFilter
import com.openscan.app.domain.ScanPage
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Procesamiento 100% local. Todas las funciones son bloqueantes: llamar desde Dispatchers.Default/IO. */
object ImageProcessor {

    /** Lado máximo de las imágenes de trabajo guardadas en caché. */
    const val MAX_STORED_SIDE = 2600

    /** Lado máximo de cada página dentro del PDF (~200 dpi en A4). */
    const val PDF_OUTPUT_SIDE = 2200

    private fun openFile(path: String): InputStream? =
        try { FileInputStream(path) } catch (e: IOException) { null }

    fun decodeSampled(maxSide: Int, open: () -> InputStream?): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        var sample = 1
        while (max(w, h) / (sample * 2) >= maxSide) sample *= 2

        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = open()?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null

        val longest = max(decoded.width, decoded.height)
        if (longest <= maxSide) return decoded
        val s = maxSide.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            max(1, (decoded.width * s).roundToInt()),
            max(1, (decoded.height * s).roundToInt()),
            true
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    fun readOrientation(open: () -> InputStream?): Int = try {
        open()?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (e: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    /** Aplica la orientación EXIF para que la imagen quede físicamente derecha. */
    fun rotateUpright(src: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(-90f); m.postScale(-1f, 1f) }
            else -> return src
        }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        return out
    }

    fun saveJpeg(bitmap: Bitmap, file: File, quality: Int = 92): Boolean = try {
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    } catch (e: IOException) {
        false
    }

    /** Imagen para mostrar en la pantalla de recorte. */
    fun loadPreview(path: String, maxSide: Int = 1600): Bitmap? =
        decodeSampled(maxSide) { openFile(path) }


    /**
     * Aplica perspectiva, filtro y rotación. El llamador debe reciclar el bitmap devuelto.
     * [checkCancelled] permite cooperar con cancelación de corrutinas entre etapas pesadas.
     */
    fun renderPage(
        page: ScanPage,
        maxOutputSide: Int = PDF_OUTPUT_SIDE,
        checkCancelled: () -> Unit = {}
    ): Bitmap? {
        checkCancelled()
        val sourceSide = (maxOutputSide * 3 / 2).coerceIn(600, MAX_STORED_SIDE)
        val source = decodeSampled(sourceSide) { openFile(page.sourcePath) } ?: return null
        checkCancelled()
        val quad = if (page.quad.isValid()) page.quad else Quad.full()
        val warped = warp(source, quad, maxOutputSide)
        checkCancelled()
        val filtered = applyFilter(warped, page.filter, checkCancelled)
        checkCancelled()
        return rotate(filtered, page.rotation)
    }

    private fun distance(p: FloatArray, a: Int, b: Int): Float =
        hypot(p[a * 2] - p[b * 2], p[a * 2 + 1] - p[b * 2 + 1])

    /** Corrección de perspectiva: lleva el cuadrilátero a un rectángulo. Recicla [source]. */
    private fun warp(source: Bitmap, quad: Quad, maxOutputSide: Int): Bitmap {
        val src = quad.toPixels(source.width, source.height)
        val width = max(distance(src, 0, 1), distance(src, 3, 2))
        val height = max(distance(src, 0, 3), distance(src, 1, 2))
        if (width < 1f || height < 1f) return source

        val scale = min(1f, maxOutputSide / max(width, height))
        val outW = max(1, (width * scale).roundToInt())
        val outH = max(1, (height * scale).roundToInt())
        val dst = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(src, 0, dst, 0, 4)) return source

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        source.recycle()
        return out
    }

    private fun rotate(src: Bitmap, degrees: Int): Bitmap {
        val d = ((degrees % 360) + 360) % 360
        if (d == 0) return src
        val m = Matrix().apply { postRotate(d.toFloat()) }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        return out
    }

    /** Devuelve el bitmap filtrado y recicla [src] si genera uno nuevo. */
    fun applyFilter(src: Bitmap, filter: ScanFilter, checkCancelled: () -> Unit = {}): Bitmap {
        val result = when (filter) {
            ScanFilter.ORIGINAL -> return src
            ScanFilter.DOCUMENT -> documentFilter(src, checkCancelled)
            ScanFilter.BLACK_WHITE -> blackWhiteFilter(src, checkCancelled)
            ScanFilter.HIGH_CONTRAST -> highContrastFilter(src)
        }
        if (result !== src) src.recycle()
        return result
    }

    /** Quita sombras (normaliza por iluminación local), oscurece el texto y enfoca. Conserva color. */
    private fun documentFilter(src: Bitmap, checkCancelled: () -> Unit = {}): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val bg = localMeanLuma(src, checkCancelled)
        val lut = IntArray(256) { (255.0 * (it / 255.0).pow(1.4)).roundToInt() }

        for (i in px.indices) {
            val p = px[i]
            val b = bg[i] * 9 / 10 + 1
            val r = lut[min(255, ((p shr 16) and 0xFF) * 255 / b)]
            val g = lut[min(255, ((p shr 8) and 0xFF) * 255 / b)]
            val bl = lut[min(255, (p and 0xFF) * 255 / b)]
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }
        sharpen(px, w, h)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Umbral adaptativo: texto negro puro sobre papel blanco puro. */
    private fun blackWhiteFilter(src: Bitmap, checkCancelled: () -> Unit = {}): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val bg = localMeanLuma(src, checkCancelled)

        for (i in px.indices) {
            val p = px[i]
            val luma = (77 * ((p shr 16) and 0xFF) + 150 * ((p shr 8) and 0xFF) + 29 * (p and 0xFF)) shr 8
            px[i] = if (luma * 100 > bg[i] * 87) Color.WHITE else Color.BLACK
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun highContrastFilter(src: Bitmap): Bitmap {
        val contrast = 2.0f
        val offset = 128f * (1f - contrast) + 20f
        val cm = ColorMatrix().apply { setSaturation(0f) }
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, offset,
                    0f, contrast, 0f, 0f, offset,
                    0f, 0f, contrast, 0f, offset,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        Canvas(out).drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /** Enfoque 3x3 (intensidad 0.5) sobre un arreglo ARGB. */
    private fun sharpen(px: IntArray, w: Int, h: Int) {
        if (w < 3 || h < 3) return
        val s = px.copyOf()
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val c = s[i]
                val l = s[i - 1]
                val r = s[i + 1]
                val u = s[i - w]
                val d = s[i + w]
                px[i] = (0xFF shl 24) or
                    (sharpChannel(c, l, r, u, d, 16) shl 16) or
                    (sharpChannel(c, l, r, u, d, 8) shl 8) or
                    sharpChannel(c, l, r, u, d, 0)
            }
        }
    }

    private fun sharpChannel(c: Int, l: Int, r: Int, u: Int, d: Int, shift: Int): Int {
        val center = (c shr shift) and 0xFF
        val sum = ((l shr shift) and 0xFF) + ((r shr shift) and 0xFF) +
            ((u shr shift) and 0xFF) + ((d shr shift) and 0xFF)
        return ((6 * center - sum) / 2).coerceIn(0, 255)
    }

    /**
     * Luminancia media local por píxel (resolución completa) usando imagen integral
     * sobre una versión reducida 4x. Estima el fondo/iluminación del papel.
     */
    private fun localMeanLuma(src: Bitmap, checkCancelled: () -> Unit = {}): IntArray {
        val w = src.width
        val h = src.height
        val factor = 4
        val sw = max(1, w / factor)
        val sh = max(1, h / factor)

        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
        val sp = IntArray(sw * sh)
        small.getPixels(sp, 0, sw, 0, 0, sw, sh)
        if (small !== src) small.recycle()

        val stride = sw + 1
        val integral = IntArray(stride * (sh + 1))
        for (y in 1..sh) {
            var rowSum = 0
            for (x in 1..sw) {
                val p = sp[(y - 1) * sw + (x - 1)]
                rowSum += (77 * ((p shr 16) and 0xFF) + 150 * ((p shr 8) and 0xFF) + 29 * (p and 0xFF)) shr 8
                integral[y * stride + x] = integral[(y - 1) * stride + x] + rowSum
            }
        }

        val smallMean = IntArray(sw * sh)
        val radius = max(6, max(sw, sh) / 16)
        for (y in 0 until sh) {
            val y0 = max(0, y - radius)
            val y1 = min(sh - 1, y + radius)
            for (x in 0 until sw) {
                val x0 = max(0, x - radius)
                val x1 = min(sw - 1, x + radius)
                val area = (x1 - x0 + 1) * (y1 - y0 + 1)
                val sum = integral[(y1 + 1) * stride + (x1 + 1)] -
                    integral[y0 * stride + (x1 + 1)] -
                    integral[(y1 + 1) * stride + x0] +
                    integral[y0 * stride + x0]
                smallMean[y * sw + x] = sum / area
            }
        }

        // Interpolación bilineal directa desde la grilla reducida 4x:
        // evita crear un Bitmap ARGB_8888 completo y un IntArray temporal adicional.
        val out = IntArray(w * h)
        val scaleX = if (w > 1) (sw - 1).toFloat() / (w - 1) else 0f
        val scaleY = if (h > 1) (sh - 1).toFloat() / (h - 1) else 0f
        for (y in 0 until h) {
            if ((y and 63) == 0) checkCancelled()
            val fy = y * scaleY
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = min(sh - 1, y0 + 1)
            val ty = fy - y0
            val row0 = y0 * sw
            val row1 = y1 * sw
            val outRow = y * w
            for (x in 0 until w) {
                val fx = x * scaleX
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = min(sw - 1, x0 + 1)
                val tx = fx - x0
                val v00 = smallMean[row0 + x0]
                val v10 = smallMean[row0 + x1]
                val v01 = smallMean[row1 + x0]
                val v11 = smallMean[row1 + x1]
                val top = v00 + (v10 - v00) * tx
                val bottom = v01 + (v11 - v01) * tx
                out[outRow + x] = (top + (bottom - top) * ty).roundToInt().coerceIn(0, 255)
            }
        }
        return out
    }
}
