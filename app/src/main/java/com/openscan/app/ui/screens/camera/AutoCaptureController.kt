package com.openscan.app.ui.screens.camera

import com.openscan.app.core.EdgeDetectionResult
import com.openscan.app.domain.Quad
import kotlin.math.hypot
import kotlin.math.max

enum class AutoCapturePhase {
    DISABLED,
    SEARCHING,
    STABILIZING,
    READY,
    CAPTURING,
    COOLDOWN
}

data class AutoCaptureUiState(
    val enabled: Boolean = true,
    val phase: AutoCapturePhase = AutoCapturePhase.SEARCHING,
    val detectedQuad: Quad? = null,
    val confidence: Float = 0f,
    val stabilityProgress: Float = 0f
)

/**
 * Controla la captura automática exigiendo confianza mínima, estabilidad durante varios
 * fotogramas consecutivos y enfriamiento posterior para evitar disparos accidentales.
 * Es completamente independiente de Android y testable en JVM pura.
 */
class AutoCaptureController(
    private val minConfidence: Float = 0.55f,
    private val requiredStableFrames: Int = 5,
    private val maxCornerDrift: Float = 0.045f,
    private val cooldownMs: Long = 1800L
) {
    private var enabled: Boolean = true
    private var phase: AutoCapturePhase = AutoCapturePhase.SEARCHING
    private var referenceQuad: Quad? = null
    private var stableFrames: Int = 0
    private var lastCaptureAtMs: Long = Long.MIN_VALUE / 2

    var uiState: AutoCaptureUiState = AutoCaptureUiState()
        private set

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) {
            stableFrames = 0
            referenceQuad = null
            phase = AutoCapturePhase.DISABLED
            uiState = uiState.copy(
                enabled = false,
                phase = AutoCapturePhase.DISABLED,
                stabilityProgress = 0f
            )
        } else {
            phase = AutoCapturePhase.SEARCHING
            uiState = uiState.copy(
                enabled = true,
                phase = AutoCapturePhase.SEARCHING,
                stabilityProgress = 0f
            )
        }
    }

    /**
     * Evalúa el resultado del fotograma actual.
     * Devuelve `true` únicamente cuando corresponde disparar una captura automática.
     */
    fun onFrame(result: EdgeDetectionResult, nowMs: Long): Boolean {
        if (!enabled) {
            uiState = AutoCaptureUiState(
                enabled = false,
                phase = AutoCapturePhase.DISABLED,
                detectedQuad = result.quad,
                confidence = result.confidence,
                stabilityProgress = 0f
            )
            return false
        }

        if (phase == AutoCapturePhase.CAPTURING) {
            uiState = uiState.copy(
                detectedQuad = result.quad,
                confidence = result.confidence
            )
            return false
        }

        val elapsed = nowMs - lastCaptureAtMs
        if (elapsed < cooldownMs) {
            phase = AutoCapturePhase.COOLDOWN
            stableFrames = 0
            referenceQuad = result.quad
            uiState = AutoCaptureUiState(
                enabled = true,
                phase = AutoCapturePhase.COOLDOWN,
                detectedQuad = result.quad,
                confidence = result.confidence,
                stabilityProgress = 0f
            )
            return false
        }

        val quad = result.quad
        if (quad == null || !quad.isValid() || result.confidence < minConfidence) {
            stableFrames = 0
            referenceQuad = null
            phase = AutoCapturePhase.SEARCHING
            uiState = AutoCaptureUiState(
                enabled = true,
                phase = AutoCapturePhase.SEARCHING,
                detectedQuad = quad,
                confidence = result.confidence,
                stabilityProgress = 0f
            )
            return false
        }

        val ref = referenceQuad
        if (ref == null || maxCornerDistance(ref, quad) > maxCornerDrift) {
            referenceQuad = quad
            stableFrames = 1
            phase = AutoCapturePhase.STABILIZING
            uiState = AutoCaptureUiState(
                enabled = true,
                phase = AutoCapturePhase.STABILIZING,
                detectedQuad = quad,
                confidence = result.confidence,
                stabilityProgress = stableFrames.toFloat() / requiredStableFrames
            )
            return false
        }

        stableFrames++
        val progress = (stableFrames.toFloat() / requiredStableFrames).coerceIn(0f, 1f)
        return if (stableFrames >= requiredStableFrames) {
            phase = AutoCapturePhase.READY
            uiState = AutoCaptureUiState(
                enabled = true,
                phase = AutoCapturePhase.READY,
                detectedQuad = quad,
                confidence = result.confidence,
                stabilityProgress = 1f
            )
            true
        } else {
            phase = AutoCapturePhase.STABILIZING
            uiState = AutoCaptureUiState(
                enabled = true,
                phase = AutoCapturePhase.STABILIZING,
                detectedQuad = quad,
                confidence = result.confidence,
                stabilityProgress = progress
            )
            false
        }
    }

    fun onCaptureStarted() {
        phase = AutoCapturePhase.CAPTURING
        stableFrames = 0
        uiState = uiState.copy(phase = AutoCapturePhase.CAPTURING, stabilityProgress = 0f)
    }

    fun onCaptureFinished(nowMs: Long) {
        lastCaptureAtMs = nowMs
        stableFrames = 0
        referenceQuad = null
        phase = if (enabled) AutoCapturePhase.COOLDOWN else AutoCapturePhase.DISABLED
        uiState = uiState.copy(
            phase = phase,
            stabilityProgress = 0f
        )
    }

    fun onManualCapture(nowMs: Long) {
        lastCaptureAtMs = nowMs
        stableFrames = 0
        referenceQuad = null
        phase = if (enabled) AutoCapturePhase.COOLDOWN else AutoCapturePhase.DISABLED
        uiState = uiState.copy(phase = phase, stabilityProgress = 0f)
    }

    fun reset() {
        stableFrames = 0
        referenceQuad = null
        lastCaptureAtMs = Long.MIN_VALUE / 2
        phase = if (enabled) AutoCapturePhase.SEARCHING else AutoCapturePhase.DISABLED
        uiState = AutoCaptureUiState(enabled = enabled, phase = phase)
    }

    private fun maxCornerDistance(a: Quad, b: Quad): Float {
        val la = a.toList()
        val lb = b.toList()
        var best = 0f
        for (i in 0 until 4) {
            best = max(best, hypot(la[i].x - lb[i].x, la[i].y - lb[i].y))
        }
        return best
    }
}
