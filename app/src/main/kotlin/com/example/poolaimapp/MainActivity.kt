package com.example.poolaimapp

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min

class MainActivity : Activity() {
    private lateinit var imageView: ImageView
    private lateinit var overlay: ManualBallOverlay
    private lateinit var status: TextView
    private var currentBitmap: Bitmap? = null
    private val manualBalls = mutableListOf<ManualBall>()
    private var manualMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(12, 12, 12, 12)
            setBackgroundColor(0xFF12181F.toInt())
        }
        val title = TextView(this).apply {
            text = "POOL AIM ENGINE — التحديد اليدوي"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))

        val topControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        topControls.addView(makeButton("اختيار صورة") { chooseTableImage() },
            LinearLayout.LayoutParams(0, -2, 1f))
        topControls.addView(makeButton("بدء التحديد") {
            if (currentBitmap == null) {
                status.text = "اختر صورة الطاولة أولاً."
            } else {
                manualMode = true
                overlay.setManualMode(true)
                status.text = "المس مركز كل كرة، ثم اختر لونها من القائمة."
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(topControls, LinearLayout.LayoutParams(-1, -2))

        val bottomControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottomControls.addView(makeButton("تراجع") {
            if (manualBalls.isNotEmpty()) {
                manualBalls.removeAt(manualBalls.lastIndex)
                overlay.setBalls(manualBalls)
                updateCount("حُذفت آخر كرة.")
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bottomControls.addView(makeButton("مسح الكل") {
            manualBalls.clear()
            overlay.setBalls(manualBalls)
            updateCount("تم مسح جميع العلامات.")
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bottomControls.addView(makeButton("إنهاء") {
            manualMode = false
            overlay.setManualMode(false)
            status.text = "انتهى التحديد: ${manualBalls.size} كرة."
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(bottomControls, LinearLayout.LayoutParams(-1, -2))

        status = TextView(this).apply {
            text = "اختر صورة للطاولة، ثم اضغط بدء التحديد."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xFFE0E0E0.toInt())
            setPadding(4, 8, 4, 8)
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))

        val imageFrame = FrameLayout(this)
        imageView = ImageView(this).apply {
            adjustViewBounds = false
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "صورة طاولة البلياردو"
        }
        overlay = ManualBallOverlay(this) { imageX, imageY ->
            if (manualMode) showBallTypePicker(imageX, imageY)
        }
        imageFrame.addView(imageView, FrameLayout.LayoutParams(-1, -1))
        imageFrame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        root.addView(imageFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 12f
            setOnClickListener { action() }
        }

    private fun chooseTableImage() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(Intent.createChooser(intent, "اختر صورة الطاولة"), REQUEST_IMAGE)
    }

    @Deprecated("Using activity result callback for Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_IMAGE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val bitmap = contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
            if (bitmap == null) {
                status.text = "تعذرت قراءة الصورة. جرّب صورة أخرى."
                return
            }
            currentBitmap = bitmap
            imageView.setImageBitmap(bitmap)
            manualBalls.clear()
            manualMode = false
            overlay.setImageSize(bitmap.width, bitmap.height)
            overlay.setBalls(manualBalls)
            overlay.setManualMode(false)
            status.text = "تم تحميل الصورة. اضغط بدء التحديد ثم المس مركز كل كرة."
        } catch (_: Exception) {
            status.text = "تعذر فتح الصورة. اختر صورة أخرى."
        }
    }

    private fun showBallTypePicker(x: Float, y: Float) {
        val labels = arrayOf(
            "البيضاء", "السوداء (8)", "الأصفر", "الأزرق", "الأحمر",
            "البنفسجي", "البرتقالي", "الأخضر", "العنابي"
        )
        val colors = intArrayOf(
            Color.WHITE, Color.BLACK, Color.rgb(245, 190, 35),
            Color.rgb(35, 105, 220), Color.rgb(205, 45, 45),
            Color.rgb(130, 65, 175), Color.rgb(235, 125, 35),
            Color.rgb(35, 145, 75), Color.rgb(115, 45, 40)
        )
        AlertDialog.Builder(this)
            .setTitle("اختر نوع الكرة")
            .setItems(labels) { _, which ->
                val bitmap = currentBitmap ?: return@setItems
                val radius = min(bitmap.width, bitmap.height) * 0.018f
                manualBalls.add(ManualBall(x, y, radius, colors[which], labels[which]))
                overlay.setBalls(manualBalls)
                updateCount("أضفت ${labels[which]}. اسحب الدائرة لتعديل مكانها.")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun updateCount(message: String) {
        status.text = "$message عدد الكرات المحددة: ${manualBalls.size}"
    }

    private data class ManualBall(
        var x: Float,
        var y: Float,
        val radius: Float,
        val color: Int,
        val label: String
    )

    private class ManualBallOverlay(
        context: android.content.Context,
        private val onEmptyTap: (Float, Float) -> Unit
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var imageWidth = 0
        private var imageHeight = 0
        private var balls: List<ManualBall> = emptyList()
        private var manualMode = false
        private var draggedBall: ManualBall? = null

        fun setImageSize(w: Int, h: Int) {
            imageWidth = w
            imageHeight = h
            invalidate()
        }

        fun setBalls(value: List<ManualBall>) {
            balls = value
            invalidate()
        }

        fun setManualMode(enabled: Boolean) {
            manualMode = enabled
            invalidate()
        }

        private fun imageTransform(): FloatArray {
            if (imageWidth <= 0 || imageHeight <= 0) return floatArrayOf(1f, 0f, 0f)
            val scale = min(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
            val left = (width - imageWidth * scale) / 2f
            val top = (height - imageHeight * scale) / 2f
            return floatArrayOf(scale, left, top)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!manualMode || imageWidth <= 0 || imageHeight <= 0) return false
            val transform = imageTransform()
            val scale = transform[0]
            val left = transform[1]
            val top = transform[2]
            if (scale <= 0f) return false

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    draggedBall = balls.asReversed().firstOrNull { ball ->
                        val bx = left + ball.x * scale
                        val by = top + ball.y * scale
                        val hitRadius = maxOf(ball.radius * scale * 1.8f, 28f)
                        val dx = event.x - bx
                        val dy = event.y - by
                        dx * dx + dy * dy <= hitRadius * hitRadius
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    draggedBall?.let { ball ->
                        ball.x = ((event.x - left) / scale).coerceIn(0f, imageWidth.toFloat())
                        ball.y = ((event.y - top) / scale).coerceIn(0f, imageHeight.toFloat())
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (draggedBall == null) {
                        val imageX = (event.x - left) / scale
                        val imageY = (event.y - top) / scale
                        if (imageX in 0f..imageWidth.toFloat() && imageY in 0f..imageHeight.toFloat()) {
                            onEmptyTap(imageX, imageY)
                        }
                    }
                    draggedBall = null
                    performClick()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    draggedBall = null
                    return true
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (imageWidth <= 0 || imageHeight <= 0) return
            val transform = imageTransform()
            val scale = transform[0]
            val left = transform[1]
            val top = transform[2]

            for ((index, ball) in balls.withIndex()) {
                val cx = left + ball.x * scale
                val cy = top + ball.y * scale
                val radius = ball.radius * scale
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3.5f
                paint.color = ball.color
                canvas.drawCircle(cx, cy, radius, paint)

                paint.style = Paint.Style.FILL
                paint.color = if (ball.color == Color.WHITE || ball.color == Color.YELLOW) Color.BLACK else Color.WHITE
                paint.textSize = maxOf(15f, radius * 0.72f)
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText((index + 1).toString(), cx, cy + paint.textSize * 0.35f, paint)
            }

            if (manualMode) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                paint.color = 0xAAFFFFFF.toInt()
                canvas.drawRect(2f, 2f, width - 2f, height - 2f, paint)
            }
        }
    }

    companion object {
        private const val REQUEST_IMAGE = 4102
    }
}
