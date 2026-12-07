package com.example.poolaimapp

import kotlin.math.hypot
import kotlin.math.max

/**
 * Maintains a short temporal model of the table instead of planning each
 * screenshot as an unrelated scene. Identity is accepted only from a printed
 * number or a confidently white cue-ball observation; color never invents IDs.
 */
data class TrackedTableFrame(
    val detections: List<DetectedBall>,
    val movingBallCount: Int,
    val settledFrames: Int,
    val isSettled: Boolean
)

class PoolGameStateTracker(
    private val requiredSettledFrames: Int = 3,
    private val maxMissingFrames: Int = 2,
    private val movementRadiusFraction: Float = 0.30f
) {
    private data class Track(
        var detection: DetectedBall,
        var missingFrames: Int = 0,
        var moving: Boolean = false
    )

    private val tracks = linkedMapOf<Int, Track>()
    private var settledFrames = 0

    init {
        require(requiredSettledFrames >= 1)
        require(maxMissingFrames >= 0)
        require(movementRadiusFraction > 0f)
    }

    @Synchronized
    fun update(observations: List<DetectedBall>): TrackedTableFrame {
        val identified = observations.mapNotNull { item ->
            val id = when {
                (item.colorName == "أبيض" && item.confidence >= 0.75f) || item.group == BallGroup.CUE -> 0
                item.number != null && item.number in 1..15 -> item.number
                else -> null
            } ?: return@mapNotNull null
            id to item
        }.groupBy { it.first }.mapNotNull { (id, values) ->
            values.maxByOrNull { it.second.confidence }?.let { id to it.second }
        }

        tracks.values.forEach { it.missingFrames++ }
        var movingCount = 0

        for ((id, observed) in identified) {
            val previous = tracks[id]
            if (previous == null) {
                tracks[id] = Track(observed.copy(number = if (id == 0) null else id))
                continue
            }

            val old = previous.detection
            val displacement = hypot(observed.x - old.x, observed.y - old.y)
            val threshold = max(2f, old.radius * movementRadiusFraction)
            val moving = displacement > threshold
            previous.moving = moving
            previous.missingFrames = 0

            // Follow moving balls quickly; damp detector jitter while stationary.
            val alpha = if (moving) 0.72f else 0.28f
            previous.detection = observed.copy(
                x = old.x + (observed.x - old.x) * alpha,
                y = old.y + (observed.y - old.y) * alpha,
                radius = old.radius + (observed.radius - old.radius) * 0.25f,
                number = if (id == 0) null else id
            )
            if (moving) movingCount++
        }

        val iterator = tracks.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.missingFrames > maxMissingFrames) iterator.remove()
        }

        val anyMoving = tracks.values.any { it.moving }
        val hasUnobservedTracks = tracks.values.any { it.missingFrames > 0 }
        if (anyMoving || movingCount > 0 || hasUnobservedTracks) settledFrames = 0 else settledFrames++

        // Keep the last known position visible during the configured short
        // detector dropout window. Previously this filtered to missingFrames == 0,
        // making every one-frame recognition miss erase the overlay immediately.
        val visible = tracks.values
            .filter { it.missingFrames <= maxMissingFrames }
            .map { it.detection }

        return TrackedTableFrame(
            detections = visible,
            movingBallCount = movingCount,
            settledFrames = settledFrames,
            isSettled = settledFrames >= requiredSettledFrames && !hasUnobservedTracks
        )
    }

    @Synchronized
    fun reset() {
        tracks.clear()
        settledFrames = 0
    }
}
