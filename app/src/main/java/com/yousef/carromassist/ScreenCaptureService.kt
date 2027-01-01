package com.yousef.carromassist

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.content.Context
import android.content.pm.ServiceInfo
import java.io.File
import java.io.FileOutputStream

/**
 * Captures one user-approved screen frame locally. No image is uploaded.
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var windowManager: WindowManager? = null
    private var captureOverlay: View? = null
    @Volatile private var captureRequested = false
    private val sessionTimeoutHandler = Handler(android.os.Looper.getMainLooper())
    private val sessionTimeout = Runnable {
        if (!captureRequested) {
            sendFailure("انتهت مهلة جلسة الالتقاط قبل الضغط على الزر العائم")
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_CAPTURE) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        createNotificationChannel()
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Carrom Aim Assist")
            .setContentText("ارجع إلى اللعبة واضغط زر الالتقاط العائم")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        if (resultData == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            if (!Settings.canDrawOverlays(this)) {
                throw IllegalStateException("اسمح بالظهور فوق التطبيقات لتستخدم زر التقاط اللعبة العائم")
            }
            projection = manager.getMediaProjection(resultCode, resultData)
            startSingleFrameCapture(startId)
            showCaptureButton()
        } catch (error: Exception) {
            sendFailure(error.message ?: "تعذر بدء التقاط الشاشة")
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startSingleFrameCapture(startId: Int) {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        workerThread = HandlerThread("CarromScreenCapture").also { it.start() }
        val handler = Handler(workerThread!!.looper)
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader!!.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            if (!captureRequested) {
                image.close()
                return@setOnImageAvailableListener
            }
            try {
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * width
                val padded = Bitmap.createBitmap(
                    width + rowPadding / pixelStride,
                    height,
                    Bitmap.Config.ARGB_8888
                )
                val buffer = plane.buffer
                padded.copyPixelsFromBuffer(buffer)
                val bitmap = Bitmap.createBitmap(padded, 0, 0, width, height)
                padded.recycle()
                val output = File(cacheDir, "latest-board-capture.png")
                FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()

                sendBroadcast(Intent(ACTION_CAPTURED).setPackage(packageName).putExtra(EXTRA_FILE_PATH, output.absolutePath))
            } catch (error: Exception) {
                sendFailure(error.message ?: "فشل حفظ لقطة الشاشة")
            } finally {
                image.close()
                stopSelf(startId)
            }
        }, handler)

        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf(startId)
            }
        }, handler)

        virtualDisplay = projection?.createVirtualDisplay(
            "CarromAimAssistCapture",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            handler
        ) ?: throw IllegalStateException("تعذر إنشاء شاشة الالتقاط")
    }

    private fun showCaptureButton() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val button = TextView(this).apply {
            text = "📸 التقاط اللعبة"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(22, 16, 22, 16)
            background = GradientDrawable().apply {
                setColor(Color.rgb(35, 115, 210))
                cornerRadius = 48f
            }
            setOnClickListener {
                if (!captureRequested) {
                    captureRequested = true
                    sessionTimeoutHandler.removeCallbacks(sessionTimeout)
                    text = "جاري الالتقاط..."
                }
            }
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 20
            y = 180
        }
        windowManager?.addView(button, params)
        captureOverlay = button
        sessionTimeoutHandler.postDelayed(sessionTimeout, 120_000L)
    }
    private fun sendFailure(message: String) {
        sendBroadcast(Intent(ACTION_FAILED).setPackage(packageName).putExtra(EXTRA_ERROR, message))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "التقاط الشاشة",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        sessionTimeoutHandler.removeCallbacks(sessionTimeout)
        captureOverlay?.let { view ->
            try { windowManager?.removeView(view) } catch (_: Exception) { }
        }
        captureOverlay = null
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        workerThread?.quitSafely()
        super.onDestroy()
    }

    companion object {
        const val ACTION_CAPTURE = "com.yousef.carromassist.CAPTURE"
        const val ACTION_CAPTURED = "com.yousef.carromassist.CAPTURED"
        const val ACTION_FAILED = "com.yousef.carromassist.CAPTURE_FAILED"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_FILE_PATH = "file_path"
        const val EXTRA_ERROR = "error"
        private const val CHANNEL_ID = "carrom_capture"
        private const val NOTIFICATION_ID = 4102
    }
}
