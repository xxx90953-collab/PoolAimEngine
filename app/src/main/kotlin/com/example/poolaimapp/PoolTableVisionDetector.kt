package com.example.poolaimapp

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Conservative, cloth-colour-independent first-pass table-rail detector.
 *
 * It searches for two long vertical and two long horizontal image edges,
 * then accepts only a plausible billiards-table aspect ratio. A null result
 * means "do not plan a shot"; callers must never substitute screen fractions.
 *
 * This is a classical-CV bootstrap, not a trained game-specific detector.
 */
object PoolTableVisionDetector {
    data class Result(val bounds: TableBounds, val confidence: Float)

    fun detect(source: Bitmap): Result? {
        if (source.width < 160 || source.height < 160) return null

        val maxSide = 640
        val factor = min(1f, maxSide.toFloat() / max(source.width, source.height))
        val w = max(80, (source.width * factor).toInt())
        val h = max(80, (source.height * factor).toInt())
        val bitmap = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        if (bitmap !== source) bitmap.recycle()

        val vertical = FloatArray(w)
        val horizontal = FloatArray(h)
        // Ignore the outermost UI margins. Average edge energy over long spans
        // so icons and text are less likely to win over table rails.
        val y0 = (h * 0.16f).toInt().coerceAtLeast(1)
        val y1 = (h * 0.86f).toInt().coerceAtMost(h - 1)
        val x0 = (w * 0.05f).toInt().coerceAtLeast(1)
        val x1 = (w * 0.95f).toInt().coerceAtMost(w - 1)

        for (x in 1 until w - 1) {
            if (x < w * 0.04f || x > w * 0.96f) continue
            var sum = 0f
            var count = 0
            for (y in y0 until y1 step 2) {
                sum += colorDistance(pixels[y * w + x - 1], pixels[y * w + x + 1])
                count++
            }
            if (count > 0) vertical[x] = sum / count / 441.7f
        }
        for (y in 1 until h - 1) {
            if (y < h * 0.10f || y > h * 0.90f) continue
            var sum = 0f
            var count = 0
            for (x in x0 until x1 step 2) {
                sum += colorDistance(pixels[(y - 1) * w + x], pixels[(y + 1) * w + x])
                count++
            }
            if (count > 0) horizontal[y] = sum / count / 441.7f
        }

        val xs = peaks(vertical, w, 0.08f, 0.92f, 0.018f)
        val ys = peaks(horizontal, h, 0.10f, 0.90f, 0.018f)
        if (xs.size < 2 || ys.size < 2) return null

        data class PairChoice(val a: Int, val b: Int, val score: Float)
        fun choosePair(values: List<Pair<Int, Float>>, extent: Int, minGap: Float, maxGap: Float): PairChoice? {
            var best: PairChoice? = null
            for (i in values.indices) for (j in i + 1 until values.size) {
                val a = min(values[i].first, values[j].first)
                val b = max(values[i].first, values[j].first)
                val gap = (b - a).toFloat() / extent
                if (gap !in minGap..maxGap) continue
                val edgeScore = min(values[i].second, values[j].second) * 0.75f +
                    (values[i].second + values[j].second) * 0.125f
                val choice = PairChoice(a, b, edgeScore)
                if (best == null || choice.score > best!!.score) best = choice
            }
            return best
        }

        val xPair = choosePair(xs, w, 0.48f, 0.96f) ?: return null
        val yPair = choosePair(ys, h, 0.20f, 0.68f) ?: return null
        val ratio = (xPair.b - xPair.a).toFloat() / (yPair.b - yPair.a).toFloat()
        if (ratio !in 1.45f..2.70f) return null

        val ratioFit = 1f - (abs(ratio - 2.0f) / 1.4f).coerceIn(0f, 1f)
        val confidence = ((xPair.score + yPair.score) * 0.5f * 2.4f * (0.65f + ratioFit * 0.35f))
            .coerceIn(0f, 1f)
        if (confidence < 0.16f) return null

        val scale = max(source.width, source.height).toFloat()
        val bounds = TableBounds(
            (xPair.a * source.width.toFloat() / w) / scale,
            (yPair.a * source.height.toFloat() / h) / scale,
            (xPair.b * source.width.toFloat() / w) / scale,
            (yPair.b * source.height.toFloat() / h) / scale
        )
        return Result(bounds, confidence)
    }

    private fun peaks(
        values: FloatArray,
        extent: Int,
        fromFraction: Float,
        toFraction: Float,
        minimum: Float
    ): List<Pair<Int, Float>> {
        val from = (extent * fromFraction).toInt().coerceIn(2, extent - 3)
        val to = (extent * toFraction).toInt().coerceIn(from + 1, extent - 2)
        val found = ArrayList<Pair<Int, Float>>()
        for (i in from..to) {
            val value = values[i]
            if (value < minimum || value < values[i - 1] || value < values[i + 1]) continue
            found += i to value
        }
        val sorted = found.sortedByDescending { it.second }
        val kept = mutableListOf<Pair<Int, Float>>()
        for (candidate in sorted) {
            val tooClose = kept.any { existing: Pair<Int, Float> ->
                abs(existing.first - candidate.first) < extent * 0.025f
            }
            if (!tooClose) kept.add(candidate)
            if (kept.size >= 14) break
        }
        return kept
    }

    private fun colorDistance(a: Int, b: Int): Float {
        val dr = (Color.red(a) - Color.red(b)).toFloat()
        val dg = (Color.green(a) - Color.green(b)).toFloat()
        val db = (Color.blue(a) - Color.blue(b)).toFloat()
        return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
    }
}
