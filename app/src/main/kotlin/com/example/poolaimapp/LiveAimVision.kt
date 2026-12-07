package com.example.poolaimapp

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Direction inferred from the visible guide/stick line in a captured game frame. */
data class AimDirection(val angleRadians: Float, val confidence: Float)

/**
 * Circular temporal filter for frame-to-frame aim estimates. It suppresses
 * one-frame texture noise while allowing deliberate, high-confidence turns.
 */
class AimDirectionStabilizer(private val smoothing: Float = 0.62f) {
    private var previous: AimDirection? = null

    init { require(smoothing in 0f..1f) }

    @Synchronized
    fun update(current: AimDirection?): AimDirection? {
        if (current == null) return previous?.takeIf { it.confidence >= 0.42f }
        val old = previous
        if (old == null || current.confidence >= 0.82f) {
            previous = current
            return current
        }
        val delta = wrappedAngle(current.angleRadians - old.angleRadians)
        // Reject abrupt low-confidence changes; they usually come from table texture.
        if (kotlin.math.abs(delta) > 1.35f && current.confidence < 0.70f) {
            val decayed = old.copy(confidence = old.confidence * 0.88f)
            previous = decayed
            return decayed.takeIf { it.confidence >= 0.42f }
        }
        val alpha = (smoothing * current.confidence.coerceIn(0.2f, 1f)).coerceIn(0.12f, 0.82f)
        val angle = old.angleRadians + delta * alpha
        val confidence = (old.confidence * (1f - alpha) + current.confidence * alpha)
            .coerceIn(0f, 1f)
        return AimDirection(angle, confidence).also { previous = it }
    }

    @Synchronized
    fun reset() { previous = null }

    private fun wrappedAngle(value: Float): Float {
        val full = (2.0 * PI).toFloat()
        var result = value % full
        if (result > PI) result -= full
        if (result < -PI) result += full
        return result
    }
}

/** Current user-aim projection. Coordinates are normalized by max(imageWidth,imageHeight). */
data class LiveAimProjection(
    val aimLine: List<TablePoint>,
    val targetLine: List<TablePoint>,
    val cueAfterLine: List<TablePoint>,
    val impactPoint: TablePoint,
    val targetNumber: Int?,
    val confidence: Float
)

/**
 * Lightweight visual line inference. It searches around the cue ball for a
 * continuous, high-contrast thin line and rejects ambiguous/weak directions.
 * It is a vision heuristic, not a trained neural network.
 */
object CueAimLineDetector {
    fun detect(bitmap: Bitmap, detections: List<DetectedBall>): AimDirection? {
        val cue = detections.firstOrNull {
            it.group == BallGroup.CUE || (it.colorName == "أبيض" && it.confidence >= 0.65f)
        } ?: return null
        val radius = cue.radius.coerceAtLeast(3f)
        val angles = 120
        val scores = ArrayList<Pair<Float, Float>>(angles)
        for (i in 0 until angles) {
            val angle = (2.0 * PI * i / angles).toFloat()
            val dx = cos(angle)
            val dy = sin(angle)
            val boundaryDistance = min(
                if (dx > 0f) (bitmap.width - 1f - cue.x) / dx
                else if (dx < 0f) (1f - cue.x) / dx else Float.MAX_VALUE,
                if (dy > 0f) (bitmap.height - 1f - cue.y) / dy
                else if (dy < 0f) (1f - cue.y) / dy else Float.MAX_VALUE
            )
            val maxDistance = min(radius * 18f, boundaryDistance)
            // Do not extend rays artificially beyond the bitmap edge: clamping
            // would repeat edge pixels and create false high-contrast evidence.
            if (maxDistance < radius * 3.5f) continue

            var contrastSum = 0f
            var valid = 0
            var samples = 0
            for (step in 0 until 12) {
                val distance = radius * (2.0f + step * 1.25f)
                if (distance > maxDistance) break
                val x = (cue.x + dx * distance).toInt()
                val y = (cue.y + dy * distance).toInt()
                val px = -dy
                val py = dx
                val cx = x.coerceIn(1, bitmap.width - 2)
                val cy = y.coerceIn(1, bitmap.height - 2)
                val center = bitmap.getPixel(cx, cy)
                val sideA = bitmap.getPixel(
                    (cx + px * radius * 0.34f).toInt().coerceIn(0, bitmap.width - 1),
                    (cy + py * radius * 0.34f).toInt().coerceIn(0, bitmap.height - 1)
                )
                val sideB = bitmap.getPixel(
                    (cx - px * radius * 0.34f).toInt().coerceIn(0, bitmap.width - 1),
                    (cy - py * radius * 0.34f).toInt().coerceIn(0, bitmap.height - 1)
                )
                val contrast = (rgbDistance(center, sideA) + rgbDistance(center, sideB)) * 0.5f
                val normalized = (contrast / 441.7f).coerceIn(0f, 1f)
                contrastSum += normalized
                if (normalized > 0.12f) valid++
                samples++
            }
            if (samples >= 7) {
                val coverage = valid.toFloat() / samples
                val meanContrast = contrastSum / samples
                // Continuity matters more than a single bright pixel.
                scores += angle to (meanContrast * 0.45f + coverage * 0.55f)
            }
        }
        val ranked = scores.sortedByDescending { it.second }
        val best = ranked.firstOrNull() ?: return null
        val secondDistinct = ranked.firstOrNull {
            angularDistance(it.first, best.first) > (12f * PI.toFloat() / 180f)
        } ?: return null
        val margin = best.second - secondDistinct.second
        val confidence = (best.second * 0.75f + margin * 1.5f).coerceIn(0f, 1f)
        if (best.second < 0.25f || margin < 0.025f || confidence < 0.28f) return null
        return AimDirection(best.first, confidence)
    }

