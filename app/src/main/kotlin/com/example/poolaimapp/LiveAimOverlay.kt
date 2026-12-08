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
    @Volatile private var liveAim: LiveAimProjection? = null
    @Volatile private var status = "بانتظار صورة اللعبة"
    @Volatile private var sourceWidth = 0
    @Volatile private var sourceHeight = 0

    fun setFrame(
        detections: List<DetectedBall>,
        result: AutomaticAnalysis?,
        message: String,
        frameWidth: Int = 0,
        frameHeight: Int = 0,
        liveProjection: LiveAimProjection? = null
    ) {
        balls = detections
        analysis = result
        liveAim = liveProjection
        status = message
        if (frameWidth > 0) sourceWidth = frameWidth
        if (frameHeight > 0) sourceHeight = frameHeight
        postInvalidate()
    }

    private fun screenX(x: Float, frameWidth: Int): Float = x * width / frameWidth.toFloat()
    private fun screenY(y: Float, frameHeight: Int): Float = y * height / frameHeight.toFloat()

    private fun drawTrajectory(canvas: Canvas, points: List<TablePoint>, frameWidth: Int, frameHeight: Int) {
        if (points.size < 2) return
        val path = Path()
        points.forEachIndexed { index, point ->
            val x = point.x * max(frameWidth, frameHeight) * width / frameWidth.toFloat()
            val y = point.y * max(frameWidth, frameHeight) * height / frameHeight.toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val frameWidth = sourceWidth.takeIf { it > 0 } ?: width
        val frameHeight = sourceHeight.takeIf { it > 0 } ?: height
        if (width <= 0 || height <= 0 || frameWidth <= 0 || frameHeight <= 0) return

        // Automatic recommendation remains visible independently of live user aim.
        val best = analysis?.bestShot
        if (best != null) {
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = 5f
            paint.color = Color.CYAN
            val cuePath = best.simulation.paths[best.shot.cueBall.number]?.map { it.position }.orEmpty()
            if (cuePath.size >= 2) drawTrajectory(canvas, cuePath, frameWidth, frameHeight)
            else {
                val cue = best.shot.cueBall.position
                val ghost = best.shot.ghostBallCenter
                val scale = max(frameWidth, frameHeight).toFloat()
                canvas.drawLine(cue.x * scale * width / frameWidth, cue.y * scale * height / frameHeight,
                    ghost.x * scale * width / frameWidth, ghost.y * scale * height / frameHeight, paint)
            }

            paint.color = 0xFFFF9800.toInt()
            val targetPath = best.simulation.paths[best.shot.targetBall.number]?.map { it.position }.orEmpty()
            if (targetPath.size >= 2) drawTrajectory(canvas, targetPath, frameWidth, frameHeight)
            else drawTrajectory(canvas, best.shot.targetWaypoints, frameWidth, frameHeight)

            val ghost = best.shot.ghostBallCenter
            val scale = max(frameWidth, frameHeight).toFloat()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = Color.WHITE
            canvas.drawCircle(ghost.x * scale * width / frameWidth, ghost.y * scale * height / frameHeight, 9f, paint)
            paint.style = Paint.Style.FILL
            paint.color = 0xFFFF9800.toInt()
            val pocket = best.shot.pocket.center
            canvas.drawCircle(pocket.x * scale * width / frameWidth, pocket.y * scale * height / frameHeight, 7f, paint)
        }

        // Diagnostic fallback: always show a visible provisional route when the
        // automatic planner/live cue detector has no result. This is explicitly
        // a visual preview, not a calibrated pocket recommendation.
        if (best == null && liveAim == null) {
            val credible = balls.filter { it.confidence >= 0.78f }
            val cue = credible.firstOrNull {
                it.group == BallGroup.CUE || it.colorName == "أبيض"
            }
            val target = cue?.let { cueBall ->
                credible.filter { it !== cueBall && it.group != BallGroup.CUE && it.colorName != "أبيض" }
                    .minByOrNull { other ->
                        val dx = other.x - cueBall.x
                        val dy = other.y - cueBall.y
                        dx * dx + dy * dy
                    }
            }
            if (cue != null && target != null) {
                val sx = width.toFloat() / frameWidth
                val sy = height.toFloat() / frameHeight
                val cueX = cue.x * sx
                val cueY = cue.y * sy
                val targetX = target.x * sx
                val targetY = target.y * sy

                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = 5f
                paint.color = 0xFF00E676.toInt()
                canvas.drawLine(cueX, cueY, targetX, targetY, paint)

                // Choose the nearest corner/side pocket on the provisional play rectangle.
                val pockets = listOf(
                    Pair(frameWidth * 0.035f, frameHeight * 0.19f),
                    Pair(frameWidth * 0.5f, frameHeight * 0.19f),
                    Pair(frameWidth * 0.965f, frameHeight * 0.19f),
                    Pair(frameWidth * 0.035f, frameHeight * 0.81f),
                    Pair(frameWidth * 0.5f, frameHeight * 0.81f),
                    Pair(frameWidth * 0.965f, frameHeight * 0.81f)
                )
                val pocket = pockets.minByOrNull { point ->
                    val dx = point.first - target.x
                    val dy = point.second - target.y
                    dx * dx + dy * dy
                }
                if (pocket != null) {
                    paint.color = 0xFFFFC107.toInt()
                    canvas.drawLine(targetX, targetY, pocket.first * sx, pocket.second * sy, paint)
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(pocket.first * sx, pocket.second * sy, 7f, paint)
                }
                paint.style = Paint.Style.STROKE
                paint.color = Color.CYAN
                canvas.drawCircle(cueX, cueY, cue.radius * sx * 1.3f, paint)
                paint.color = Color.YELLOW
                canvas.drawCircle(targetX, targetY, target.radius * sx * 1.3f, paint)
            }
        }

        // Live user-aim projection uses separate colors so it never hides the automatic plan.
        liveAim?.let { projection ->
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = 4.5f
            paint.color = 0xFF00E676.toInt()
            drawTrajectory(canvas, projection.aimLine, frameWidth, frameHeight)
            paint.color = 0xFFFFEB3B.toInt()
            drawTrajectory(canvas, projection.targetLine, frameWidth, frameHeight)
            paint.color = 0xFFE040FB.toInt()
            drawTrajectory(canvas, projection.cueAfterLine, frameWidth, frameHeight)
            val scale = max(frameWidth, frameHeight).toFloat()
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawCircle(
                projection.impactPoint.x * scale * width / frameWidth,
                projection.impactPoint.y * scale * height / frameHeight,
                6f, paint
            )
        }

        balls.filter { it.confidence >= 0.80f }.forEach { ball ->
            val x = screenX(ball.x, frameWidth)
            val y = screenY(ball.y, frameHeight)
            val radius = ball.radius * width / frameWidth.toFloat()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f
            paint.color = if (ball.group == BallGroup.CUE || ball.colorName == "أبيض") Color.CYAN else Color.YELLOW
            canvas.drawCircle(x, y, radius * 1.12f, paint)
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
