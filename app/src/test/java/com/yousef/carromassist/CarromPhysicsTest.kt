package com.yousef.carromassist

import org.junit.Assert.*
import org.junit.Test

class CarromPhysicsTest {
    @Test fun stationaryDiscRemainsStationary() {
        val disc = Disc("white", Vec2(0.5, 0.5))
        val result = CarromPhysics().simulate(listOf(disc), 1.0)
        assertEquals(Vec2(0.5, 0.5), result.stopped["white"])
        assertTrue(result.pocketed.isEmpty())
    }

    @Test fun movingDiscSlowsUnderFriction() {
        val disc = Disc("white", Vec2(0.5, 0.5), Vec2(0.2, 0.0))
        val result = CarromPhysics().simulate(listOf(disc), 3.0)
        assertTrue(result.stopped.getValue("white").x > 0.5)
        assertTrue(result.stopped.getValue("white").x < 0.8)
    }

    @Test fun collisionTransfersMotionToTarget() {
        val striker = Disc("striker", Vec2(0.3, 0.5), Vec2(0.5, 0.0), isStriker = true)
        val target = Disc("target", Vec2(0.38, 0.5))
        val result = CarromPhysics(friction = 0.05).simulate(listOf(striker, target), 1.0)
        assertTrue(result.paths.first { it.discId == "target" }.points.any { it.position.x > 0.38 })
    }

    @Test fun pocketedDiscIsReported() {
        val board = Board()
        val pocket = board.pockets.first()
        val disc = Disc("red", Vec2(pocket.center.x + 0.01, pocket.center.y + 0.01), radius = 0.018)
        val result = CarromPhysics(board).simulate(listOf(disc), 0.1)
        assertEquals(pocket.id, result.pocketed["red"])
    }

    @Test fun plannerReturnsCandidateForSimplePosition() {
        val striker = Disc("striker", Vec2(0.5, 0.82), radius = 0.018, isStriker = true)
        val target = Disc("target", Vec2(0.5, 0.5))
        val plan = ShotPlanner().bestShot(striker, listOf(target))
        assertNotNull(plan)
        assertEquals("target", plan!!.targetDiscId)
    }
}
