package com.example.poolaimapp

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min

class MainActivity : Activity() {
    private lateinit var imageView: ImageView
    private lateinit var overlay: DetectionOverlay
    private lateinit var status: TextView
    private var currentBitmap: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(18, 18, 18, 18)
            setBackgroundColor(0xFF12181F.toInt())
        }
        val title = TextView(this).apply {
            text = "POOL AIM ENGINE"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(Button(this).apply {
            text = "اختيار صورة"
            setOnClickListener { chooseTableImage() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(Button(this).apply {
            text = "كشف الكرات"
            setOnClickListener { detectBalls() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(controls, LinearLayout.LayoutParams(-1, -2))

        status = TextView(this).apply {
            text = "اختر صورة واضحة ثم اضغط كشف الكرات."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xFFE0E0E0.toInt())
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))

        val imageFrame = FrameLayout(this)
        imageView = ImageView(this).apply {
            adjustViewBounds = false
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "صورة طاولة البلياردو"
        }
        overlay = DetectionOverlay(this)
        imageFrame.addView(imageView, FrameLayout.LayoutParams(-1, -1))
        imageFrame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        root.addView(imageFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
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
            overlay.setImageSize(bitmap.width, bitmap.height)
            overlay.setBalls(emptyList())
            status.text = "تم تحميل الصورة. اضغط «كشف الكرات» لبدء التحليل."
        } catch (_: Exception) {
            status.text = "تعذر فتح الصورة. اختر صورة أخرى."
        }
    }

    private fun detectBalls() {
        val bitmap = currentBitmap
        if (bitmap == null) {
            status.text = "اختر صورة أولاً."
            return
        }
        status.text = "جارٍ تحليل ألوان الصورة..."
        Thread {
            val result = BallImageDetector.detect(bitmap)
            runOnUiThread {
                overlay.setBalls(result)
                status.text = if (result.isEmpty()) {
                    "لم أجد كرات مرشحة. جرّب صورة أوضح للطاولة."
                } else {
                    "وجدت ${result.size} مناطق مرشحة ككرات. راجع الدوائر الصفراء؛ قد توجد نتائج خاطئة."
                }
            }
        }.start()
    }

    private class DetectionOverlay(context: android.content.Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var imageWidth = 0
        private var imageHeight = 0
        private var balls: List<DetectedBall> = emptyList()

        fun setImageSize(w: Int, h: Int) {
            imageWidth = w
            imageHeight = h
            invalidate()
        }

        fun setBalls(value: List<DetectedBall>) {
            balls = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (imageWidth <= 0 || imageHeight <= 0) return
            val scale = min(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
            val left = (width - imageWidth * scale) / 2f
            val top = (height - imageHeight * scale) / 2f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = Color.YELLOW
            for (ball in balls) {
                canvas.drawCircle(left + ball.x * scale, top + ball.y * scale,
                    ball.radius * scale, paint)
            }
        }
    }

    companion object {
        private const val REQUEST_IMAGE = 4102
    }
}
