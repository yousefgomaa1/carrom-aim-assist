package com.yousef.carromassist

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.graphics.BitmapFactory
import java.io.File

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var capturePreview: ImageView
    private lateinit var planButton: Button
    private lateinit var overlayButton: Button
    private var latestPhysicsState: MappedBoardState? = null
    private var latestShotPlan: ShotPlan? = null

    private val captureReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ScreenCaptureService.ACTION_CAPTURED -> {
                    val path = intent.getStringExtra(ScreenCaptureService.EXTRA_FILE_PATH)
                    if (path != null && File(path).exists()) {
                        val bitmap = BitmapFactory.decodeFile(path)
                        if (bitmap == null) {
                            status.text = "تم التقاط الشاشة لكن تعذر قراءة الصورة."
                        } else {
                            val pixels = IntArray(bitmap.width * bitmap.height)
                            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                            val detection = BoardVisionDetector().detect(
                                RasterImage(bitmap.width, bitmap.height, pixels)
                            )
                            val annotated = DetectionDebugRenderer.render(bitmap, detection)
                            val debugFile = File(cacheDir, "latest-board-analysis.png")
                            debugFile.outputStream().use {
                                annotated.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                            }
                            val saved = try {
                                CarromDatasetStore(this@MainActivity).saveSample(
                                    bitmap,
                                    annotated,
                                    BoardDetectionJson.encode(detection, bitmap.width, bitmap.height)
                                )
                            } catch (error: Exception) {
                                null
                            }
                            val physicsState = VisionPhysicsMapper.map(detection)
                            latestPhysicsState = physicsState
                            latestShotPlan = null
                            planButton.isEnabled = physicsState?.striker != null && physicsState.targets.isNotEmpty()
                            overlayButton.isEnabled = false
                            capturePreview.setImageBitmap(annotated)
                            status.text = buildString {
                                append(detection.message)
                                append("\nالأصلية: ${saved?.originalImage ?: "تعذر الحفظ"}")
                                append("\nصورة التحليل: ${saved?.annotatedImage ?: debugFile.absolutePath}")
                                append("\nبيانات JSON: ${saved?.analysisJson ?: "تعذر الحفظ"}")
                                detection.boardBounds?.let {
                                    append("\nحدود اللوحة: ${it.left}, ${it.top} إلى ${it.right}, ${it.bottom}")
                                }
                                append("\nالأقراص المرصودة: ${detection.discs.size}")
                                detection.discs.forEachIndexed { index, disc ->
                                    append("\n#${index + 1} ${disc.color} / ${disc.role}: ")
                                    append("(%.1f, %.1f)".format(disc.centerX, disc.centerY))
                                    append(" — نصف القطر %.1f".format(disc.radius))
                                    append(" — ثقة %.0f%%".format(disc.confidence * 100.0))
                                }
                                if (physicsState != null) {
                                    append("\n\nتحويل الفيزياء: ")
                                    append(if (physicsState.striker != null) "تم تحديد المضرب الأخضر" else "لم يتم العثور على المضرب الأخضر")
                                    append(" — أهداف صالحة: ${physicsState.targets.size}")
                                    physicsState.striker?.let {
                                        append("\nموضع المضرب النسبي: (%.3f, %.3f)".format(it.position.x, it.position.y))
                                    }
                                }
                            }
                            bitmap.recycle()
                        }
                    }
                }
                ScreenCaptureService.ACTION_FAILED -> {
                    status.text = "فشل التقاط الشاشة: ${intent.getStringExtra(ScreenCaptureService.EXTRA_ERROR) ?: "سبب غير معروف"}"
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 36, 28, 28)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "مساعد تصويب الكاروم"
            textSize = 26f
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "التقاط محلي وتحليل بصري وتصدير بيانات اللوحة"
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 14, 0, 22)
        }
        val run = Button(this).apply {
            text = "اختبر محرك الفيزياء"
            setOnClickListener { runPhysicsDemo() }
        }
        val capture = Button(this).apply {
            text = "التقط شاشة اللعبة للتحليل"
            setOnClickListener { requestScreenCapture() }
        }
        planButton = Button(this).apply {
            text = "احسب اقتراح تصويبة من آخر صورة"
            isEnabled = false
            setOnClickListener { calculateShotFromLatestFrame() }
        }
        overlayButton = Button(this).apply {
            text = "اعرض مسار التصويبة فوق اللعبة"
            isEnabled = false
            setOnClickListener { requestPathOverlay() }
        }
        status = TextView(this).apply {
            text = "المحرك جاهز. اختبر الفيزياء أو ابدأ التقاط إطار من اللعبة بعد منح الإذن."
            textSize = 16f
            gravity = Gravity.RIGHT
            setPadding(0, 24, 0, 0)
        }
        capturePreview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(0, 20, 0, 0)
        }
        val note = TextView(this).apply {
            text = "تُحفظ اللقطات في Pictures/CarromAssist، وملفات JSON في Downloads/CarromAssist/Dataset على Android 10 فأحدث. كل التحليل والحفظ محليان على الجهاز."
            textSize = 13f
            gravity = Gravity.RIGHT
            setPadding(0, 24, 0, 0)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(run)
        root.addView(capture)
        root.addView(planButton)
        root.addView(overlayButton)
        root.addView(status)
        root.addView(capturePreview, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))
        root.addView(note)
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        val filter = IntentFilter().apply {
            addAction(ScreenCaptureService.ACTION_CAPTURED)
            addAction(ScreenCaptureService.ACTION_FAILED)
        }
        registerReceiver(captureReceiver, filter)
    }

    private fun requestScreenCapture() {
        if (!Settings.canDrawOverlays(this)) {
            status.text = "اسمح بالظهور فوق التطبيقات لتفعيل زر الالتقاط العائم."
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivityForResult(permissionIntent, REQUEST_CAPTURE_OVERLAY)
            return
        }
        launchScreenCapturePermission()
    }

    private fun launchScreenCapturePermission() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    @Deprecated("Legacy result callback is retained for compatibility with the project's minSdk.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CAPTURE_OVERLAY) {
            if (Settings.canDrawOverlays(this)) launchScreenCapturePermission()
            else status.text = "لم يتم منح إذن زر الالتقاط العائم."
            return
        }
        if (requestCode == REQUEST_OVERLAY) {
            if (Settings.canDrawOverlays(this)) showLatestPathOverlay()
            else status.text = "لم يتم منح إذن الظهور فوق التطبيقات."
            return
        }
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            status.text = "تم إلغاء إذن التقاط الشاشة."
            return
        }
        val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ScreenCaptureService.ACTION_CAPTURE
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
        status.text = "جلسة الالتقاط جاهزة. ارجع إلى Yalla واضغط زر 📸 التقاط اللعبة العائم."
    }

    private fun requestPathOverlay() {
        if (latestShotPlan == null || latestPhysicsState == null) {
            status.text = "احسب اقتراح التصويبة أولًا."
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            status.text = "اسمح للتطبيق بالظهور فوق التطبيقات الأخرى، ثم ارجع للتطبيق."
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivityForResult(permissionIntent, REQUEST_OVERLAY)
            return
        }
        showLatestPathOverlay()
    }

    private fun showLatestPathOverlay() {
        val state = latestPhysicsState ?: return
        val plan = latestShotPlan ?: return
        val strikerId = state.striker?.id
        val strikerPath = plan.result.paths.firstOrNull { it.discId == strikerId }
        val targetPath = plan.result.paths.firstOrNull { it.discId == plan.targetDiscId }
        fun screenPoints(path: DiscPath?): FloatArray? {
            val points = path?.points ?: return null
            if (points.size < 2) return null
            return points.flatMap { point ->
                listOf(
                    (state.sourceBounds.left + point.position.x * (state.sourceBounds.width - 1)).toFloat(),
                    (state.sourceBounds.top + point.position.y * (state.sourceBounds.height - 1)).toFloat()
                )
            }.toFloatArray()
        }
        val intent = Intent(this, AimPathOverlayService::class.java).apply {
            action = AimPathOverlayService.ACTION_SHOW_PATHS
            putExtra(AimPathOverlayService.EXTRA_STRIKER_POINTS, screenPoints(strikerPath))
            putExtra(AimPathOverlayService.EXTRA_TARGET_POINTS, screenPoints(targetPath))
        }
        try {
            startService(intent)
            status.text = status.text.toString() + "\nتم عرض مسار المحاكاة فوق الشاشة لمدة 30 ثانية."
            moveTaskToBack(true)
        } catch (error: Exception) {
            status.text = "تعذر عرض المسار: ${error.message ?: "خطأ غير معروف"}"
        }
    }
    private fun calculateShotFromLatestFrame() {
        val state = latestPhysicsState
        if (state?.striker == null || state.targets.isEmpty()) {
            status.text = "التقط صورة جديدة يظهر فيها المضرب الأخضر وقرص هدف واحد على الأقل."
            planButton.isEnabled = false
            return
        }
        planButton.isEnabled = false
        val previousStatus = status.text.toString()
        status.text = previousStatus + "\n\nجاري حساب اقتراح مبدئي في الخلفية..."
        Thread({
            val plan = try {
                VisionShotAdvisor.suggest(state)
            } catch (error: Exception) {
                null
            }
            runOnUiThread {
                latestShotPlan = plan
                overlayButton.isEnabled = plan != null
                planButton.isEnabled = true
                status.text = buildString {
                    append(previousStatus)
                    append("\n\nاقتراح التصويبة (تجريبي وغير معاير):")
                    if (plan == null) {
                        append("\nلم أتمكن من إيجاد اقتراح بهذه البيانات.")
                    } else {
                        append("\nالهدف: ${plan.targetDiscId}")
                        append("\nالجيب المتوقع في المحاكاة: ${plan.intendedPocketId}")
                        append("\nالزاوية: %.1f درجة".format(Math.toDegrees(plan.angleRadians)))
                        append("\nالسرعة الابتدائية الافتراضية: %.2f".format(plan.initialSpeed))
                        append("\nنقاط المسار المحسوبة: ${plan.result.paths.firstOrNull { it.discId == plan.targetDiscId }?.points?.size ?: 0}")
                        append("\nالنتيجة ليست ضمانًا لدخول القرص؛ يلزم قياس احتكاك وارتداد Yalla فعليًا.")
                    }
                }
            }
        }, "CarromShotPlanner").start()
    }
    private fun runPhysicsDemo() {
        val board = Board()
        val striker = Disc("المضرب", Vec2(0.50, 0.82), Vec2(0.0, -0.85), isStriker = true)
        val target = Disc("القرص", Vec2(0.50, 0.55))
        val result = CarromPhysics(board).simulate(listOf(striker, target))
        val targetPocket = result.pocketed[target.id]
        val targetStop = result.stopped[target.id]
        status.text = buildString {
            append("نتيجة المحاكاة:\n")
            append("زمن المحاكاة: %.2f ثانية\n".format(result.durationSeconds))
            append("عدد نقاط مسار القرص المستهدف: ")
            append(result.paths.firstOrNull { it.discId == target.id }?.points?.size ?: 0)
            append("\n")
            if (targetPocket != null) {
                append("الجيب المتوقع: $targetPocket")
            } else if (targetStop != null) {
                append("نقطة توقف القرص: (%.3f, %.3f)".format(targetStop.x, targetStop.y))
            } else {
                append("لم يتم رصد جيب للقرص.")
            }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(captureReceiver)
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_CAPTURE = 5101
        private const val REQUEST_OVERLAY = 5102
        private const val REQUEST_CAPTURE_OVERLAY = 5103
    }
}
