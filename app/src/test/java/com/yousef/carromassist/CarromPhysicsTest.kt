package com.yousef.carromassist

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class CarromPhysicsTest {
    @Test fun stationaryDiscRemainsStationary() {
        val result = CarromPhysics().simulate(listOf(Disc("white", Vec2(0.5, 0.5))), 1.0)
        assertEquals(Vec2(0.5, 0.5), result.stopped["white"])
        assertTrue(result.pocketed.isEmpty())
    }

    @Test fun movingDiscSlowsUnderFriction() {
        val result = CarromPhysics().simulate(listOf(Disc("white", Vec2(0.5, 0.5), Vec2(0.2, 0.0))), 3.0)
        assertTrue(result.stopped.getValue("white").x > 0.5)
        assertTrue(result.stopped.getValue("white").x < 0.8)
    }

    @Test fun collisionTransfersMotionToTarget() {
        val striker = Disc("striker", Vec2(0.3, 0.5), Vec2(0.5, 0.0), isStriker = true)
        val target = Disc("target", Vec2(0.38, 0.5))
        val result = CarromPhysics(friction = 0.05).simulate(listOf(striker, target), 1.0)
        assertTrue(result.paths.first { it.discId == "target" }.points.any { it.position.x > 0.38 })
    }

    @Test fun stationaryDiscInsidePocketIsCapturedBeforeEarlyExit() {
        val pocket = Board().pockets.first()
        val disc = Disc("red", Vec2(pocket.center.x + 0.01, pocket.center.y + 0.01))
        val result = CarromPhysics().simulate(listOf(disc), 0.1)
        assertEquals(pocket.id, result.pocketed["red"])
    }

    @Test fun spinIsPreservedAndDecays() {
        val disc = Disc("spinner", Vec2(0.5, 0.5), Vec2(0.1, 0.0), angularVelocity = 4.0)
        val result = CarromPhysics().simulate(listOf(disc), 0.5)
        assertTrue(result.paths.single().points.any { abs(it.angleRadians) > 0.0 })
    }

    @Test fun glancingCollisionTransfersSpin() {
        val a = Disc("a", Vec2(0.3, 0.48), Vec2(0.5, 0.0))
        val b = Disc("b", Vec2(0.38, 0.5))
        val result = CarromPhysics(config = PhysicsConfig(discFriction = 0.25)).simulate(listOf(a, b), 0.5)
        assertTrue(result.paths.first { it.discId == "b" }.points.any { abs(it.angleRadians) > 1e-8 })
    }

    @Test fun unequalMassCollisionUsesMasses() {
        val light = Disc("light", Vec2(0.3, 0.5), Vec2(0.5, 0.0), mass = 1.0)
        val heavy = Disc("heavy", Vec2(0.38, 0.5), mass = 3.0)
        val result = CarromPhysics(config = PhysicsConfig(slidingFriction = 0.0, rollingFriction = 0.0))
            .simulate(listOf(light, heavy), 0.3)
        val lightPath = result.paths.first { it.discId == "light" }.points
        val heavyPath = result.paths.first { it.discId == "heavy" }.points
        assertTrue(heavyPath.last().position.x > 0.38)
        assertTrue(lightPath.last().position.x < 0.32)
    }

    @Test fun plannerReturnsCandidateForSimplePosition() {
        val striker = Disc("striker", Vec2(0.5, 0.82), radius = 0.018, isStriker = true)
        val target = Disc("target", Vec2(0.5, 0.5))
        assertNotNull(ShotPlanner().bestShot(striker, listOf(target)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateDiscIdsAreRejected() {
        CarromPhysics().simulate(listOf(Disc("same", Vec2(0.2, 0.2)), Disc("same", Vec2(0.7, 0.7))))
    }
}
