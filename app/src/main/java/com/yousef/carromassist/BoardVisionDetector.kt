package com.yousef.carromassist

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min

/** Small immutable pixel buffer so vision logic can be tested without Android or OpenCV. */
data class RasterImage(val width: Int, val height: Int, val argb: IntArray) {
    init {
        require(width > 0 && height > 0)
        require(argb.size == width * height)
    }
    fun pixel(x: Int, y: Int): Int = argb[y * width + x]
}

enum class DiscColor { RED, DARK, LIGHT, GREEN, UNKNOWN }

data class PixelBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left + 1
    val height: Int get() = bottom - top + 1
    val centerX: Double get() = (left + right) / 2.0
    val centerY: Double get() = (top + bottom) / 2.0
}

data class DetectedDisc(
    val color: DiscColor,
    val centerX: Double,
    val centerY: Double,
    val radius: Double,
    val confidence: Double,
    val bounds: PixelBounds
)

enum class PocketEstimateSource { BOARD_CORNER_GEOMETRY }

data class DetectedPocket(
    val id: String,
    val centerX: Double,
    val centerY: Double,
    val radius: Double,
    val confidence: Double,
    val source: PocketEstimateSource
)

data class BoardDetection(
    val boardBounds: PixelBounds?,
    val discs: List<DetectedDisc>,
    val message: String,
    val pockets: List<DetectedPocket> = emptyList()
)

/**
 * First-pass classical detector. It deliberately reports "not found" rather than
 * inventing a board rectangle when the board-color region is ambiguous.
 *
 * Coordinates and radii are in source-image pixels. This is a candidate detector,
 * not a trained Yalla-specific model; validate on real screenshots before aiming.
 */
