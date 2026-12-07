package com.example.poolaimapp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.max

/** Transparent, non-touchable guidance layer drawn over the live game display. */
class LiveAimOverlay(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    @Volatile private var balls: List<DetectedBall> = emptyList()
    @Volatile private var analysis: AutomaticAnalysis? = null
    @Volatile private var status = "بانتظار صورة اللعبة"

    fun setFrame(detections: List<DetectedBall>, result: AutomaticAnalysis?, message: String) {
        balls = detections
        analysis = result
        status = message
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val maxSide = max(width, height).toFloat()
        if (maxSide <= 0f) return

        val best = analysis?.bestShot
        if (best != null) {
            val cue = best.shot.cueBall.position
            val ghost = best.shot.ghostBallCenter
            val target = best.shot.targetBall.position
            val pocket = best.shot.pocket.center
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.color = Color.CYAN
            canvas.drawLine(cue.x * maxSide, cue.y * maxSide, ghost.x * maxSide, ghost.y * maxSide, paint)
            paint.color = 0xFFFF9800.toInt()
            val route = best.shot.targetWaypoints
            if (route.size >= 2) {
                val path = Path()
                route.forEachIndexed { index, point ->
                    val x = point.x * maxSide
                    val y = point.y * maxSide
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                canvas.drawPath(path, paint)
                if (best.shot.isBankShot && route.size > 2) {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.MAGENTA
                    canvas.drawCircle(route[1].x * maxSide, route[1].y * maxSide, 10f, paint)
                }
            } else {
                canvas.drawLine(target.x * maxSide, target.y * maxSide, pocket.x * maxSide, pocket.y * maxSide, paint)
            }
        }

        balls.forEach { ball ->
            val x = ball.x
            val y = ball.y
            val radius = ball.radius
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.5f
            paint.color = if (ball.group == BallGroup.CUE || ball.colorName == "أبيض") Color.CYAN else Color.YELLOW
            canvas.drawCircle(x, y, radius * 1.16f, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = max(18f, radius * 0.85f)
            val label = ball.number?.toString() ?: if (ball.colorName == "أبيض") "W" else "?"
            canvas.drawText(label, x, y + paint.textSize * 0.35f, paint)
        }

        paint.style = Paint.Style.FILL
        paint.color = 0xCC101820.toInt()
        canvas.drawRoundRect(18f, 48f, width - 18f, 100f, 12f, 12f, paint)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 25f
        canvas.drawText(status, width / 2f, 81f, paint)
    }
}
