package com.example.poolaimapp

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class DetectedBall(val x: Float, val y: Float, val radius: Float, val color: Int)

object BallImageDetector {
    /**
     * Finds circular, non-cloth regions surrounded by green table felt.
     * Color is used to separate ball surfaces from felt; circular sampling
     * checks the expected round silhouette instead of connected color blobs.
     */
    fun detect(source: Bitmap): List<DetectedBall> {
        val maxSide = 1100
        val factor = min(1f, maxSide.toFloat() / max(source.width, source.height))
        val w = max(1, (source.width * factor).toInt())
        val h = max(1, (source.height * factor).toInt())
        val bitmap = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val felt = BooleanArray(pixels.size)
        val nonFelt = BooleanArray(pixels.size)
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            Color.colorToHSV(pixels[i], hsv)
            val hue = hsv[0]
            val saturation = hsv[1]
            val value = hsv[2]
            // Green and blue-green felt, including darker shaded table areas.
            val isFelt = hue in 72f..178f && saturation > 0.16f &&
                Color.green(pixels[i]) > Color.red(pixels[i]) * 0.88f
            felt[i] = isFelt
            // Balls may be saturated, white, yellow or almost black.
            nonFelt[i] = !isFelt && (saturation > 0.20f || value > 0.70f || value < 0.19f)
        }

        val shortSide = min(w, h).toFloat()
        val radii = ArrayList<Int>()
        var radius = max(5, (shortSide * 0.012f).toInt())
        val maxRadius = max(radius, (shortSide * 0.047f).toInt())
        while (radius <= maxRadius) {
            radii.add(radius)
            radius = max(radius + 1, (radius * 1.22f).toInt())
        }

        val innerAngles = 32
        val outerAngles = 20
        val candidates = ArrayList<ScoredBall>()

        for (r in radii) {
            val step = max(3, (r * 0.48f).toInt())
            val innerOffsets = ArrayList<Pair<Int, Int>>(innerAngles)
            val outerOffsets = ArrayList<Pair<Int, Int>>(outerAngles)
            for (i in 0 until innerAngles) {
                val a = 2.0 * Math.PI * i / innerAngles
                innerOffsets.add(Pair((cos(a) * r * 0.70).toInt(), (sin(a) * r * 0.70).toInt()))
            }
            for (i in 0 until outerAngles) {
                val a = 2.0 * Math.PI * (i + 0.5) / outerAngles
                outerOffsets.add(Pair((cos(a) * r * 1.16).toInt(), (sin(a) * r * 1.16).toInt()))
            }

            for (cy in r + 2 until h - r - 2 step step) {
                for (cx in r + 2 until w - r - 2 step step) {
                    var inside = 0
                    for ((dx, dy) in innerOffsets) {
                        if (nonFelt[(cy + dy) * w + cx + dx]) inside++
                    }
                    val insideRatio = inside.toFloat() / innerAngles
                    if (insideRatio < 0.66f) continue

                    var outsideFelt = 0
                    for ((dx, dy) in outerOffsets) {
                        if (felt[(cy + dy) * w + cx + dx]) outsideFelt++
                    }
                    val feltRatio = outsideFelt.toFloat() / outerAngles
                    if (feltRatio < 0.34f) continue

                    // Require the sampled interior to be substantially less green than its border.
                    val score = insideRatio * 0.62f + feltRatio * 0.38f
                    if (score < 0.72f) continue
                    candidates.add(ScoredBall(cx.toFloat(), cy.toFloat(), r.toFloat(), score))
                }
            }
        }

        // Non-maximum suppression: retain one best circle for each physical ball.
        val accepted = ArrayList<ScoredBall>()
        for (candidate in candidates.sortedByDescending { it.score }) {
            val overlaps = accepted.any { kept ->
                val dx = candidate.x - kept.x
                val dy = candidate.y - kept.y
                val distance = max(kept.radius, candidate.radius) * 0.78f
                dx * dx + dy * dy < distance * distance
            }
            if (!overlaps) accepted.add(candidate)
        }

        val scaleX = source.width.toFloat() / w
        val scaleY = source.height.toFloat() / h
        val scale = (scaleX + scaleY) * 0.5f
        return accepted.map {
            DetectedBall(it.x * scaleX, it.y * scaleY, it.radius * scale, Color.YELLOW)
        }.sortedBy { it.x }
    }

    private data class ScoredBall(
        val x: Float,
        val y: Float,
        val radius: Float,
        val score: Float
    )
}
