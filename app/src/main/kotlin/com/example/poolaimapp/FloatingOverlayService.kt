package com.example.poolaimapp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * Live screen capture + automatic ball recognition + always-on-top guidance.
 * Android requires a fresh user-approved MediaProjection token for each session.
 */
class FloatingOverlayService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private var overlay: LiveAimOverlay? = null
    private var windowManager: WindowManager? = null
    private var processing = false
    private val gameStateTracker = PoolGameStateTracker()
    private val aimStabilizer = AimDirectionStabilizer()
    private var lastAnalysisAt = 0L
    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        workerThread = HandlerThread("PoolAimCapture").also { it.start() }
        worker = Handler(workerThread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val permissionData = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode == 0 || permissionData == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Pool Aim Engine")
                .setContentText("تحليل شاشة اللعبة والمسارات يعمل")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            startCapture(resultCode, permissionData)
        } catch (error: Exception) {
            Log.e(TAG, "Unable to start live capture", error)
            Toast.makeText(this, "تعذر بدء تحليل الشاشة: ${error.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        val metrics = resources.displayMetrics
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensity = metrics.densityDpi
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        attachOverlay()

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
            ?: throw IllegalStateException("لم يمنح أندرويد إذن التقاط الشاشة")
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "MediaProjection stopped by system/user")
                stopSelf()
            }
        }, worker)

        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val now = SystemClock.elapsedRealtime()
            if (processing || now - lastAnalysisAt < ANALYSIS_INTERVAL_MS) {
                reader.acquireLatestImage()?.close()
            } else {
                val image = reader.acquireLatestImage()
                if (image != null) {
                    processing = true
                    lastAnalysisAt = now
                    worker?.post { processFrame(image) }
                }
            }
        }, worker)

        virtualDisplay = projection?.createVirtualDisplay(
            "PoolAimLiveCapture",
            screenWidth,
            screenHeight,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            worker
        ) ?: throw IllegalStateException("تعذر إنشاء بث الشاشة")
        Toast.makeText(this, "بدأ تحليل اللعبة مباشرة", Toast.LENGTH_SHORT).show()
    }

    private fun attachOverlay() {
        val wm = windowManager ?: return
        val view = LiveAimOverlay(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(view, params)
        overlay = view
    }

    private fun processFrame(image: Image) {
        var bitmap: Bitmap? = null
        try {
            bitmap = imageToBitmap(image)
            val source = bitmap ?: return
            val candidates = BallImageDetector.detect(source)
                .sortedByDescending { it.radius }
                .take(MAX_BALL_CANDIDATES)
            if (candidates.isEmpty()) {
                val tracked = gameStateTracker.update(emptyList())
                val message = if (tracked.detections.isEmpty()) {
                    "أبحث عن الكرات..."
                } else {
                    "أحتفظ مؤقتًا بآخر مواقع الكرات..."
                }
                Handler(Looper.getMainLooper()).post {
                    overlay?.setFrame(tracked.detections, null, message, source.width, source.height)
                }
                processing = false
                return
            }
            PoolBallVisualRecognizer.recognizeAsync(source, candidates, PoolGameMode.EIGHT_BALL) { recognized ->
                try {
                    val tracked = gameStateTracker.update(recognized)
                    val tableVision = if (tracked.isSettled) PoolTableVisionDetector.detect(source) else null
                    val input = if (tracked.isSettled && tableVision != null && tableVision.confidence >= 0.20f) {
                        AutomaticShotInputFactory.create(
                            tracked.identifiedDetections, source.width, source.height,
                            PoolGameMode.EIGHT_BALL, tableVision.bounds
                        )
                    } else null
                    val analysis = input?.let {
                        AutomaticShotEngine.analyze(
                            it.geometry,
                            it.balls,
                            PoolGameMode.EIGHT_BALL,
                            AutomaticShotSettings(estimatedCueSpeed = 0.55f)
                        )
                    }
                    // Read the visible cue/guide direction separately from the automatic planner.
                    val liveDirection = aimStabilizer.update(
                        CueAimLineDetector.detect(source, tracked.detections)
                    )
                    val liveProjection = liveDirection?.let {
                        LiveAimProjectionEngine.project(tracked.detections, it, source.width, source.height)
                    }
                    val message = when {
                        tracked.detections.isEmpty() -> "أبحث عن حالة الطاولة..."
                        tracked.identifiedDetections.isEmpty() -> "تم رصد أجسام كروية — أتعرف على هويتها..."
                        !tracked.isSettled -> "أتتبع حركة الكرات — أنتظر استقرار الطاولة"
                        tableVision == null || tableVision.confidence < 0.20f -> "أحدد حدود الطاولة — أوقفت حساب المسارات غير الموثوقة"
                        input == null -> "الطاولة محددة — أحتاج تأكيد الكرة البيضاء وكرات الهدف"
                        analysis?.bestShot == null && liveProjection == null -> "تم تحديث الطاولة — أبحث عن اتجاه التصويب"
                        liveProjection != null && analysis?.bestShot != null -> "الأخضر تصويبك • الأصفر الهدف • البنفسجي مسار البيضاء • التلقائي محفوظ"
                        liveProjection != null -> "تم رصد اتجاه تصويبك — المسار التلقائي بانتظار تأكيد الكرات"
                        analysis?.bestShot == null -> "تم تحديث حالة الطاولة — لا يوجد مسار تلقائي واضح"
                        else -> "تم تحليل الحالة المستقرة — المسار التلقائي تقديري ويحتاج معايرة"
                    }
                    Handler(Looper.getMainLooper()).post {
                        overlay?.setFrame(tracked.detections, analysis, message, source.width, source.height, liveProjection)
                    }
                } catch (error: Exception) {
                    Log.e(TAG, "Frame analysis failed", error)
                    Handler(Looper.getMainLooper()).post { overlay?.setFrame(recognized, null, "تعذر حساب المسار لهذه اللقطة", source.width, source.height) }
                } finally {
                    source.recycle()
                    processing = false
                }
            }
            bitmap = null // callback owns and recycles this bitmap
        } catch (error: Exception) {
            Log.e(TAG, "Screen frame processing failed", error)
            processing = false
        } finally {
            image.close()
            bitmap?.recycle()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer: ByteBuffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val paddedWidth = rowStride / pixelStride
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(paddedWidth * image.height)
        var offset = 0
        for (y in 0 until image.height) {
            for (x in 0 until paddedWidth) {
                val r = bytes[offset].toInt() and 0xFF
                val g = bytes[offset + 1].toInt() and 0xFF
                val b = bytes[offset + 2].toInt() and 0xFF
                val a = bytes[offset + 3].toInt() and 0xFF
                pixels[y * paddedWidth + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                offset += pixelStride
            }
            offset = (y + 1) * rowStride
        }
        padded.setPixels(pixels, 0, paddedWidth, 0, 0, paddedWidth, image.height)
        val result = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return result
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Pool Aim live analysis", NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        overlay?.let { view ->
            try { if (view.isAttachedToWindow) windowManager?.removeView(view) } catch (_: Exception) {}
        }
        gameStateTracker.reset()
        aimStabilizer.reset()
        workerThread?.quitSafely()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "poolaim.capture.resultCode"
        const val EXTRA_RESULT_DATA = "poolaim.capture.data"
        private const val TAG = "PoolAimLive"
        private const val CHANNEL_ID = "pool_aim_live_capture"
        private const val NOTIFICATION_ID = 8201
        private const val ANALYSIS_INTERVAL_MS = 1800L
        private const val MAX_BALL_CANDIDATES = 18
    }
}
