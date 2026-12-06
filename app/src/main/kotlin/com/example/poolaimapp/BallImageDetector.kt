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
     * Conservative circular-ball detector for 8 Ball Pool screenshots.
     * A candidate must have ball-like pixels throughout its interior, a
     * circular transition at its edge, and green felt immediately outside.
     */
    fun detect(source: Bitmap): List<DetectedBall> {
        if (source.width < 20 || source.height < 20) return emptyList()

        val maxSide = 1100
        val factor = min(1f, maxSide.toFloat() / max(source.width, source.height))
        val w = max(1, (source.width * factor).toInt())
        val h = max(1, (source.height * factor).toInt())
        val bitmap = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val felt = BooleanArray(pixels.size)
        val ballLike = BooleanArray(pixels.size)
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            val color = pixels[i]
            Color.colorToHSV(color, hsv)
            val saturation = hsv[1]
            val value = hsv[2]
            val red = Color.red(color)
            val green = Color.green(color)
            val blue = Color.blue(color)

            // Table cloth is generally green/teal and has a green-dominant hue.
            felt[i] = hsv[0] in 72f..178f && saturation > 0.16f &&
                green > red * 0.88f && green > blue * 0.78f

            // Ball surfaces: saturated colored paint (including green balls),
            // the bright low-saturation cue/stripe white, or the dark 8-ball.
            val colored = saturation >= 0.34f && value >= 0.16f
            val white = saturation <= 0.30f && value >= 0.70f
            val black = value <= 0.20f
            ballLike[i] = colored || white || black
        }

        val shortSide = min(w, h).toFloat()
        val radii = ArrayList<Int>()
        var radius = max(5, (shortSide * 0.012f).toInt())
        val maxRadius = max(radius, (shortSide * 0.045f).toInt())
        while (radius <= maxRadius) {
            radii.add(radius)
            radius = max(radius + 1, (radius * 1.18f).toInt())
        }

        val angles = 32
        val candidates = ArrayList<ScoredBall>()
        for (r in radii) {
            val step = max(2, (r * 0.28f).toInt())
            val innerOffsets = ArrayList<Pair<Int, Int>>(angles * 3)
            val edgeOffsets = ArrayList<Pair<Int, Int>>(angles)
            val outerOffsets = ArrayList<Pair<Int, Int>>(angles)
            for (i in 0 until angles) {
                val a = 2.0 * Math.PI * i / angles
                val dx = cos(a)
                val dy = sin(a)
                // Three interior rings avoid accepting a small colored spot.
                for (fraction in doubleArrayOf(0.28, 0.52, 0.73)) {
                    innerOffsets.add(Pair((dx * r * fraction).toInt(), (dy * r * fraction).toInt()))
                }
                edgeOffsets.add(Pair((dx * r * 0.91).toInt(), (dy * r * 0.91).toInt()))
                outerOffsets.add(Pair((dx * r * 1.18).toInt(), (dy * r * 1.18).toInt()))
            }

            for (cy in r + 3 until h - r - 3 step step) {
                for (cx in r + 3 until w - r - 3 step step) {
                    var interiorBall = 0
                    for ((dx, dy) in innerOffsets) {
                        if (ballLike[(cy + dy) * w + cx + dx]) interiorBall++
                    }
                    val interiorRatio = interiorBall.toFloat() / innerOffsets.size
                    if (interiorRatio < 0.72f) continue

                    var edgeBall = 0
                    for ((dx, dy) in edgeOffsets) {
                        if (ballLike[(cy + dy) * w + cx + dx]) edgeBall++
                    }
                    val edgeRatio = edgeBall.toFloat() / angles
                    if (edgeRatio < 0.62f) continue

                    var outsideFelt = 0
                    for ((dx, dy) in outerOffsets) {
                        if (felt[(cy + dy) * w + cx + dx]) outsideFelt++
                    }
                    val feltRatio = outsideFelt.toFloat() / angles
                    if (feltRatio < 0.48f) continue

                    // Prefer candidates with a filled ball interior and a felt border.
                    val score = interiorRatio * 0.48f + edgeRatio * 0.22f + feltRatio * 0.30f
                    candidates.add(ScoredBall(cx.toFloat(), cy.toFloat(), r.toFloat(), score))
                }
            }
        }

        // Keep the strongest circle and suppress nearby duplicate detections.
        val accepted = ArrayList<ScoredBall>()
        for (candidate in candidates.sortedByDescending { it.score }) {
            val overlaps = accepted.any { kept ->
                val dx = candidate.x - kept.x
                val dy = candidate.y - kept.y
                val limit = max(kept.radius, candidate.radius) * 0.82f
                dx * dx + dy * dy < limit * limit
            }
            if (!overlaps) accepted.add(candidate)
        }

        val scaleX = source.width.toFloat() / w
        val scaleY = source.height.toFloat() / h
        return accepted.map {
            DetectedBall(
                it.x * scaleX,
                it.y * scaleY,
                it.radius * (scaleX + scaleY) * 0.5f,
                Color.YELLOW
            )
        }.sortedBy { it.x }
    }

    private data class ScoredBall(
        val x: Float,
        val y: Float,
        val radius: Float,
        val score: Float
    )
}
