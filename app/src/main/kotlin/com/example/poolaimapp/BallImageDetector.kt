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
     * circular transition at its edge, and the table-cloth color immediately outside.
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

            // The standard 8 Ball Pool table uses blue/cyan felt.
            // Some alternate tables use green felt, so support both while
            // avoiding saturated royal-blue balls (which have little green).
            val blueCyanFelt = hsv[0] in 175f..215f && saturation in 0.12f..0.78f &&
                green > red * 1.18f && blue > red * 1.38f &&
                green > blue * 0.48f
            val greenFelt = hsv[0] in 72f..178f && saturation > 0.16f &&
                green > red * 0.88f && green > blue * 0.78f
            felt[i] = blueCyanFelt || greenFelt

            // Ball surfaces: saturated colored paint (including green balls),
            // the bright low-saturation cue/stripe white, or the dark 8-ball.
            val colored = saturation >= 0.34f && value >= 0.16f
            val white = saturation <= 0.30f && value >= 0.70f
            val black = value <= 0.20f
            ballLike[i] = !felt[i] && (colored || white || black)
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
            val detectedColor = classifyBallColor(pixels, w, h, it.x.toInt(), it.y.toInt(), it.radius)
            DetectedBall(
                it.x * scaleX,
                it.y * scaleY,
                it.radius * (scaleX + scaleY) * 0.5f,
                detectedColor
            )
        }.sortedBy { it.x }
    }


    /**
     * 8 Ball Pool palette reference:
     * 1/9 yellow, 2/10 blue, 3/11 red, 4/12 purple,
     * 5/13 orange, 6/14 green, 7/15 dark maroon, 8 black;
     * striped balls contain both white and their group color.
     * This returns the closest visible base color for the overlay.
     */
    private fun classifyBallColor(
        pixels: IntArray, width: Int, height: Int, cx: Int, cy: Int, radius: Float
    ): Int {
        val hsv = FloatArray(3)
        val counts = IntArray(7) // yellow, blue, red, purple, orange, green, maroon
        var whiteCount = 0
        var darkCount = 0
        val sampleRadius = max(2, (radius * 0.62f).toInt())
        val r2 = sampleRadius * sampleRadius
        for (dy in -sampleRadius..sampleRadius) {
            for (dx in -sampleRadius..sampleRadius) {
                if (dx * dx + dy * dy > r2) continue
                val x = cx + dx
                val y = cy + dy
                if (x !in 0 until width || y !in 0 until height) continue
                val c = pixels[y * width + x]
                Color.colorToHSV(c, hsv)
                val hue = hsv[0]
                val sat = hsv[1]
                val value = hsv[2]
                if (sat < 0.28f && value > 0.72f) whiteCount++
                if (value < 0.20f) darkCount++
                if (sat < 0.34f || value < 0.18f) continue
                when {
                    hue < 14f || hue >= 345f -> {
                        if (value < 0.58f) counts[6]++ else counts[2]++
                    }
                    hue < 38f -> counts[4]++
                    hue < 68f -> counts[0]++
                    hue < 175f -> counts[5]++
                    hue < 255f -> counts[1]++
                    hue < 325f -> counts[3]++
                    else -> counts[2]++
                }
            }
        }
        val best = counts.indices.maxByOrNull { counts[it] } ?: 0
        val bestCount = counts[best]
        if (darkCount > bestCount && darkCount > whiteCount) return Color.BLACK
        if (bestCount == 0) return Color.WHITE
        return when (best) {
            0 -> Color.rgb(245, 190, 35)       // yellow 1/9
            1 -> Color.rgb(35, 105, 220)       // blue 2/10
            2 -> Color.rgb(205, 45, 45)        // red 3/11
            3 -> Color.rgb(130, 65, 175)       // purple 4/12
            4 -> Color.rgb(235, 125, 35)       // orange 5/13
            5 -> Color.rgb(35, 145, 75)        // green 6/14
            else -> Color.rgb(115, 45, 40)     // maroon 7/15
        }
    }

    private data class ScoredBall(
        val x: Float,
        val y: Float,
        val radius: Float,
        val score: Float
    )
}
