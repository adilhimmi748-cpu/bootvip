package com.bootvip.input

import kotlin.math.abs

/**
 * Synchronizes YOLO detections with an accessibility/assist action inside
 * YOUR OWN game's input layer.
 *
 * This class does NOT inject Android-wide touch events and does not control
 * other apps. Connect onTargetUpdate to your game's own input/controller API.
 */
data class YoloDetection(
    val centerX: Float,       // normalized 0f..1f within the game frame
    val centerY: Float,       // normalized 0f..1f within the game frame
    val confidence: Float,
    val classId: Int,
    val capturedAtMs: Long
)

class YoloTouchSync(
    private val minConfidence: Float = 0.60f,
    private val maxDetectionAgeMs: Long = 250L,
    private val smoothing: Float = 0.45f,
    private val maxUpdateIntervalMs: Long = 16L,
    private val allowedClassIds: Set<Int> = setOf(0, 1),
    private val onTargetUpdate: (xPx: Float, yPx: Float) -> Unit,
    private val onTargetLost: () -> Unit
) {
    private var assistHeld = false
    private var frameWidth = 0
    private var frameHeight = 0
    private var lastUpdateMs = 0L
    private var filteredX: Float? = null
    private var filteredY: Float? = null

    @Synchronized
    fun setFrameSize(width: Int, height: Int) {
        require(width > 0 && height > 0) { "Frame dimensions must be positive" }
        frameWidth = width
        frameHeight = height
        resetFilter()
    }

    /** Call true on the user's press-down and false on release. */
    @Synchronized
    fun setAssistHeld(held: Boolean) {
        assistHeld = held
        if (!held) {
            resetFilter()
            onTargetLost()
        }
    }

    /**
     * Pass the current YOLO detections once per processed frame.
     * Coordinates are normalized relative to the same frame dimensions.
     */
    @Synchronized
    fun onDetections(detections: List<YoloDetection>, nowMs: Long) {
        if (!assistHeld || frameWidth <= 0 || frameHeight <= 0) return

        val target = detections
            .asSequence()
            .filter {
                it.confidence >= minConfidence &&
                it.classId in allowedClassIds &&
                nowMs >= it.capturedAtMs &&
                nowMs - it.capturedAtMs <= maxDetectionAgeMs &&
                it.centerX in 0f..1f &&
                it.centerY in 0f..1f
            }
            // Highest-confidence valid detection is selected.
            .maxByOrNull { it.confidence }

        if (target == null) {
            resetFilter()
            onTargetLost()
            return
        }

        if (nowMs - lastUpdateMs < maxUpdateIntervalMs) return
        lastUpdateMs = nowMs

        val rawX = target.centerX * frameWidth
        val rawY = target.centerY * frameHeight

        val oldX = filteredX
        val oldY = filteredY
        val nextX = if (oldX == null) rawX
                    else oldX + smoothing.coerceIn(0.05f, 1f) * (rawX - oldX)
        val nextY = if (oldY == null) rawY
                    else oldY + smoothing.coerceIn(0.05f, 1f) * (rawY - oldY)

        filteredX = nextX
        filteredY = nextY
        onTargetUpdate(nextX, nextY)
    }

    @Synchronized
    fun reset() {
        assistHeld = false
        resetFilter()
        onTargetLost()
    }

    private fun resetFilter() {
        filteredX = null
        filteredY = null
        lastUpdateMs = 0L
    }
}
