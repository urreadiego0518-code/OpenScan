package com.openscan.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuadTest {

    @Test
    fun fullAndInitialQuadsAreValid() {
        assertTrue(Quad.full().isValid())
        assertTrue(Quad.initial().isValid())
        assertTrue(Quad.inset(0.15f).isValid())
    }

    @Test
    fun crossedQuadIsInvalid() {
        val crossed = Quad(
            topLeft = Corner(0f, 0f),
            topRight = Corner(1f, 1f),
            bottomRight = Corner(1f, 0f),
            bottomLeft = Corner(0f, 1f)
        )
        assertFalse(crossed.isValid())
    }

    @Test
    fun concaveQuadIsInvalid() {
        val concave = Quad(
            topLeft = Corner(0f, 0f),
            topRight = Corner(1f, 0f),
            bottomRight = Corner(0.3f, 0.3f),
            bottomLeft = Corner(0f, 1f)
        )
        assertFalse(concave.isValid())
    }

    @Test
    fun collinearAndTinyQuadsAreInvalid() {
        val collinear = Quad(
            topLeft = Corner(0f, 0f),
            topRight = Corner(0.5f, 0.5f),
            bottomRight = Corner(1f, 1f),
            bottomLeft = Corner(0f, 1f)
        )
        val tiny = Quad(
            topLeft = Corner(0.5f, 0.5f),
            topRight = Corner(0.55f, 0.5f),
            bottomRight = Corner(0.55f, 0.55f),
            bottomLeft = Corner(0.5f, 0.55f)
        )
        assertFalse(collinear.isValid())
        assertFalse(tiny.isValid())
    }

    @Test
    fun withCornerUpdatesOnlyTargetIndex() {
        val updated = Quad.full().withCorner(2, Corner(0.8f, 0.9f))
        assertEquals(Corner(0f, 0f), updated.topLeft)
        assertEquals(Corner(1f, 0f), updated.topRight)
        assertEquals(Corner(0.8f, 0.9f), updated.bottomRight)
        assertEquals(Corner(0f, 1f), updated.bottomLeft)
    }

    @Test
    fun toPixelsScalesCoordinatesCorrectly() {
        val px = Quad.full().toPixels(1000, 2000)
        assertEquals(8, px.size)
        assertEquals(0f, px[0], 0.001f)
        assertEquals(0f, px[1], 0.001f)
        assertEquals(1000f, px[2], 0.001f)
        assertEquals(0f, px[3], 0.001f)
        assertEquals(1000f, px[4], 0.001f)
        assertEquals(2000f, px[5], 0.001f)
        assertEquals(0f, px[6], 0.001f)
        assertEquals(2000f, px[7], 0.001f)
    }
}
