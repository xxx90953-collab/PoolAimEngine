package com.example.poolaimapp

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import com.example.poolengine.*

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(PoolTablePreview(this))
    }
}

private class PoolTablePreview : View {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val table = PoolTable(
        width = 100.0,
        height = 50.0,
        pockets = listOf(
            PoolPocket(1, Vec2(0.0, 0.0), 3.2),
            PoolPocket(2, Vec2(50.0, 0.0), 3.2),
            PoolPocket(3, Vec2(100.0, 0.0), 3.2),
            PoolPocket(4, Vec2(0.0, 50.0), 3.2),
            PoolPocket(5, Vec2(50.0, 50.0), 3.2),
            PoolPocket(6, Vec2(100.0, 50.0), 3.2)
        )
    )
    private val cue = PoolBall(0, Vec2(24.0, 25.0), radius = 2.2)
    private val target = PoolBall(1, Vec2(58.0, 25.0), radius = 2.2)
    private val balls = listOf(cue, target)
    private val plan = PoolShotPlanner.findBestShot(
        cue, listOf(target), table.pockets, balls
    )

    constructor(context: android.content.Context) : super(context)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(18, 24, 31))
        val scale = minOf((width - 48f) / 100f, (height - 250f) / 50f)
        val left = (width - 100f * scale) / 2f
        val top = (height - 50f * scale) / 2f + 35f
        fun sx(x: Double) = left + x.toFloat() * scale
        fun sy(y: Double) = top + y.toFloat() * scale

        paint.color = Color.WHITE
        paint.textSize = 22f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("POOL AIM ENGINE", width / 2f, 52f, paint)
        paint.textSize = 13f
        paint.color = Color.LTGRAY
        canvas.drawText("محرك تجريبي لمسارات التصويب", width / 2f, 78f, paint)

        paint.color = Color.rgb(104, 65, 38)
        canvas.drawRoundRect(left - 12, top - 12, left + 100f * scale + 12,
            top + 50f * scale + 12, 18f, 18f, paint)
        paint.color = Color.rgb(20, 112, 72)
        canvas.drawRect(left, top, left + 100f * scale, top + 50f * scale, paint)

        for (pocket in table.pockets) {
            paint.color = Color.BLACK
            canvas.drawCircle(sx(pocket.position.x), sy(pocket.position.y),
                3.4f * scale, paint)
        }

        plan?.let { shot ->
            paint.color = Color.rgb(255, 213, 65)
            paint.strokeWidth = 2.6f
            paint.style = Paint.Style.STROKE
            canvas.drawLine(sx(cue.position.x), sy(cue.position.y),
                sx(shot.ghostBallPosition.x), sy(shot.ghostBallPosition.y), paint)
            paint.color = Color.CYAN
            canvas.drawLine(sx(target.position.x), sy(target.position.y),
                sx(table.pockets.first { it.id == shot.pocketId }.position.x),
                sy(table.pockets.first { it.id == shot.pocketId }.position.y), paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.YELLOW
            canvas.drawCircle(sx(shot.ghostBallPosition.x), sy(shot.ghostBallPosition.y),
                2.2f * scale, paint)
        }

        drawBall(canvas, sx(cue.position.x), sy(cue.position.y), 2.2f * scale, Color.WHITE)
        drawBall(canvas, sx(target.position.x), sy(target.position.y), 2.2f * scale, Color.RED)

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.color = Color.WHITE
        paint.textSize = 15f
        canvas.drawText(if (plan != null) "تم حساب مسار تجريبي" else "لا يوجد مسار صالح",
            width / 2f, height - 94f, paint)
        paint.color = Color.LTGRAY
        paint.textSize = 12f
        canvas.drawText("هذه معاينة هندسية بكرات افتراضية", width / 2f, height - 66f, paint)
        canvas.drawText("كشف الكرات بالكاميرا سيضاف في المرحلة التالية", width / 2f,
            height - 44f, paint)
    }

    private fun drawBall(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        canvas.drawCircle(x + 1.5f, y + 1.5f, radius, paint)
        paint.color = color
        canvas.drawCircle(x, y, radius, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(x - radius * 0.28f, y - radius * 0.28f,
            radius * 0.22f, paint)
    }
}
