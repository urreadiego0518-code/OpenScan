package com.openscan.app.ui.screens.camera

import com.openscan.app.core.EdgeDetectionResult
import com.openscan.app.domain.Corner
import com.openscan.app.domain.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCaptureControllerTest {

    private val stableQuad = Quad(
        Corner(0.15f, 0.15f),
        Corner(0.85f, 0.15f),
        Corner(0.85f, 0.85f),
        Corner(0.15f, 0.85f)
    )

    private val shiftedQuad = Quad(
        Corner(0.30f, 0.15f),
        Corner(0.95f, 0.15f),
        Corner(0.95f, 0.85f),
        Corner(0.30f, 0.85f)
    )

    @Test
    fun disabledControllerNeverTriggers() {
        val controller = AutoCaptureController(requiredStableFrames = 3)
        controller.setEnabled(false)

        val result = EdgeDetectionResult(stableQuad, 0.9f)
        repeat(10) { i ->
            assertFalse(controller.onFrame(result, nowMs = 5000L + i * 100L))
        }
        assertEquals(AutoCapturePhase.DISABLED, controller.uiState.phase)
    }

    @Test
    fun triggersOnlyAfterRequiredConsecutiveStableFrames() {
        val controller = AutoCaptureController(minConfidence = 0.55f, requiredStableFrames = 4)
        val good = EdgeDetectionResult(stableQuad, 0.82f)

        assertFalse(controller.onFrame(good, nowMs = 5000L))
        assertFalse(controller.onFrame(good, nowMs = 5100L))
        assertFalse(controller.onFrame(good, nowMs = 5200L))
        assertTrue(controller.onFrame(good, nowMs = 5300L))
        assertEquals(AutoCapturePhase.READY, controller.uiState.phase)
    }

    @Test
    fun largeCornerDriftResetsStabilityCounter() {
        val controller = AutoCaptureController(minConfidence = 0.55f, requiredStableFrames = 3, maxCornerDrift = 0.04f)
        val good = EdgeDetectionResult(stableQuad, 0.8f)
        val moved = EdgeDetectionResult(shiftedQuad, 0.8f)

        assertFalse(controller.onFrame(good, nowMs = 5000L))
        assertFalse(controller.onFrame(good, nowMs = 5100L))
        // Se mueve el documento: reinicia a 1 frame estable.
        assertFalse(controller.onFrame(moved, nowMs = 5200L))
        assertFalse(controller.onFrame(moved, nowMs = 5300L))
        assertTrue(controller.onFrame(moved, nowMs = 5400L))
    }

    @Test
    fun cooldownPreventsDuplicateCapturesAfterFinish() {
        val controller = AutoCaptureController(requiredStableFrames = 2, cooldownMs = 1500L)
        val good = EdgeDetectionResult(stableQuad, 0.85f)

        controller.onCaptureStarted()
        controller.onCaptureFinished(nowMs = 10_000L)

        // Durante el cooldown no debe disparar.
        assertFalse(controller.onFrame(good, nowMs = 10_500L))
        assertFalse(controller.onFrame(good, nowMs = 11_400L))
        assertEquals(AutoCapturePhase.COOLDOWN, controller.uiState.phase)

        // Tras vencer el cooldown vuelve a exigir estabilidad completa.
        assertFalse(controller.onFrame(good, nowMs = 11_600L))
        assertTrue(controller.onFrame(good, nowMs = 11_700L))
    }

    @Test
    fun manualCaptureAlsoActivatesCooldown() {
        val controller = AutoCaptureController(requiredStableFrames = 2, cooldownMs = 1000L)
        val good = EdgeDetectionResult(stableQuad, 0.9f)

        controller.onManualCapture(nowMs = 20_000L)
        assertFalse(controller.onFrame(good, nowMs = 20_300L))
        assertEquals(AutoCapturePhase.COOLDOWN, controller.uiState.phase)
    }
}
