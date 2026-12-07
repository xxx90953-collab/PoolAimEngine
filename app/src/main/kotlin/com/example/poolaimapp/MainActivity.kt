package com.example.poolaimapp

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {
    private lateinit var imageView: ImageView
    private lateinit var detectionOverlay: DetectionOverlay
    private lateinit var status: TextView
    private var currentBitmap: Bitmap? = null
    private var gameMode = PoolGameMode.EIGHT_BALL
    private var isAnalyzing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(12, 12, 12, 12)
            setBackgroundColor(0xFF12181F.toInt())
        }

        val title = TextView(this).apply {
            text = "POOL AIM ENGINE — التحليل التلقائي"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))

        val modeControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modeControls.addView(makeButton("8 Ball") {
            gameMode = PoolGameMode.EIGHT_BALL
            status.text = "تم اختيار نمط 8 Ball."
            detectionOverlay.setModeLabel("8 Ball")
        }, LinearLayout.LayoutParams(0, -2, 1f))
        modeControls.addView(makeButton("9 Ball") {
            gameMode = PoolGameMode.NINE_BALL
            status.text = "تم اختيار نمط 9 Ball."
            detectionOverlay.setModeLabel("9 Ball")
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(modeControls, LinearLayout.LayoutParams(-1, -2))

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(makeButton("اختيار صورة") { chooseTableImage() },
            LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(makeButton("تحليل الكرات تلقائيًا") { analyzeCurrentImage() },
            LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(controls, LinearLayout.LayoutParams(-1, -2))

        status = TextView(this).apply {
            text = "اختر صورة الطاولة، وسيكتشف التطبيق الكرات تلقائيًا."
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
        detectionOverlay = DetectionOverlay(this)
        imageFrame.addView(imageView, FrameLayout.LayoutParams(-1, -1))
        imageFrame.addView(detectionOverlay, FrameLayout.LayoutParams(-1, -1))
        root.addView(imageFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        restoreSavedImage()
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
            val savedFile = File(filesDir, "selected_pool_table.jpg")
            contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "تعذر فتح الصورة المختارة" }
                FileOutputStream(savedFile).use { output -> input.copyTo(output) }
            }
            displaySavedImage(savedFile)
            status.text = "تم حفظ الصورة داخل التطبيق. اضغط تحليل الكرات تلقائيًا."
        } catch (_: Exception) {
            status.text = "تعذر حفظ الصورة. اختر صورة أخرى."
        }
    }

    private fun restoreSavedImage() {
        val savedFile = File(filesDir, "selected_pool_table.jpg")
        if (savedFile.exists() && savedFile.length() > 0L) {
            try {
                displaySavedImage(savedFile)
                status.text = "تم استرجاع الصورة المحفوظة. اضغط تحليل الكرات تلقائيًا."
            } catch (_: Exception) {
                status.text = "تعذر استرجاع الصورة. اختر صورة جديدة."
            }
        }
    }

    private fun displaySavedImage(file: File) {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalStateException("الصورة المحفوظة غير صالحة")
        currentBitmap = bitmap
        imageView.setImageBitmap(bitmap)
        detectionOverlay.setImageSize(bitmap.width, bitmap.height)
        detectionOverlay.setDetections(emptyList())
    }

    private fun analyzeCurrentImage() {
        val bitmap = currentBitmap
        if (bitmap == null) {
            status.text = "اختر صورة الطاولة أولًا."
            return
        }
        if (isAnalyzing) return
        isAnalyzing = true
        detectionOverlay.setDetections(emptyList())
        status.text = "جارٍ فحص الصورة والبحث عن الكرات تلقائيًا..."
        Thread {
            val geometricDetections = try {
                BallImageDetector.detect(bitmap)
            } catch (_: Exception) {
                emptyList()
            }
            runOnUiThread {
                if (geometricDetections.isEmpty()) {
                    isAnalyzing = false
                    status.text = "لم أعثر على كرات مؤكدة. جرّب لقطة شاشة أوضح للطاولة كاملة."
                } else {
                    status.text = "عُثر على ${geometricDetections.size} مرشحًا. جارٍ قراءة الأرقام والألوان..."
                    PoolBallVisualRecognizer.recognizeAsync(bitmap, geometricDetections, gameMode) { recognized ->
                        runOnUiThread {
                            isAnalyzing = false
                            detectionOverlay.setDetections(recognized)
                            val numbered = recognized.count { it.number != null }
                            val cue = recognized.count { it.group == BallGroup.CUE }
                            status.text = "اكتمل الفحص: ${recognized.size} كرة مرشحة، ${numbered} رقم مقروء، ${cue} بيضاء مؤكدة بصريًا. راجع العلامات؛ النتيجة تجريبية."
                        }
                    }
                }
            }
        }.start()
    }

    private class DetectionOverlay(context: android.content.Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var imageWidth = 0
        private var imageHeight = 0
        private var detections: List<DetectedBall> = emptyList()
        private var modeLabel = "8 Ball"

        fun setImageSize(w: Int, h: Int) {
            imageWidth = w
            imageHeight = h
            invalidate()
        }

        fun setModeLabel(value: String) {
            modeLabel = value
            invalidate()
        }

        fun setDetections(value: List<DetectedBall>) {
            detections = value
            invalidate()
        }

        private fun imageTransform(): FloatArray {
            if (imageWidth <= 0 || imageHeight <= 0) return floatArrayOf(1f, 0f, 0f)
            val scale = min(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
            val left = (width - imageWidth * scale) / 2f
            val top = (height - imageHeight * scale) / 2f
            return floatArrayOf(scale, left, top)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (imageWidth <= 0 || imageHeight <= 0) return
            val transform = imageTransform()
            val scale = transform[0]
            val left = transform[1]
            val top = transform[2]

            detections.forEachIndexed { index, ball ->
                val cx = left + ball.x * scale
                val cy = top + ball.y * scale
                val radius = ball.radius * scale
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = max(2.5f, radius * 0.10f)
                paint.color = if (ball.group == BallGroup.CUE) Color.CYAN else Color.YELLOW
                canvas.drawCircle(cx, cy, radius * 1.12f, paint)

                val label = ball.number?.toString() ?: when (ball.group) {
                    BallGroup.CUE -> "W"
                    BallGroup.EIGHT -> "8"
                    BallGroup.STRIPE -> "S"
                    BallGroup.SOLID -> "●"
                    else -> "?"
                }
                paint.style = Paint.Style.FILL
                paint.color = Color.WHITE
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = max(16f, radius * 0.85f)
                paint.setShadowLayer(3f, 1f, 1f, Color.BLACK)
                canvas.drawText(label, cx, cy + paint.textSize * 0.35f, paint)
                paint.clearShadowLayer()

                paint.textSize = max(10f, radius * 0.42f)
                paint.color = Color.WHITE
                canvas.drawText(ball.colorName, cx, cy + radius + paint.textSize, paint)
            }
        }
    }

    companion object {
        private const val REQUEST_IMAGE = 4102
    }
}
