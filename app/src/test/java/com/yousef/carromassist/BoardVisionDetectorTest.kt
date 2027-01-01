package com.yousef.carromassist

import org.junit.Assert.*
import org.junit.Test

class BoardVisionDetectorTest {
    private fun syntheticBoard(): RasterImage {
        val width = 240
        val height = 300
        val pixels = IntArray(width * height) { 0xff303030.toInt() }
        for (y in 35..264) for (x in 5..234) pixels[y * width + x] = 0xffd2b58c.toInt()
        fun disc(cx: Int, cy: Int, radius: Int, color: Int) {
            for (y in cy - radius..cy + radius) for (x in cx - radius..cx + radius) {
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= radius * radius) {
                    pixels[y * width + x] = color
                }
            }
        }
        disc(80, 110, 8, 0xffe02020.toInt())
        disc(150, 160, 8, 0xff202020.toInt())
        disc(110, 210, 8, 0xffeeeeee.toInt())
        disc(190, 210, 9, 0xff28c85a.toInt())
        return RasterImage(width, height, pixels)
    }

    @Test fun detectsSquareBoardAndFourDiscColorClasses() {
        val result = BoardVisionDetector().detect(syntheticBoard())
        assertNotNull(result.boardBounds)
        assertEquals(4, result.pockets.size)
        assertTrue(result.pockets.all { it.source == PocketEstimateSource.BOARD_CORNER_GEOMETRY })
        assertEquals(4, result.discs.size)
        assertTrue(result.discs.any { it.color == DiscColor.RED })
        assertTrue(result.discs.any { it.color == DiscColor.DARK })
        assertTrue(result.discs.any { it.color == DiscColor.LIGHT })
        assertTrue(result.discs.any { it.color == DiscColor.GREEN })
    }

    @Test fun refusesToInventBoardForUniformImage() {
        val image = RasterImage(160, 160, IntArray(160 * 160) { 0xff202020.toInt() })
        val result = BoardVisionDetector().detect(image)
        assertNull(result.boardBounds)
        assertTrue(result.discs.isEmpty())
    }

    @Test fun discCoordinatesAreReturnedInSourcePixels() {
        val result = BoardVisionDetector().detect(syntheticBoard())
        val red = result.discs.single { it.color == DiscColor.RED }
        assertEquals(80.0, red.centerX, 1.5)
        assertEquals(110.0, red.centerY, 1.5)
        assertTrue(red.confidence > 0.5)
    }
}
