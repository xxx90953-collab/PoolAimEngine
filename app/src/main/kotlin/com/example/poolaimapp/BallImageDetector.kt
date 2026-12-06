package com.example.poolaimapp

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min

data class DetectedBall(val x: Float, val y: Float, val radius: Float, val color: Int)

object BallImageDetector {
    /**
     * Conservative image-only candidate detector.
     * It filters by near-circular connected-component geometry; it is not a trained
     * billiards detector and can still miss balls or return false positives.
     */
    fun detect(source: Bitmap): List<DetectedBall> {
        val maxSide = 900
        val factor = min(1f, maxSide.toFloat() / max(source.width, source.height))
        val w = max(1, (source.width * factor).toInt())
        val h = max(1, (source.height * factor).toInt())
        val bitmap = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val mask = BooleanArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c) / 255f
            val g = Color.green(c) / 255f
            val b = Color.blue(c) / 255f
            val hi = max(r, max(g, b))
            val lo = min(r, min(g, b))
            val saturation = if (hi <= 0.0001f) 0f else (hi - lo) / hi
            val hue = when {
                hi - lo < 0.0001f -> 0f
                hi == r -> (((g - b) / (hi - lo) / 6f) + 1f) % 1f
                hi == g -> ((b - r) / (hi - lo) + 2f) / 6f
                else -> ((r - g) / (hi - lo) + 4f) / 6f
            }
            val greenCloth = hue in 0.19f..0.49f &&
                saturation > 0.16f && g > r * 0.88f && g > b * 0.88f
            val likelyBallSurface =
                (saturation > 0.28f && hi > 0.18f) ||
                (saturation < 0.22f && (hi > 0.72f || hi < 0.20f))
            mask[i] = !greenCloth && likelyBallSurface
        }

        val seen = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        val candidates = ArrayList<DetectedBall>()
        val minSide = min(w, h)
        val minDiameter = max(9, (minSide * 0.018f).toInt())
        val maxDiameter = max(minDiameter + 1, (minSide * 0.095f).toInt())

        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var minX = w
            var minY = h
            var maxX = 0
            var maxY = 0
            var sumX = 0L
            var sumY = 0L
            var perimeter = 0
            while (head < tail) {
                val p = queue[head++]
                val x = p % w
                val y = p / w
                minX = min(minX, x)
                maxX = max(maxX, x)
                minY = min(minY, y)
                maxY = max(maxY, y)
                sumX += x
                sumY += y

                if (x == 0 || !mask[p - 1]) perimeter++
                if (x == w - 1 || !mask[p + 1]) perimeter++
                if (y == 0 || !mask[p - w]) perimeter++
                if (y == h - 1 || !mask[p + w]) perimeter++

                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until w || ny !in 0 until h) continue
                        val n = ny * w + nx
                        if (mask[n] && !seen[n]) {
                            seen[n] = true
                            queue[tail++] = n
                        }
                    }
                }
            }

            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            val diameter = max(bw, bh)
            if (diameter !in minDiameter..maxDiameter) continue

            val aspect = min(bw, bh).toFloat() / max(bw, bh).toFloat()
            if (aspect < 0.76f) continue

            val area = tail.toFloat()
            val boxFill = area / (bw * bh).toFloat()
            if (boxFill < 0.48f) continue

            val circularity = (4.0 * PI * area) / (perimeter.toDouble() * perimeter.toDouble())
            if (circularity < 0.38) continue

            val cx = sumX.toFloat() / tail
            val cy = sumY.toFloat() / tail
            val scaleX = source.width.toFloat() / w
            val scaleY = source.height.toFloat() / h
            val radius = (bw + bh) * 0.25f * (scaleX + scaleY) * 0.5f
            candidates.add(
                DetectedBall(
                    x = cx * scaleX,
                    y = cy * scaleY,
                    radius = radius,
                    color = Color.YELLOW
                )
            )
        }

        // Suppress overlapping detections produced by small highlights inside a ball.
        val accepted = ArrayList<DetectedBall>()
        for (candidate in candidates.sortedByDescending { it.radius }) {
            val overlaps = accepted.any { kept ->
                val dx = candidate.x - kept.x
                val dy = candidate.y - kept.y
                val minDistance = (candidate.radius + kept.radius) * 0.65f
                dx * dx + dy * dy < minDistance * minDistance
            }
            if (!overlaps) accepted.add(candidate)
        }
        return accepted.sortedBy { it.x }
    }
}
