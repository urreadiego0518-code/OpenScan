package com.openscan.app.core

import com.openscan.app.domain.ScanPage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class PdfGeneratorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fakeJpeg = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0xFF.toByte(), 0xD9.toByte()
    )

    @Test
    fun generateProducesValidHeaderExactXrefOffsetsAndSpanishTitle() = runBlocking {
        val generator = PdfGenerator { _, _ -> EncodedPage(800, 1200, fakeJpeg) }
        val target = File(tempFolder.root, "multipage.pdf")
        val title = "Recibo año 2026 — cámara & café"
        val progress = mutableListOf<Pair<Int, Int>>()

        val result = generator.generate(
            pages = listOf(
                ScanPage(sourcePath = "p1.jpg"),
                ScanPage(sourcePath = "p2.jpg"),
                ScanPage(sourcePath = "p3.jpg")
            ),
            target = target,
            title = title,
            onProgress = { done, total -> progress.add(done to total) }
        )

        assertTrue(result.isSuccess)
        assertTrue(target.exists())
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
        assertFalse(File(target.parentFile, "multipage.pdf.tmp").exists())

        val bytes = target.readBytes()
        val content = bytes.toString(Charsets.ISO_8859_1)
        assertTrue(content.startsWith("%PDF-1.4\n"))
        assertTrue(content.contains("/Count 3"))
        assertTrue(content.contains("/Creator (Docluma) /Producer (Docluma)"))
        assertTrue(content.contains("%%EOF\n"))

        // Verificar que startxref apunta exactamente a "xref\n"
        val startXref = content.substringAfterLast("startxref\n").substringBefore("\n%%EOF").toInt()
        assertEquals("xref\n", content.substring(startXref, startXref + 5))

        // Verificar TODOS los offsets individuales de la tabla xref (objetos 1..N)
        val xrefLines = content.substring(startXref).lineSequence().toList()
        val headerParts = xrefLines[1].trim().split(" ")
        val objectCount = headerParts[1].toInt()
        assertEquals(1 + (2 + 3 * 3 + 1), objectCount) // 0 + Catalog + Pages + 3*(Page,Content,Img) + Info
        assertEquals("0000000000 65535 f ", xrefLines[2])

        for (objNum in 1 until objectCount) {
            val entry = xrefLines[2 + objNum]
            val offset = entry.substring(0, 10).toInt()
            val expectedObjHeader = "$objNum 0 obj\n"
            val actualHeader = String(bytes, offset, expectedObjHeader.length, Charsets.ISO_8859_1)
            assertEquals("Offset xref inválido para objeto $objNum", expectedObjHeader, actualHeader)
        }

        // Decodificar y verificar título UTF-16BE con caracteres en español
        val hexTitle = content.substringAfter("/Title <").substringBefore(">")
        assertTrue(hexTitle.startsWith("FEFF"))
        val titleBytes = ByteArray((hexTitle.length - 4) / 2) { i ->
            hexTitle.substring(4 + i * 2, 6 + i * 2).toInt(16).toByte()
        }
        assertEquals(title, String(titleBytes, Charsets.UTF_16BE))
    }

    @Test
    fun generateFailsForEmptyPagesAndLeavesNoTempFile() = runBlocking {
        val generator = PdfGenerator { _, _ -> EncodedPage(100, 100, fakeJpeg) }
        val target = File(tempFolder.root, "empty.pdf")

        val result = generator.generate(emptyList(), target, "Empty")

        assertTrue(result.isFailure)
        assertFalse(target.exists())
        assertFalse(File(target.parentFile, "empty.pdf.tmp").exists())
    }

    @Test
    fun generateCleansTempFileWhenEncoderFails() = runBlocking {
        val generator = PdfGenerator { _, _ -> throw IOException("fallo simulado") }
        val target = File(tempFolder.root, "broken.pdf")

        val result = generator.generate(listOf(ScanPage(sourcePath = "p1.jpg")), target, "Broken")

        assertTrue(result.isFailure)
        assertFalse(target.exists())
        assertFalse(File(target.parentFile, "broken.pdf.tmp").exists())
    }
}
