package com.yousef.carromassist

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.max

/** Draws a human-auditable diagnostic layer; it does not alter detector results. */
object DetectionDebugRenderer {
    fun render(source: Bitmap, detection: BoardDetection): Bitmap {
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val scale = max(1f, source.width / 420f)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * scale
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12f * scale
            style = Paint.Style.FILL
            setShadowLayer(3f * scale, 1f, 1f, Color.BLACK)
        }

        detection.boardBounds?.let { bounds ->
            stroke.color = Color.CYAN
            canvas.drawRect(
                RectF(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat()),
                stroke
            )
            fill.color = Color.BLACK
            fill.alpha = 175
            canvas.drawRect(4f, 4f, 210f * scale, 25f * scale, fill)
            text.color = Color.CYAN
            canvas.drawText("BOARD ${bounds.width}x${bounds.height}", 9f * scale, 19f * scale, text)
            text.color = Color.WHITE
        }

        detection.pockets.forEachIndexed { index, pocket ->
            stroke.color = Color.CYAN
            canvas.drawCircle(pocket.centerX.toFloat(), pocket.centerY.toFloat(), pocket.radius.toFloat(), stroke)
            fill.color = Color.CYAN
            fill.alpha = 220
            canvas.drawCircle(pocket.centerX.toFloat(), pocket.centerY.toFloat(), 3.5f * scale, fill)
            text.color = Color.CYAN
            canvas.drawText("P${index + 1}~", (pocket.centerX + pocket.radius).toFloat(), pocket.centerY.toFloat(), text)
        }
        detection.discs.forEachIndexed { index, disc ->
            val color = when (disc.color) {
                DiscColor.RED -> Color.rgb(255, 55, 55)
                DiscColor.DARK -> Color.rgb(30, 30, 30)
                DiscColor.LIGHT -> Color.rgb(255, 255, 255)
                DiscColor.GREEN -> Color.rgb(40, 210, 90)
                DiscColor.UNKNOWN -> Color.MAGENTA
            }
            stroke.color = color
            canvas.drawCircle(disc.centerX.toFloat(), disc.centerY.toFloat(), disc.radius.toFloat(), stroke)
            stroke.color = Color.YELLOW
            canvas.drawLine(
                (disc.centerX - 7 * scale).toFloat(), disc.centerY.toFloat(),
                (disc.centerX + 7 * scale).toFloat(), disc.centerY.toFloat(), stroke
            )
            canvas.drawLine(
                disc.centerX.toFloat(), (disc.centerY - 7 * scale).toFloat(),
                disc.centerX.toFloat(), (disc.centerY + 7 * scale).toFloat(), stroke
            )

            val label = "#${index + 1} ${disc.color} ${(disc.confidence * 100).toInt()}%"
            val labelX = (disc.centerX + disc.radius + 3).toFloat()
            val labelY = (disc.centerY - disc.radius - 3).toFloat().coerceAtLeast(14f * scale)
            fill.color = Color.BLACK
            fill.alpha = 190
            val labelWidth = text.measureText(label) + 8f * scale
            canvas.drawRoundRect(
                RectF(labelX, labelY - 14f * scale, labelX + labelWidth, labelY + 3f * scale),
                3f * scale, 3f * scale, fill
            )
            text.color = Color.WHITE
            canvas.drawText(label, labelX + 4f * scale, labelY, text)
            text.textSize = 10f * scale
            canvas.drawText(
                "x=${disc.centerX.toInt()} y=${disc.centerY.toInt()} r=${disc.radius.toInt()}",
                labelX + 4f * scale, labelY + 12f * scale, text
            )
            text.textSize = 12f * scale
        }

        fill.color = Color.BLACK
        fill.alpha = 185
        val legendTop = source.height - 48f * scale
        canvas.drawRect(0f, legendTop, source.width.toFloat(), source.height.toFloat(), fill)
        val legend = Paint(text).apply { clearShadowLayer(); textSize = 11f * scale }
        legend.color = Color.CYAN
        canvas.drawText("BOARD", 8f * scale, legendTop + 16f * scale, legend)
        legend.color = Color.rgb(255, 70, 70)
        canvas.drawText("RED", 78f * scale, legendTop + 16f * scale, legend)
        legend.color = Color.WHITE
        canvas.drawText("LIGHT", 130f * scale, legendTop + 16f * scale, legend)
        legend.color = Color.LTGRAY
        canvas.drawText("DARK", 195f * scale, legendTop + 16f * scale, legend)
        legend.color = Color.rgb(40, 210, 90)
        canvas.drawText("GREEN", 255f * scale, legendTop + 16f * scale, legend)
        legend.color = Color.YELLOW
        canvas.drawText("CENTER", 325f * scale, legendTop + 16f * scale, legend)
        return output
    }
}