class BoardVisionDetector(
    private val minBoardAreaFraction: Double = 0.12,
    private val minDiscRadiusFraction: Double = 0.009,
    private val maxDiscRadiusFraction: Double = 0.055
) {
    fun detect(image: RasterImage): BoardDetection {
        val board = findBoardBounds(image)
            ?: return BoardDetection(null, emptyList(), "لم أتعرف على حدود اللوحة بثقة. جرّب لقطة أوضح للوحة كاملة.")
        val discs = mutableListOf<DetectedDisc>()
        for (color in listOf(DiscColor.RED, DiscColor.DARK, DiscColor.LIGHT, DiscColor.GREEN)) {
            discs += findComponents(image, board, color)
        }
        val ordered = discs.sortedWith(compareBy<DetectedDisc> { it.centerY }.thenBy { it.centerX })
        val message = if (ordered.isEmpty()) {
            "تم تحديد منطقة اللوحة، لكن لم أجد أقراصًا دائرية مؤكدة."
        } else {
            "تم تحديد اللوحة ورصد ${ordered.size} قرصًا مرشحًا. راجع العلامات قبل حساب التصويبة."
        }
        return BoardDetection(board, ordered, message, estimateCornerPockets(board))
    }

    /** Corner positions are geometric estimates, not visually confirmed pocket detections. */
    private fun estimateCornerPockets(board: PixelBounds): List<DetectedPocket> {
        val insetX = board.width * 0.045
        val insetY = board.height * 0.045
        val radius = min(board.width, board.height) * 0.047
        val centers = listOf(
            "top-left" to (board.left + insetX to board.top + insetY),
            "top-right" to (board.right - insetX to board.top + insetY),
            "bottom-left" to (board.left + insetX to board.bottom - insetY),
            "bottom-right" to (board.right - insetX to board.bottom - insetY)
        )
        return centers.map { (id, center) ->
            DetectedPocket(id, center.first, center.second, radius, 0.35, PocketEstimateSource.BOARD_CORNER_GEOMETRY)
        }
    }
    private fun findBoardBounds(image: RasterImage): PixelBounds? {
        val w = image.width
        val h = image.height
        val visited = BooleanArray(w * h)
        var best: PixelBounds? = null
        var bestScore = 0.0
        val queue = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val start = y * w + x
            if (visited[start] || !isBoardPixel(image.pixel(x, y))) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var left = x; var right = x; var top = y; var bottom = y
            var count = 0
            while (head < tail) {
                val index = queue[head++]
                val px = index % w
                val py = index / w
                count++
                left = min(left, px); right = max(right, px)
                top = min(top, py); bottom = max(bottom, py)
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = px + dx; val ny = py + dy
                    if (nx !in 0 until w || ny !in 0 until h) continue
                    val ni = ny * w + nx
                    if (!visited[ni] && isBoardPixel(image.pixel(nx, ny))) {
                        visited[ni] = true
                        queue[tail++] = ni
                    }
                }
            }
            val bounds = PixelBounds(left, top, right, bottom)
            val areaFraction = count.toDouble() / (w * h)
            val aspect = bounds.width.toDouble() / bounds.height
            if (areaFraction < minBoardAreaFraction || aspect !in 0.65..1.45) continue
            val rectangularity = count.toDouble() / (bounds.width * bounds.height)
            val score = areaFraction * rectangularity
            if (score > bestScore) { bestScore = score; best = bounds }
        }
        return best
    }

    private fun findComponents(image: RasterImage, board: PixelBounds, color: DiscColor): List<DetectedDisc> {
        val w = image.width
        val h = image.height
        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        val result = mutableListOf<DetectedDisc>()
        val minSide = min(board.width, board.height).toDouble()
        val minRadius = max(2.0, minSide * minDiscRadiusFraction)
        val maxRadius = minSide * maxDiscRadiusFraction

        for (y in board.top..board.bottom) for (x in board.left..board.right) {
            val start = y * w + x
            if (visited[start] || !matches(image.pixel(x, y), color)) continue
            var head = 0; var tail = 0
            queue[tail++] = start
            visited[start] = true
            var left = x; var right = x; var top = y; var bottom = y
            var sumX = 0.0; var sumY = 0.0; var perimeter = 0
            while (head < tail) {
                val index = queue[head++]
                val px = index % w; val py = index / w
                sumX += px; sumY += py
                left = min(left, px); right = max(right, px)
                top = min(top, py); bottom = max(bottom, py)
                for ((dx, dy) in CARDINAL) {
                    val nx = px + dx; val ny = py + dy
                    if (nx !in board.left..board.right || ny !in board.top..board.bottom ||
                        !matches(image.pixel(nx, ny), color)) {
                        perimeter++
                    }
                }
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = px + dx; val ny = py + dy
                    if (nx !in board.left..board.right || ny !in board.top..board.bottom) continue
                    val ni = ny * w + nx
                    if (!visited[ni] && matches(image.pixel(nx, ny), color)) {
                        visited[ni] = true
                        queue[tail++] = ni
                    }
                }
            }
            val bounds = PixelBounds(left, top, right, bottom)
            val diameter = (bounds.width + bounds.height) / 2.0
            val radius = diameter / 2.0
            if (radius !in minRadius..maxRadius) continue
            val aspect = bounds.width.toDouble() / bounds.height
            if (aspect !in 0.72..1.38) continue
            val circularity = (4.0 * PI * tail / (perimeter * perimeter).coerceAtLeast(1)).coerceIn(0.0, 1.0)
            if (circularity < 0.48) continue
            val confidence = (0.55 * circularity + 0.45 * (1.0 - kotlin.math.abs(1.0 - aspect))).coerceIn(0.0, 1.0)
            result += DetectedDisc(color, sumX / tail, sumY / tail, radius, confidence, bounds)
        }
        return result
    }

    private fun isBoardPixel(color: Int): Boolean {
        val r = color shr 16 and 0xff
        val g = color shr 8 and 0xff
        val b = color and 0xff
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val saturation = if (maxC == 0) 0 else delta * 255 / maxC
        val value = maxC
        // Typical light wood/beige board; intentionally conservative.
        return r >= g && g >= b - 8 && r in 105..250 && g in 80..235 &&
            saturation in 12..125 && value in 105..250
    }

    private fun matches(color: Int, type: DiscColor): Boolean {
        val r = color shr 16 and 0xff
        val g = color shr 8 and 0xff
        val b = color and 0xff
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val saturation = if (maxC == 0) 0 else (maxC - minC) * 255 / maxC
        return when (type) {
            DiscColor.RED -> r > 135 && r > g * 1.35 && r > b * 1.25 && saturation > 70
            DiscColor.DARK -> maxC < 78 && maxC - minC < 55
            DiscColor.LIGHT -> minC > 205 && saturation < 48
            // Yalla's green striker is saturated green; keep it separate from carrom coins.
            DiscColor.GREEN -> g > 75 && g > r * 1.18 && g > b * 1.12 && saturation > 55
            DiscColor.UNKNOWN -> false
        }
    }

    companion object {
        private val CARDINAL = arrayOf(0 to -1, 1 to 0, 0 to 1, -1 to 0)
    }
}
