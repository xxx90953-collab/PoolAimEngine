package com.example.poolaimapp

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class DetectedBall(
    val x: Float,
    val y: Float,
    val radius: Float,
    val color: Int,
    val number: Int? = null,
    val group: BallGroup = BallGroup.NONE,
    val colorName: String = "غير معروف",
    val confidence: Float = 0f
)

object BallImageDetector {
    /**
     * Conservative circular-ball detector for 8 Ball Pool screenshots.
     * A candidate is scored from its circular silhouette and color transition.
     * Detection deliberately does not depend on table-cloth hue or color.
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

        val ballLike = BooleanArray(pixels.size)
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            val color = pixels[i]
            Color.colorToHSV(color, hsv)
            val saturation = hsv[1]
            val value = hsv[2]
            // Broad ball-surface classes only. Table color is intentionally
            // not classified or excluded; the circular boundary is checked below.
            val colored = saturation >= 0.34f && value >= 0.16f
            val white = saturation <= 0.30f && value >= 0.70f
            val black = value <= 0.20f
            ballLike[i] = colored || white || black
        }

        val shortSide = min(w, h).toFloat()
        val radii = ArrayList<Int>()
        var radius = max(5, (shortSide * 0.010f).toInt())
        // Pool balls occupy a narrow, predictable size band relative to the short screen side.
        // Larger circles are usually HUD controls or decorative UI, not balls.
        val maxRadius = max(radius, (shortSide * 0.028f).toInt())
        while (radius <= maxRadius) {
            radii.add(radius)
            radius = max(radius + 1, (radius * 1.18f).toInt())
        }

        // 8 Ball Pool keeps the table in the central play area. Ignore the
        // top/bottom HUD and side controls before looking for circular balls.
        // The bounds are proportional to the captured display and do not use
        // the cloth hue, so different table themes remain supported.
        val roiLeft = (w * 0.035f).toInt()
        val roiRight = (w * 0.965f).toInt()
        val roiTop = (h * 0.19f).toInt()
        val roiBottom = (h * 0.81f).toInt()

        val angles = 32
        val candidates = ArrayList<ScoredBall>()
        for (r in radii) {
            val step = max(2, (r * 0.28f).toInt())
            val innerOffsets = ArrayList<Pair<Int, Int>>(angles * 3)
            val edgeOffsets = ArrayList<Pair<Int, Int>>(angles)
            val innerBoundaryOffsets = ArrayList<Pair<Int, Int>>(angles)
            val outerBoundaryOffsets = ArrayList<Pair<Int, Int>>(angles)
            for (i in 0 until angles) {
                val a = 2.0 * Math.PI * i / angles
                val dx = cos(a)
                val dy = sin(a)
                // Three interior rings avoid accepting a small colored spot.
                for (fraction in doubleArrayOf(0.28, 0.52, 0.73)) {
                    innerOffsets.add(Pair((dx * r * fraction).toInt(), (dy * r * fraction).toInt()))
                }
                edgeOffsets.add(Pair((dx * r * 0.91).toInt(), (dy * r * 0.91).toInt()))
                innerBoundaryOffsets.add(Pair((dx * r * 0.82).toInt(), (dy * r * 0.82).toInt()))
                outerBoundaryOffsets.add(Pair((dx * r * 1.16).toInt(), (dy * r * 1.16).toInt()))
            }

            val scanTop = max(r + 3, roiTop + r)
            val scanBottom = min(h - r - 3, roiBottom - r)
            val scanLeft = max(r + 3, roiLeft + r)
            val scanRight = min(w - r - 3, roiRight - r)
            for (cy in scanTop until scanBottom step step) {
                for (cx in scanLeft until scanRight step step) {
                    var interiorBall = 0
                    for ((dx, dy) in innerOffsets) {
                        if (ballLike[(cy + dy) * w + cx + dx]) interiorBall++
                    }
                    val interiorRatio = interiorBall.toFloat() / innerOffsets.size
                    if (interiorRatio < 0.84f) continue

                    var edgeBall = 0
                    for ((dx, dy) in edgeOffsets) {
                        if (ballLike[(cy + dy) * w + cx + dx]) edgeBall++
                    }
                    val edgeRatio = edgeBall.toFloat() / angles
                    if (edgeRatio < 0.72f) continue

                    // Measure the color jump across the proposed circular rim.
                    // This works on blue, green, red, or other table surfaces.
                    var strongBoundary = 0
                    for (i in 0 until angles) {
                        val (ix, iy) = innerBoundaryOffsets[i]
                        val (ox, oy) = outerBoundaryOffsets[i]
                        val inside = pixels[(cy + iy) * w + cx + ix]
                        val outside = pixels[(cy + oy) * w + cx + ox]
                        val dr = Color.red(inside) - Color.red(outside)
                        val dg = Color.green(inside) - Color.green(outside)
                        val db = Color.blue(inside) - Color.blue(outside)
                        val distance = kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble())
                        if (distance >= 42.0) strongBoundary++
                    }
                    val boundaryRatio = strongBoundary.toFloat() / angles
                    if (boundaryRatio < 0.68f) continue

                    // Favor a filled interior, a visible circular rim, and a
                    // consistent color transition; never score table hue.
                    val score = interiorRatio * 0.42f + edgeRatio * 0.18f + boundaryRatio * 0.40f
                    if (score >= 0.78f) candidates.add(ScoredBall(cx.toFloat(), cy.toFloat(), r.toFloat(), score))
                }
            }
        }

        // Keep the strongest circle and suppress nearby duplicate detections.
        // This prevents round HUD buttons outside the play area from entering
        // the pool-ball list.
        val accepted = ArrayList<ScoredBall>()
        for (candidate in candidates.sortedByDescending { it.score }) {
            val overlaps = accepted.any { kept ->
                val dx = candidate.x - kept.x
                val dy = candidate.y - kept.y
                val limit = (kept.radius + candidate.radius) * 0.75f
                dx * dx + dy * dy < limit * limit
            }
            if (!overlaps && accepted.size < 16) accepted.add(candidate)
        }

        val scaleX = source.width.toFloat() / w
        val scaleY = source.height.toFloat() / h
        return accepted.map {
            val detectedColor = classifyBallColor(pixels, w, h, it.x.toInt(), it.y.toInt(), it.radius)
            DetectedBall(
                it.x * scaleX,
                it.y * scaleY,
                it.radius * (scaleX + scaleY) * 0.5f,
                detectedColor,
                confidence = it.score.coerceIn(0f, 1f)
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
        var sampleCount = 0
        val sampleRadius = max(2, (radius * 0.62f).toInt())
        val r2 = sampleRadius * sampleRadius
        for (dy in -sampleRadius..sampleRadius) {
            for (dx in -sampleRadius..sampleRadius) {
                if (dx * dx + dy * dy > r2) continue
                val x = cx + dx
                val y = cy + dy
                if (x !in 0 until width || y !in 0 until height) continue
                val c = pixels[y * width + x]
                sampleCount++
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
        val whiteRatio = if (sampleCount == 0) 0f else whiteCount.toFloat() / sampleCount
        if (whiteRatio >= 0.58f && whiteCount > bestCount * 1.25f) return Color.WHITE
        val darkRatio = if (sampleCount == 0) 0f else darkCount.toFloat() / sampleCount
        if (darkRatio >= 0.58f && darkCount > whiteCount && darkCount > bestCount) return Color.BLACK
        if (bestCount == 0) return if (whiteCount > darkCount) Color.WHITE else Color.BLACK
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
