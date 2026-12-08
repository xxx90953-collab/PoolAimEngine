package com.example.poolaimapp

import kotlin.math.max
import kotlin.math.min

/**
 * Converts only visually numbered balls (and a visually white cue ball) into
 * physics inputs. Unknown detections are never assigned invented numbers.
 *
 * The first table rectangle is a provisional screenshot-space estimate. It
 * must be replaced by table-rail/pocket vision before routes are considered
 * calibrated or game-accurate.
 */
object AutomaticShotInputFactory {
    data class Input(
        val geometry: TableGeometry,
        val balls: List<PoolBall>,
        val acceptedDetections: List<DetectedBall>
    )

    fun create(
        detections: List<DetectedBall>,
        imageWidth: Int,
        imageHeight: Int,
        mode: PoolGameMode,
        detectedBounds: TableBounds?
    ): Input? {
        if (imageWidth <= 0 || imageHeight <= 0) return null

        val identified = detections.mapNotNull { detection ->
            val number = when {
                detection.group == BallGroup.CUE || detection.colorName == "أبيض" -> 0
                detection.number != null &&
                    (mode == PoolGameMode.EIGHT_BALL && detection.number in 1..15 ||
                     mode == PoolGameMode.NINE_BALL && detection.number in 1..9) -> detection.number
                else -> null
            } ?: return@mapNotNull null

            val group = if (number == 0) BallGroup.CUE else PoolBall.groupFor(number, mode)
            val scale = max(imageWidth, imageHeight).toFloat()
            val normalized = TablePoint(
                detection.x / scale,
                detection.y / scale
            )
            Triple(
                PoolBall(number, normalized, detection.radius / scale, group),
                detection,
                detection.confidence
            )
        }.sortedByDescending { it.third }

        // Keep one observation per ball number; prefer the strongest OCR/color result.
        val unique = identified.distinctBy { it.first.number }
        val cue = unique.firstOrNull { it.first.isCueBall } ?: return null
        val objects = unique.filter { it.first.isTargetBall }
        if (objects.isEmpty()) return null

        // Unknown balls are kept as collision-only obstacles (number = -1).
        // They can block a route but are never offered as legal shot targets.
        val anonymous = detections.filter { detection ->
            detection.number == null &&
                detection.group != BallGroup.CUE &&
                detection.colorName != "أبيض"
        }.mapIndexed { index, detection ->
            val scale = max(imageWidth, imageHeight).toFloat()
            PoolBall(
                number = -index - 1,
                position = TablePoint(detection.x / scale, detection.y / scale),
                radius = detection.radius / scale,
                group = BallGroup.NONE
            )
        }

        val allBalls = listOf(cue.first) + objects.map { it.first } + anonymous
        val radius = allBalls.map { it.radius }.sorted().let { it[it.size / 2] }
        // Never infer table rails from screen percentages. Suppress shot planning
        // whenever visual table calibration is unavailable or the cue ball is outside it.
        val bounds = detectedBounds ?: return null
        if (!bounds.containsCenter(cue.first.position, cue.first.radius)) return null
        val geometry = TableGeometry.rectangularSixPocket(bounds, max(radius, 0.001f))

        return Input(
            geometry = geometry,
            balls = allBalls,
            acceptedDetections = unique.map { it.second }
        )
    }
}
