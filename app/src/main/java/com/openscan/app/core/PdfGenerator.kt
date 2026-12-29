package com.openscan.app.core

import android.graphics.Bitmap
import com.openscan.app.domain.ScanPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** Datos de una página ya codificada en JPEG listos para incrustarse en el PDF. */
class EncodedPage(val width: Int, val height: Int, val jpeg: ByteArray)

/**
 * Genera PDFs incrustando cada página como JPEG (DCTDecode): archivos pequeños y sin dependencias.
 * Cada página usa un lado largo de 842 pt (A4) y conserva la proporción de la imagen.
 */
open class PdfGenerator(
    private val pageEncoder: (page: ScanPage, index: Int) -> EncodedPage = { page, index ->
        val bitmap = ImageProcessor.renderPage(page)
            ?: throw IOException("No se pudo procesar la página ${index + 1}.")
        val width = bitmap.width
        val height = bitmap.height
        val jpeg = try {
            ByteArrayOutputStream(512 * 1024).also {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
        EncodedPage(width, height, jpeg)
    }
) {
    /** Escribe el PDF en [target]. Devuelve el tamaño en bytes. */
    open suspend fun generate(
        pages: List<ScanPage>,
        target: File,
        title: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Long> = withContext(Dispatchers.Default) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            require(pages.isNotEmpty()) { "No hay páginas para exportar." }
            target.parentFile?.mkdirs()

            CountingOutputStream(BufferedOutputStream(FileOutputStream(tmp), 64 * 1024)).use { out ->
                val writer = PdfFileWriter(out, pages.size)
                writer.writeHeader()
                pages.forEachIndexed { index, page ->
                    ensureActive()
                    val encoded = pageEncoder(page, index)
                    writer.writePage(index, encoded.width, encoded.height, encoded.jpeg)
                    onProgress(index + 1, pages.size)
                }
                writer.writeTrailer(title)
            }

            if (target.exists() && !target.delete()) {
                throw IOException("No se pudo reemplazar el archivo PDF existente.")
            }
            if (!tmp.renameTo(target)) throw IOException("No se pudo guardar el PDF.")
            Result.success(target.length())
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: OutOfMemoryError) {
            tmp.delete()
            Result.failure(IOException("Memoria insuficiente. Prueba con menos páginas."))
        } catch (e: Exception) {
            tmp.delete()
            Result.failure(e)
        }
    }
}

private class CountingOutputStream(private val out: OutputStream) : OutputStream() {
    var count = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        count++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        count += len
    }

    override fun flush() = out.flush()
    override fun close() = out.close()
}

/** Escritor mínimo de PDF 1.4: catálogo, páginas, imágenes JPEG, metadatos y tabla xref. */
private class PdfFileWriter(
    private val out: CountingOutputStream,
    private val pageCount: Int
) {
    private val offsets = ArrayList<Long>()
    private val infoObject = 3 + pageCount * 3

    private fun text(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

    private fun beginObject(number: Int) {
        check(offsets.size == number - 1) { "Objeto PDF fuera de orden" }
        offsets.add(out.count)
        text("$number 0 obj\n")
    }

    private fun endObject() = text("endobj\n")

    fun writeHeader() {
        text("%PDF-1.4\n")
        out.write(
            byteArrayOf(
                '%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(),
                0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()
            )
        )
        beginObject(1)
        text("<< /Type /Catalog /Pages 2 0 R >>\n")
        endObject()

        val kids = (0 until pageCount).joinToString(" ") { "${3 + it * 3} 0 R" }
        beginObject(2)
        text("<< /Type /Pages /Kids [$kids] /Count $pageCount >>\n")
        endObject()
    }

    fun writePage(index: Int, imageWidth: Int, imageHeight: Int, jpeg: ByteArray) {
        val pageObject = 3 + index * 3
        val contentObject = pageObject + 1
        val imageObject = pageObject + 2

        val longSide = 842f
        val (pw, ph) = if (imageWidth >= imageHeight) {
            longSide to longSide * imageHeight / imageWidth
        } else {
            longSide * imageWidth / imageHeight to longSide
        }
        val pageW = pw.roundToInt().coerceAtLeast(1)
        val pageH = ph.roundToInt().coerceAtLeast(1)

        beginObject(pageObject)
        text(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageW $pageH] " +
                "/Resources << /XObject << /Im0 $imageObject 0 R >> /ProcSet [/PDF /ImageC] >> " +
                "/Contents $contentObject 0 R >>\n"
        )
        endObject()

        val content = "q\n$pageW 0 0 $pageH 0 0 cm\n/Im0 Do\nQ\n"
        beginObject(contentObject)
        text("<< /Length ${content.length} >>\nstream\n")
        text(content)
        text("endstream\n")
        endObject()

        beginObject(imageObject)
        text(
            "<< /Type /XObject /Subtype /Image /Width $imageWidth /Height $imageHeight " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n"
        )
        out.write(jpeg)
        text("\nendstream\n")
        endObject()
    }

    fun writeTrailer(title: String) {
        val titleHex = "FEFF" + title.toByteArray(Charsets.UTF_16BE)
            .joinToString("") { "%02X".format(it.toInt() and 0xFF) }
        val date = formatPdfDate(Date())

        beginObject(infoObject)
        text("<< /Title <$titleHex> /Creator (Docluma) /Producer (Docluma) /CreationDate (D:$date) >>\n")
        endObject()

        val xrefPosition = out.count
        val total = offsets.size + 1
        text("xref\n0 $total\n")
        text("0000000000 65535 f \n")
        offsets.forEach { text(String.format(Locale.US, "%010d 00000 n \n", it)) }
        text("trailer\n<< /Size $total /Root 1 0 R /Info $infoObject 0 R >>\n")
        text("startxref\n$xrefPosition\n%%EOF\n")
    }

    private fun formatPdfDate(now: Date): String {
        val base = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(now)
        val offsetMillis = TimeZone.getDefault().getOffset(now.time)
        val totalMinutes = offsetMillis / 60_000
        val sign = if (totalMinutes >= 0) "+" else "-"
        val absMinutes = kotlin.math.abs(totalMinutes)
        val hh = absMinutes / 60
        val mm = absMinutes % 60
        return String.format(Locale.US, "%s%s%02d'%02d'", base, sign, hh, mm)
    }
}
