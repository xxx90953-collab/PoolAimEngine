package com.example.poolaimapp

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

data class DetectedBall(val x: Float, val y: Float, val radius: Float, val color: Int)

object BallImageDetector {
    fun detect(source: Bitmap): List<DetectedBall> {
        val maxSide = 700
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
            val saturation = if (hi == 0f) 0f else (hi - lo) / hi
            val value = hi
            val hue = when {
                hi == lo -> 0f
                hi == r -> ((g - b) / (hi - lo) / 6f + 1f) % 1f
                hi == g -> ((b - r) / (hi - lo) + 2f) / 6f
                else -> ((r - g) / (hi - lo) + 4f) / 6f
            }
            val greenFelt = hue in 0.20f..0.48f && saturation > 0.18f && g > r * 0.9f
            val ballLike = (saturation > 0.30f && value > 0.16f) ||
                (saturation < 0.24f && (value > 0.78f || value < 0.17f))
            mask[i] = !greenFelt && ballLike
        }

        val seen = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        val found = ArrayList<DetectedBall>()
        val minSide = min(w, h)
        val minDiameter = max(7, (minSide * 0.012f).toInt())
        val maxDiameter = max(minDiameter + 1, (minSide * 0.15f).toInt())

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
            var count = 0
            while (head < tail) {
                val p = queue[head++]
                val x = p % w
                val y = p / w
                minX = min(minX, x); maxX = max(maxX, x)
                minY = min(minY, y); maxY = max(maxY, y)
                sumX += x; sumY += y; count++
                val neighbors = intArrayOf(
                    if (x > 0) p - 1 else -1,
                    if (x + 1 < w) p + 1 else -1,
                    if (y > 0) p - w else -1,
                    if (y + 1 < h) p + w else -1
                )
                for (n in neighbors) {
                    if (n >= 0 && mask[n] && !seen[n]) {
                        seen[n] = true
                        queue[tail++] = n
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            val diameter = max(bw, bh)
            val ratio = min(bw, bh).toFloat() / max(bw, bh).toFloat()
            val fill = count.toFloat() / (bw * bh).toFloat()
            if (diameter !in minDiameter..maxDiameter || ratio < 0.62f || fill < 0.28f) continue
            val cx = sumX.toFloat() / count / w
            val cy = sumY.toFloat() / count / h
            val radius = (diameter.toFloat() / 2f) / max(w, h)
            val centerX = (cx * source.width)
            val centerY = (cy * source.height)
            val radiusPx = radius * max(w, h) * (source.width.toFloat() / w)
            found.add(DetectedBall(centerX, centerY, radiusPx, Color.YELLOW))
        }
        return found.sortedBy { it.x }
    }
}
