package com.example.poolaimapp

import android.graphics.Bitmap
import android.graphics.Color
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Enriches geometric detections with the printed ball number and visual group.
 * Run through recognizeAsync so OCR never blocks the Android UI thread.
 *
 * A number is left null when OCR is uncertain; color alone is never used to
 * invent the number because each base color belongs to two balls in 8-ball.
 */
object PoolBallVisualRecognizer {
    internal fun parseBallNumber(text: String, mode: PoolGameMode): Int? {
        val range = if (mode == PoolGameMode.EIGHT_BALL) 1..15 else 1..9
        return Regex("(?<![0-9])(1[0-5]|[1-9])(?![0-9])")
            .findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .firstOrNull { it in range }
    }

    fun recognizeAsync(
        source: Bitmap,
        detections: List<DetectedBall>,
        mode: PoolGameMode,
        onComplete: (List<DetectedBall>) -> Unit
    ) {
        Thread {
            val results = try {
                val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                try {
                    detections.mapNotNull { ball ->
                        try {
                            identifyOne(source, ball, mode, textRecognizer)
                        } catch (_: Exception) {
                            null
                        }
                    }
                } finally {
                    textRecognizer.close()
                }
            } catch (_: Exception) {
                emptyList()
            }
            onComplete(results)
        }.start()
    }

    private fun identifyOne(
        source: Bitmap,
        ball: DetectedBall,
        mode: PoolGameMode,
        recognizer: com.google.mlkit.vision.text.TextRecognizer
    ): DetectedBall {
        val left = (ball.x - ball.radius).toInt().coerceIn(0, source.width - 1)
        val top = (ball.y - ball.radius).toInt().coerceIn(0, source.height - 1)
        val right = (ball.x + ball.radius).toInt().coerceIn(left + 1, source.width)
        val bottom = (ball.y + ball.radius).toInt().coerceIn(top + 1, source.height)
        val crop = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
        val enlarged = Bitmap.createScaledBitmap(crop, max(48, crop.width * 4), max(48, crop.height * 4), true)
        val readNumber = try {
            val text = Tasks.await(
                recognizer.process(InputImage.fromBitmap(enlarged, 0)),
                2500,
                TimeUnit.MILLISECONDS
            ).text
            parseBallNumber(text, mode)
        } catch (_: Exception) {
            null
        } finally {
            if (enlarged !== crop) enlarged.recycle()
            crop.recycle()
        }

        val colorName = colorName(ball.color)
        val stripeRatio = estimateWhiteStripeRatio(source, ball)
        val inferredGroup = when {
            colorName == "أبيض" -> BallGroup.CUE
            readNumber != null -> PoolBall.groupFor(readNumber, mode)
            colorName == "أسود" -> BallGroup.EIGHT
            stripeRatio >= 0.22f -> BallGroup.STRIPE
            else -> BallGroup.SOLID
        }
        val confidence = when {
            colorName == "أبيض" -> 0.82f
            readNumber != null -> 0.88f
            colorName == "أسود" -> 0.72f
            stripeRatio >= 0.22f -> 0.48f
            else -> 0.42f
        }
        return ball.copy(
            number = readNumber,
            group = inferredGroup,
            colorName = colorName,
            confidence = confidence
        )
    }

    private fun estimateWhiteStripeRatio(bitmap: Bitmap, ball: DetectedBall): Float {
        val radius = ball.radius
        var samples = 0
        var white = 0
        // Sample an annulus, excluding the central number disc and outer rim.
        for (iy in -5..5) for (ix in -5..5) {
            val nx = ix / 5f
            val ny = iy / 5f
            val distance = nx * nx + ny * ny
            if (distance < 0.16f || distance > 0.72f) continue
            val x = (ball.x + nx * radius).toInt()
            val y = (ball.y + ny * radius).toInt()
            if (x !in 0 until bitmap.width || y !in 0 until bitmap.height) continue
            val c = bitmap.getPixel(x, y)
            val hi = max(Color.red(c), max(Color.green(c), Color.blue(c)))
            val lo = min(Color.red(c), min(Color.green(c), Color.blue(c)))
            samples++
            if (lo > 155 && hi - lo < 48) white++
        }
        return if (samples == 0) 0f else white.toFloat() / samples
    }

    private fun colorName(color: Int): String {
        val palette = listOf(
            "أصفر" to Color.rgb(245, 190, 35),
            "أزرق" to Color.rgb(35, 105, 220),
            "أحمر" to Color.rgb(205, 45, 45),
            "بنفسجي" to Color.rgb(130, 65, 175),
            "برتقالي" to Color.rgb(235, 125, 35),
            "أخضر" to Color.rgb(35, 145, 75),
            "عنابي" to Color.rgb(115, 45, 40),
            "أسود" to Color.BLACK,
            "أبيض" to Color.WHITE
        )
        fun distance(a: Int, b: Int): Int {
            val dr = Color.red(a) - Color.red(b)
            val dg = Color.green(a) - Color.green(b)
            val db = Color.blue(a) - Color.blue(b)
            return dr * dr + dg * dg + db * db
        }
        return palette.minByOrNull { distance(color, it.second) }?.first ?: "غير معروف"
    }
}
