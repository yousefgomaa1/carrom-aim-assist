package com.yousef.carromassist

import org.junit.Assert.*
import org.junit.Test

class BoardAnalysisDataTest {
    @Test fun mapsGreenStrikerAndCoinsIntoNormalizedBoardCoordinates() {
        val detection = BoardDetection(
            PixelBounds(10, 20, 210, 220),
            listOf(
                DetectedDisc(DiscColor.GREEN, 110.0, 180.0, 10.0, 0.9, PixelBounds(100, 170, 120, 190)),
                DetectedDisc(DiscColor.RED, 60.0, 70.0, 9.0, 0.8, PixelBounds(51, 61, 69, 79))
            ),
            "ok",
            listOf(DetectedPocket("top-left", 19.0, 29.0, 9.4, 0.35, PocketEstimateSource.BOARD_CORNER_GEOMETRY))
        )
        val mapped = VisionPhysicsMapper.map(detection)!!
        assertNotNull(mapped.striker)
        assertTrue(mapped.striker!!.isStriker)
        assertEquals(0.5, mapped.striker!!.position.x, 0.001)
        assertEquals(0.8, mapped.striker!!.position.y, 0.001)
        assertEquals(1, mapped.targets.size)
        assertFalse(mapped.targets.single().isStriker)
        assertEquals(1, mapped.board.pockets.size)
        assertEquals("top-left", mapped.board.pockets.single().id)
    }

    @Test fun shotAdvisorRequiresDetectedStrikerAndTarget() {
        val bounds = PixelBounds(0, 0, 99, 99)
        val noStriker = MappedBoardState(Board(), null, emptyList(), bounds)
        assertNull(VisionShotAdvisor.suggest(noStriker))
        val noTarget = MappedBoardState(
            Board(),
            Disc("green-0", Vec2(0.5, 0.8), isStriker = true),
            emptyList(),
            bounds
        )
        assertNull(VisionShotAdvisor.suggest(noTarget))
    }

    @Test fun mapperReturnsNullWhenBoardWasNotDetected() {
        assertNull(VisionPhysicsMapper.map(BoardDetection(null, emptyList(), "no board")))
    }

    @Test fun jsonIncludesColorRolePixelAndNormalizedCoordinates() {
        val detection = BoardDetection(
            PixelBounds(0, 0, 99, 99),
            listOf(DetectedDisc(DiscColor.GREEN, 50.0, 75.0, 5.0, 0.95, PixelBounds(45, 70, 55, 80))),
            "green striker"
        )
        val json = BoardDetectionJson.encode(detection, 100, 100)
        assertTrue(json.contains("\"color\":\"GREEN\""))
        assertTrue(json.contains("\"role\":\"STRIKER\""))
        assertTrue(json.contains("\"pockets\":["))
        assertTrue(json.contains("\"normalizedX\":0.50505"))
        assertTrue(json.contains("\"normalizedY\":0.75758"))
    }

    @Test fun jsonEscapesMessageText() {
        val json = BoardDetectionJson.encode(BoardDetection(null, emptyList(), "bad \"frame\"\nretry"), 10, 20)
        assertTrue(json.contains("bad \\\"frame\\\"\\nretry"))
    }
}
