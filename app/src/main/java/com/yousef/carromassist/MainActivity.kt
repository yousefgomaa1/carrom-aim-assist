package com.yousef.carromassist

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
        }

        val title = TextView(this).apply {
            text = "Carrom Aim Assist"
            textSize = 26f
            gravity = Gravity.CENTER
        }

        val status = TextView(this).apply {
            text = " „  À»Ì  «·‰”Œ… «· √”Ì”Ì… »‰Ã«Õ.\n\n«·„—Õ·… «· «·Ì…:  Õ·Ì· ’Ê—… «··⁄»… Ê—”„ „”«—«  «·√ﬁ—«’."
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 0)
        }

        layout.addView(title)
        layout.addView(status)
        setContentView(layout)
    }
}
