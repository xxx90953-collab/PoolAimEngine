package com.example.poolaimapp

import kotlin.math.hypot
import kotlin.math.max

/**
 * Temporal association for visible pool-ball candidates.
 *
 * A ball may be tracked before OCR can read its number. Anonymous tracks are
 * used only for drawing/stability; they are never passed to the shot planner
 * as identified game balls. A later confident observation promotes the nearby
 * anonymous track to its confirmed ball identity.
 */
data class TrackedTableFrame(
    val detections: List<DetectedBall>,
    val identifiedDetections: List<DetectedBall>,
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

    // Non-negative keys are confirmed identities (0 = cue ball, 1..15 = balls).
    // Negative keys are temporary anonymous visual tracks.
    private val tracks = linkedMapOf<Int, Track>()
    private var nextAnonymousId = -1
    private var settledFrames = 0

    init {
        require(requiredSettledFrames >= 1)
        require(maxMissingFrames >= 0)
        require(movementRadiusFraction > 0f)
    }

    @Synchronized
    fun update(observations: List<DetectedBall>): TrackedTableFrame {
        tracks.values.forEach { it.missingFrames++ }
        val updatedKeys = mutableSetOf<Int>()
        var movingCount = 0

        val identified = observations.mapNotNull { item ->
            val id = when {
                (item.colorName == "أبيض" && item.confidence >= 0.75f) ||
                    item.group == BallGroup.CUE -> 0
                item.number != null && item.number in 1..15 -> item.number
                else -> null
            } ?: return@mapNotNull null
            id to item
        }.groupBy { it.first }.mapNotNull { (id, values) ->
            values.maxByOrNull { it.second.confidence }?.let { id to it.second }
        }

        // First update observations with a trustworthy identity.
        for ((id, observed) in identified) {
            var track = tracks[id]
            if (track == null) {
                val anonymous = nearestTrack(observed, updatedKeys, anonymousOnly = true)
                if (anonymous != null) {
                    track = tracks.remove(anonymous.key)
                    if (track != null) tracks[id] = track
                }
            }
            if (track == null) {
                track = Track(observed.copy(number = if (id == 0) null else id))
                tracks[id] = track
            } else {
                updateTrack(track, observed, id)
            }
            track.detection = track.detection.copy(number = if (id == 0) null else id)
            updatedKeys.add(id)
            if (track.moving) movingCount++
        }

        // Keep detections without readable numbers as anonymous visual tracks.
        // They remain useful for the overlay, but cannot become planner inputs.
        val anonymousObservations = observations.filter { item ->
            val isCue = (item.colorName == "أبيض" && item.confidence >= 0.75f) ||
                item.group == BallGroup.CUE
            !isCue && (item.number == null || item.number !in 1..15)
        }.sortedByDescending { it.confidence }

        for (observed in anonymousObservations) {
            val match = nearestTrack(observed, updatedKeys, anonymousOnly = false)
            val key: Int
            val track: Track
            if (match != null) {
                key = match.key
                track = match.track
                updateTrack(track, observed, if (key >= 0) key else null)
            } else {
                key = nextAnonymousId--
                track = Track(observed.copy(number = null))
                tracks[key] = track
            }
            updatedKeys.add(key)
            if (track.moving) movingCount++
        }

        val iterator = tracks.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.missingFrames > maxMissingFrames) iterator.remove()
        }

        val hasUnobservedTracks = tracks.values.any { it.missingFrames > 0 }
        val anyMoving = tracks.values.any { it.moving }
        if (anyMoving || movingCount > 0 || hasUnobservedTracks) {
            settledFrames = 0
        } else {
            settledFrames++
        }

        val visibleTracks = tracks.entries
            .filter { it.value.missingFrames <= maxMissingFrames }
        val visible = visibleTracks.map { it.value.detection }
        val identifiedVisible = visibleTracks
            .filter { it.key >= 0 && it.value.missingFrames == 0 }
            .map { it.value.detection }

        return TrackedTableFrame(
            detections = visible,
            identifiedDetections = identifiedVisible,
            movingBallCount = movingCount,
            settledFrames = settledFrames,
            isSettled = settledFrames >= requiredSettledFrames && !hasUnobservedTracks
        )
    }

    private data class TrackMatch(val key: Int, val track: Track)

    private fun nearestTrack(
        observed: DetectedBall,
        excludedKeys: Set<Int>,
        anonymousOnly: Boolean
    ): TrackMatch? {
        val maxDistance = max(18f, observed.radius * 2.2f)
        return tracks.entries
            .asSequence()
            .filter { (key, _) -> key !in excludedKeys && (!anonymousOnly || key < 0) }
            .map { (key, track) ->
                val distance = hypot(
                    observed.x - track.detection.x,
                    observed.y - track.detection.y
                )
                TrackMatch(key, track) to distance
            }
            .filter { it.second <= maxDistance }
            .minByOrNull { it.second }
            ?.first
    }

    private fun updateTrack(track: Track, observed: DetectedBall, confirmedId: Int?) {
        val old = track.detection
        val displacement = hypot(observed.x - old.x, observed.y - old.y)
        val threshold = max(3f, old.radius * movementRadiusFraction)
        val moving = displacement > threshold
        track.moving = moving
        track.missingFrames = 0

        // Follow real movement quickly; damp small detector jitter.
        val alpha = if (moving) 0.72f else 0.28f
        track.detection = observed.copy(
            x = old.x + (observed.x - old.x) * alpha,
            y = old.y + (observed.y - old.y) * alpha,
            radius = old.radius + (observed.radius - old.radius) * 0.25f,
            number = when {
                confirmedId == 0 -> null
                confirmedId != null -> confirmedId
                old.number != null -> old.number
                else -> null
            },
            group = if (confirmedId == 0) BallGroup.CUE else
                if (confirmedId != null) observed.group else
                    if (old.group != BallGroup.NONE) old.group else observed.group
        )
    }

    @Synchronized
    fun reset() {
        tracks.clear()
        nextAnonymousId = -1
        settledFrames = 0
    }
}
