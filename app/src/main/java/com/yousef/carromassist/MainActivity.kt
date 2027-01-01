package com.yousef.carromassist

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView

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
            text = "محرك محاكاة المسارات — إصدار تجريبي"
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 14, 0, 22)
        }
        val run = Button(this).apply {
            text = "اختبر محرك الفيزياء"
            setOnClickListener { runPhysicsDemo() }
        }
        status = TextView(this).apply {
            text = "المحرك جاهز. اضغط لاختبار حركة الأقراص والتصادمات والجيوب."
            textSize = 16f
            gravity = Gravity.RIGHT
            setPadding(0, 24, 0, 0)
        }
        val note = TextView(this).apply {
            text = "ملاحظة: هذه تجربة للمحرك ببيانات افتراضية. التقاط شاشة Yalla واكتشاف الأقراص والرسم فوق اللعبة لم تُفعّل بعد."
            textSize = 13f
            gravity = Gravity.RIGHT
            setPadding(0, 24, 0, 0)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(run)
        root.addView(status)
        root.addView(note)
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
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
}
