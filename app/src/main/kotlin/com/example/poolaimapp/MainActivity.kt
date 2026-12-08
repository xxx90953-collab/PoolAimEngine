package com.example.poolaimapp

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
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
            text = "POOL AIM ENGINE — التحليل والمسارات التلقائية"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))

        val modeControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modeControls.addView(makeButton("8 Ball") {
            gameMode = PoolGameMode.EIGHT_BALL
            detectionOverlay.setAnalysis(null)
            status.text = "تم اختيار نمط 8 Ball. أعد التحليل لحساب المسارات."
            detectionOverlay.setModeLabel("8 Ball")
        }, LinearLayout.LayoutParams(0, -2, 1f))
        modeControls.addView(makeButton("9 Ball") {
            gameMode = PoolGameMode.NINE_BALL
            detectionOverlay.setAnalysis(null)
            status.text = "تم اختيار نمط 9 Ball. أعد التحليل لحساب المسارات."
            detectionOverlay.setModeLabel("9 Ball")
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(modeControls, LinearLayout.LayoutParams(-1, -2))

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(makeButton("اختيار صورة") { chooseTableImage() },
            LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(makeButton("تحليل الكرات والمسارات") { analyzeCurrentImage() },
            LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(makeButton("تشغيل فوق اللعبة") { enableFloatingOverlay() },
            LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(controls, LinearLayout.LayoutParams(-1, -2))

        status = TextView(this).apply {
            text = "اختر لقطة للطاولة؛ سيحاول التطبيق اكتشاف الكرات وحساب أفضل مسار مباشر."
            textSize = 13f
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

    private fun enableFloatingOverlay() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            status.text = "اسمح بالإشعارات حتى يظهر إشعار تشغيل التحليل، ثم سيطلب أندرويد إذن التقاط الشاشة."
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            return
        }
        continueFloatingOverlaySetup()
    }

    private fun continueFloatingOverlaySetup() {
        if (!Settings.canDrawOverlays(this)) {
            status.text = "اسمح للتطبيق بالظهور فوق التطبيقات، ثم ارجع واضغط تشغيل فوق اللعبة."
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        status.text = "سيطلب أندرويد إذن التقاط الشاشة حتى يتم تحليل اللعبة مباشرة."
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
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

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                status.text = "تم السماح بالإشعارات. أكمل إذن الظهور فوق التطبيقات والتقاط الشاشة."
            } else {
                status.text = "لم تسمح بالإشعارات؛ قد لا يظهر إشعار الخدمة. يمكنك المتابعة، لكن يفضّل تفعيلها من إعدادات التطبيق."
            }
            continueFloatingOverlaySetup()
        }
    }

    @Deprecated("Using activity result callback for Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CAPTURE) {
            if (resultCode != RESULT_OK || data == null) {
                status.text = "لم يتم منح إذن التقاط الشاشة؛ لم يبدأ التحليل المباشر."
                return
            }
            try {
                val captureIntent = Intent(this, FloatingOverlayService::class.java).apply {
                    putExtra(FloatingOverlayService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(FloatingOverlayService.EXTRA_RESULT_DATA, data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(captureIntent)
                else startService(captureIntent)
                status.text = "بدأ تشغيل التحليل المباشر. انتقل الآن إلى لعبة 8 Ball Pool."
                Toast.makeText(this, "التحليل المباشر قيد التشغيل", Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                status.text = "تعذر تشغيل التحليل المباشر: ${error.message ?: error.javaClass.simpleName}"
            }
            return
        }
        if (requestCode != REQUEST_IMAGE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val savedFile = File(filesDir, "selected_pool_table.jpg")
            contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "تعذر فتح الصورة المختارة" }
                FileOutputStream(savedFile).use { output -> input.copyTo(output) }
            }
            displaySavedImage(savedFile)
            status.text = "تم حفظ الصورة. اضغط تحليل الكرات والمسارات."
        } catch (_: Exception) {
            status.text = "تعذر حفظ الصورة. اختر صورة أخرى."
        }
    }

    private fun restoreSavedImage() {
        val savedFile = File(filesDir, "selected_pool_table.jpg")
        if (savedFile.exists() && savedFile.length() > 0L) {
            try {
                displaySavedImage(savedFile)
                status.text = "تم استرجاع الصورة المحفوظة. اضغط تحليل الكرات والمسارات."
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
        detectionOverlay.setAnalysis(null)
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
        detectionOverlay.setAnalysis(null)
        status.text = "جارٍ اكتشاف الكرات وقراءة الأرقام..."
        Thread {
            val geometricDetections = try {
                BallImageDetector.detect(bitmap)
            } catch (_: Exception) {
                emptyList()
            }
            runOnUiThread {
                if (geometricDetections.isEmpty()) {
                    isAnalyzing = false
                    status.text = "لم يتم العثور على كرات مرشحة. جرّب لقطة أوضح للطاولة كاملة."
                } else {
                    status.text = "تم العثور على ${geometricDetections.size} مرشحًا؛ جارٍ قراءة الأرقام وحساب المسارات..."
                    PoolBallVisualRecognizer.recognizeAsync(bitmap, geometricDetections, gameMode) { recognized ->
                        runOnUiThread {
                            isAnalyzing = false
                            detectionOverlay.setDetections(recognized)
                            val input = AutomaticShotInputFactory.create(
                                recognized, bitmap.width, bitmap.height, gameMode,
                                detectedBounds = PoolTableVisionDetector.detect(bitmap)
                                    ?.takeIf { it.confidence >= 0.20f }?.bounds
                            )
                            if (input == null) {
                                detectionOverlay.setAnalysis(null)
                                val cueFound = recognized.any {
                                    it.group == BallGroup.CUE || it.colorName == "أبيض"
                                }
                                status.text = if (!cueFound) {
                                    "تم كشف ${recognized.size} مرشحًا، لكن لم يتم تأكيد الكرة البيضاء ورقم كرة هدف. لا يمكن رسم ضربة موثوقة."
                                } else {
                                    "تم كشف الكرة البيضاء، لكن لم تُقرأ أرقام كرات الهدف بوضوح كافٍ لحساب ضربة قانونية."
                                }
                            } else {
                                val analysis = AutomaticShotEngine.analyze(
                                    input.geometry,
                                    input.balls,
                                    gameMode,
                                    AutomaticShotSettings(estimatedCueSpeed = 0.55f)
                                )
                                detectionOverlay.setAnalysis(analysis)
                                val best = analysis.bestShot
                                status.text = if (best == null) {
                                    "لم يظهر مسار مباشر قانوني: ${analysis.explanation}. ستضاف مسارات الارتداد والضربات المركبة في المرحلة التالية."
                                } else {
                                    "أفضل مسار ${if (best.shot.isBankShot) "بارتداد عن الحافة" else "مباشر"}: الكرة ${best.shot.targetBall.number} إلى الجيب ${best.shot.pocket.id}. السماوي للبيضاء والبرتقالي للهدف، والنقطة البنفسجية موضع الارتداد. المسار تقديري وغير معاير."
                                }
                            }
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
        private var analysis: AutomaticAnalysis? = null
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

        fun setAnalysis(value: AutomaticAnalysis?) {
            analysis = value
            invalidate()
        }

        private fun imageTransform(): FloatArray {
            if (imageWidth <= 0 || imageHeight <= 0) return floatArrayOf(1f, 0f, 0f)
            val scale = min(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
            val left = (width - imageWidth * scale) / 2f
            val top = (height - imageHeight * scale) / 2f
            return floatArrayOf(scale, left, top)
        }

        private fun screenPoint(point: TablePoint, scale: Float, left: Float, top: Float): Pair<Float, Float> {
            val unit = max(imageWidth, imageHeight).toFloat()
            return Pair(left + point.x * unit * scale, top + point.y * unit * scale)
        }

        private fun drawSimulationPath(
            canvas: Canvas,
            points: List<MotionPoint>,
            color: Int,
            scale: Float,
            left: Float,
            top: Float
        ) {
            if (points.size < 2) return
            val path = Path()
            points.forEachIndexed { index, point ->
                val p = screenPoint(point.position, scale, left, top)
                if (index == 0) path.moveTo(p.first, p.second) else path.lineTo(p.first, p.second)
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = color
            paint.pathEffect = null
            canvas.drawPath(path, paint)
        }

        private fun drawShotPaths(canvas: Canvas, scale: Float, left: Float, top: Float) {
            val best = analysis?.bestShot ?: return
            val cueStart = screenPoint(best.shot.cueBall.position, scale, left, top)
            val ghost = screenPoint(best.shot.ghostBallCenter, scale, left, top)
            val target = screenPoint(best.shot.targetBall.position, scale, left, top)
            val pocket = screenPoint(best.shot.pocket.center, scale, left, top)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = Color.CYAN
            paint.pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
            canvas.drawLine(cueStart.first, cueStart.second, ghost.first, ghost.second, paint)
            paint.pathEffect = null

            paint.color = 0xFFFF9800.toInt()
            val route = best.shot.targetWaypoints
            if (route.size >= 2) {
                val targetRoute = Path()
                route.forEachIndexed { index, point ->
                    val screen = screenPoint(point, scale, left, top)
                    if (index == 0) targetRoute.moveTo(screen.first, screen.second)
                    else targetRoute.lineTo(screen.first, screen.second)
                }
                paint.strokeWidth = 4f
                canvas.drawPath(targetRoute, paint)
                if (best.shot.isBankShot && route.size >= 3) {
                    val bounce = screenPoint(route[1], scale, left, top)
                    paint.style = Paint.Style.FILL
                    paint.color = Color.MAGENTA
                    canvas.drawCircle(bounce.first, bounce.second, 8f, paint)
                    paint.style = Paint.Style.STROKE
                    paint.color = 0xFFFF9800.toInt()
                }
            } else {
                canvas.drawLine(target.first, target.second, pocket.first, pocket.second, paint)
            }

            best.simulation.paths[best.shot.cueBall.number]?.let {
                drawSimulationPath(canvas, it, 0xFF00E5FF.toInt(), scale, left, top)
            }
            best.simulation.paths[best.shot.targetBall.number]?.let {
                drawSimulationPath(canvas, it, 0xFFFFB74D.toInt(), scale, left, top)
            }

            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawCircle(ghost.first, ghost.second, 6f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = 0xFF76FF03.toInt()
            canvas.drawCircle(pocket.first, pocket.second, 12f, paint)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (imageWidth <= 0 || imageHeight <= 0) return
            val transform = imageTransform()
            val scale = transform[0]
            val left = transform[1]
            val top = transform[2]

            drawShotPaths(canvas, scale, left, top)

            detections.forEach { ball ->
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
        private const val REQUEST_CAPTURE = 4103
        private const val REQUEST_NOTIFICATIONS = 4104
    }
}
