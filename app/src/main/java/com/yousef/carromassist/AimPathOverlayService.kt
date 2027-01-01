package com.yousef.carromassist

import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** Brief, non-touchable path overlay. It only visualizes a locally computed suggestion. */
class AimPathOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private val hideRunnable = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_SHOW_PATHS) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        removeOverlay()
        val striker = intent.getFloatArrayExtra(EXTRA_STRIKER_POINTS)
        val target = intent.getFloatArrayExtra(EXTRA_TARGET_POINTS)
        if ((striker == null || striker.isEmpty()) && (target == null || target.isEmpty())) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = AimPathView(this, striker, target)
        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
        }
        windowManager?.addView(view, params)
        overlayView = view
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, DISPLAY_DURATION_MS)
        return START_NOT_STICKY
    }

    private fun removeOverlay() {
        handler.removeCallbacks(hideRunnable)
        overlayView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    private class AimPathView(
        context: android.content.Context,
        private val strikerPoints: FloatArray?,
        private val targetPoints: FloatArray?
    ) : View(context) {
        private val strikerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 220, 255)
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 190, 35)
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawPoints(canvas, strikerPoints, strikerPaint)
            drawPoints(canvas, targetPoints, targetPaint)
        }

        private fun drawPoints(canvas: Canvas, points: FloatArray?, paint: Paint) {
            if (points == null || points.size < 4 || points.size % 2 != 0) return
            val path = Path().apply {
                moveTo(points[0], points[1])
                var index = 2
                while (index + 1 < points.size) {
                    lineTo(points[index], points[index + 1])
                    index += 2
                }
            }
            canvas.drawPath(path, paint)
            canvas.drawCircle(points[0], points[1], 8f, markerPaint)
            canvas.drawCircle(points[points.size - 2], points[points.size - 1], 11f, paint)
        }
    }

    companion object {
        const val ACTION_SHOW_PATHS = "com.yousef.carromassist.SHOW_PATHS"
        const val EXTRA_STRIKER_POINTS = "striker_points"
        const val EXTRA_TARGET_POINTS = "target_points"
        private const val DISPLAY_DURATION_MS = 30_000L
    }
}