    private fun rgbDistance(a: Int, b: Int): Float {
        val dr = (Color.red(a) - Color.red(b)).toFloat()
        val dg = (Color.green(a) - Color.green(b)).toFloat()
        val db = (Color.blue(a) - Color.blue(b)).toFloat()
        return hypot(hypot(dr, dg), db)
    }

    private fun angularDistance(a: Float, b: Float): Float {
        val full = 2f * PI.toFloat()
        val d = kotlin.math.abs(a - b) % full
        return min(d, full - d)
    }
}

/** Projects the selected aim direction through first contact and both post-impact paths. */
object LiveAimProjectionEngine {
    fun project(
        detections: List<DetectedBall>,
        direction: AimDirection,
        imageWidth: Int,
        imageHeight: Int
    ): LiveAimProjection? {
        if (imageWidth <= 0 || imageHeight <= 0) return null
        val cue = detections.firstOrNull {
            it.group == BallGroup.CUE || (it.colorName == "أبيض" && it.confidence >= 0.65f)
        } ?: return null
        val scale = max(imageWidth, imageHeight).toFloat()
        val radius = cue.radius / scale
        val origin = TablePoint(cue.x / scale, cue.y / scale)
        val dx = cos(direction.angleRadians)
        val dy = sin(direction.angleRadians)
        val objects = detections.filterNot { it === cue || it.group == BallGroup.CUE ||
            (it.colorName == "أبيض" && it.confidence >= 0.65f) }

        data class Hit(val ball: DetectedBall, val distance: Float, val nx: Float, val ny: Float)
        val hit = objects.mapNotNull { ball ->
            val bx = ball.x / scale - origin.x
            val by = ball.y / scale - origin.y
            val combined = radius + ball.radius / scale
            val along = bx * dx + by * dy
            val perpendicular2 = bx * bx + by * by - along * along
            val discriminant = combined * combined - perpendicular2
            if (along <= 0f || discriminant < 0f) null
            else {
                val distance = along - kotlin.math.sqrt(discriminant)
                if (distance <= 0f) null else Hit(ball, distance, bx, by)
            }
        }.minByOrNull { it.distance } ?: return null

        val targetX = hit.ball.x / scale
        val targetY = hit.ball.y / scale
        val targetRadius = hit.ball.radius / scale
        val centerDistance = hypot(hit.nx, hit.ny).coerceAtLeast(0.00001f)
        val nx = hit.nx / centerDistance
        val ny = hit.ny / centerDistance
        val ghost = TablePoint(targetX - nx * (radius + targetRadius), targetY - ny * (radius + targetRadius))
        val impact = TablePoint(origin.x + dx * hit.distance, origin.y + dy * hit.distance)

        val left = 0.035f * imageWidth / scale
        val right = 0.965f * imageWidth / scale
        val top = 0.075f * imageHeight / scale
        val bottom = 0.925f * imageHeight / scale
        val targetEnd = rayToBounds(targetX, targetY, nx, ny, left, top, right, bottom, targetRadius)
        // Equal-mass collision approximation: cue-ball velocity retains the tangent component.
        val dot = dx * nx + dy * ny
        val cueVx = dx - dot * nx
        val cueVy = dy - dot * ny
        val cueEnd = if (hypot(cueVx, cueVy) > 0.08f) {
            rayToBounds(impact.x, impact.y, cueVx, cueVy, left, top, right, bottom, radius)
        } else impact

        return LiveAimProjection(
            aimLine = listOf(origin, ghost),
            targetLine = listOf(TablePoint(targetX, targetY), targetEnd),
            cueAfterLine = listOf(impact, cueEnd),
            impactPoint = impact,
            targetNumber = hit.ball.number,
            confidence = direction.confidence
        )
    }

    private fun rayToBounds(
        x: Float, y: Float, dx: Float, dy: Float,
        left: Float, top: Float, right: Float, bottom: Float, radius: Float
    ): TablePoint {
        val candidates = mutableListOf<Float>()
        if (dx > 0.00001f) candidates += (right - radius - x) / dx
        if (dx < -0.00001f) candidates += (left + radius - x) / dx
        if (dy > 0.00001f) candidates += (bottom - radius - y) / dy
        if (dy < -0.00001f) candidates += (top + radius - y) / dy
        val t = candidates.filter { it > 0f }.minOrNull() ?: 0f
        return TablePoint(x + dx * t, y + dy * t)
    }
}
