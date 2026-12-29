package com.openscan.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentUtilsTest {

    @Test
    fun sanitizeRemovesInvalidCharsAndPdfSuffix() {
        assertEquals("Factura 2026", sanitizeDocumentName("Factura:/?*<>|2026.PDF"))
        assertEquals("Mi documento", sanitizeDocumentName("  ...Mi   documento.pdf...  "))
    }

    @Test
    fun sanitizeReturnsEmptyWhenOnlyInvalidSymbols() {
        assertEquals("", sanitizeDocumentName("///:::***...pdf"))
        assertEquals("", sanitizeDocumentName("   "))
    }

    @Test
    fun sanitizeTruncatesToEightyCharacters() {
        val longName = "a".repeat(120)
        assertEquals(80, sanitizeDocumentName(longName).length)
    }

    @Test
    fun defaultDocumentNameHasExpectedPrefix() {
        assertTrue(defaultDocumentName().startsWith("Escaneo "))
    }

    @Test
    fun formatFileSizeFormatsBoundariesCorrectly() {
        assertEquals("0 B", formatFileSize(0))
        assertEquals("1023 B", formatFileSize(1023))
        assertEquals("1 KB", formatFileSize(1024))
        assertEquals("1.0 MB", formatFileSize(1024L * 1024L))
    }
}
