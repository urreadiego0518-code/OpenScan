package com.openscan.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentEdgeDetectorTest {

    private fun buildSyntheticFrame(
        width: Int,
        height: Int,
        rectLeft: Int,
        rectTop: Int,
        rectRight: Int,
        rectBottom: Int
    ): ByteArray {
        val data = ByteArray(width * height) { 30.toByte() }
        for (y in rectTop..rectBottom) {
            for (x in rectLeft..rectRight) {
                if (x in 0 until width && y in 0 until height) {
                    data[y * width + x] = 240.toByte()
                }
            }
        }
        return data
    }

    @Test
    fun uniformImageReturnsNoDocument() {
        val flat = ByteArray(120 * 160) { 128.toByte() }
        val result = DocumentEdgeDetector.detectFromLuma(flat, width = 120, height = 160)

        assertFalse(result.hasDocument)
        assertNull(result.quad)
    }

    @Test
    fun detectsCenteredBrightRectangleWithValidConfidence() {
        val frame = buildSyntheticFrame(
            width = 160,
            height = 120,
            rectLeft = 30,
            rectTop = 20,
            rectRight = 130,
            rectBottom = 100
        )

        val result = DocumentEdgeDetector.detectFromLuma(frame, width = 160, height = 120)

        assertTrue("Debe detectar el documento sintético", result.hasDocument)
        assertNotNull(result.quad)
        assertTrue("El cuadrilátero debe ser válido", result.quad!!.isValid())
        assertTrue("La confianza debe superar el umbral mínimo", result.confidence >= 0.55f)
    }

    @Test
    fun rejectsTinyRectangleBelowMinimumArea() {
        val frame = buildSyntheticFrame(
            width = 160,
            height = 120,
            rectLeft = 75,
            rectTop = 55,
            rectRight = 85,
            rectBottom = 65
        )

        val result = DocumentEdgeDetector.detectFromLuma(frame, width = 160, height = 120)

        assertFalse("Un rectángulo diminuto debe rechazarse", result.hasDocument)
    }

    @Test
    fun rotatedDetectionKeepsNormalizedCoordinatesInUnitSquare() {
        val frame = buildSyntheticFrame(
            width = 160,
            height = 120,
            rectLeft = 28,
            rectTop = 18,
            rectRight = 132,
            rectBottom = 102
        )

        listOf(0, 90, 180, 270).forEach { rotation ->
            val result = DocumentEdgeDetector.detectFromLuma(
                luma = frame,
                width = 160,
                height = 120,
                rotationDegrees = rotation
            )
            assertTrue("Debe detectar con rotación $rotation", result.hasDocument)
            result.quad!!.toList().forEach { corner ->
                assertTrue("x fuera de rango para rotación $rotation: ${corner.x}", corner.x in 0f..1f)
                assertTrue("y fuera de rango para rotación $rotation: ${corner.y}", corner.y in 0f..1f)
            }
        }
    }
}
