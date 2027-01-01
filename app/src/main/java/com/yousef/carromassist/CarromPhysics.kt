package com.yousef.carromassist

import kotlin.math.*

/** Pure Kotlin 2-D carrom simulator. Coordinates are in board units, not pixels. */
data class Vec2(val x: Double, val y: Double) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Double) = Vec2(x * k, y * k)
    operator fun div(k: Double) = Vec2(x / k, y / k)
    fun dot(o: Vec2) = x * o.x + y * o.y
    fun length() = hypot(x, y)
    fun normalized(): Vec2 = if (length() < 1e-9) Vec2(0.0, 0.0) else this / length()
    fun distance(o: Vec2) = (this - o).length()
}

data class Disc(
    val id: String,
    var position: Vec2,
    var velocity: Vec2 = Vec2(0.0, 0.0),
    val radius: Double = 0.018,
    val isStriker: Boolean = false
)

data class Pocket(val id: String, val center: Vec2, val radius: Double = 0.047)

data class Board(
    val width: Double = 1.0,
    val height: Double = 1.0,
    val pockets: List<Pocket> = listOf(
        Pocket("top-left", Vec2(0.045, 0.045)),
        Pocket("top-right", Vec2(0.955, 0.045)),
        Pocket("bottom-left", Vec2(0.045, 0.955)),
        Pocket("bottom-right", Vec2(0.955, 0.955))
    )
)

data class PathPoint(val position: Vec2, val timeSeconds: Double)
data class DiscPath(val discId: String, val points: List<PathPoint>)
data class SimulationResult(
    val paths: List<DiscPath>,
    val pocketed: Map<String, String>,
    val stopped: Map<String, Vec2>,
    val durationSeconds: Double
)

data class ShotPlan(
    val angleRadians: Double,
    val initialSpeed: Double,
    val targetDiscId: String,
    val intendedPocketId: String,
    val result: SimulationResult,
    val score: Double
)

/**
 * Simplified planar model. It is deliberately deterministic and independent of Android APIs.
 * Friction is a constant deceleration; collisions use equal-mass impulse response.
 */
class CarromPhysics(
    private val board: Board = Board(),
    private val friction: Double = 0.32,
    private val wallRestitution: Double = 0.78,
    private val discRestitution: Double = 0.92,
    private val fixedStep: Double = 1.0 / 120.0
) {
    fun simulate(initial: List<Disc>, maxSeconds: Double = 12.0): SimulationResult {
        val discs = initial.map { it.copy(position = it.position, velocity = it.velocity) }.toMutableList()
        val points = discs.associate { it.id to mutableListOf(PathPoint(it.position, 0.0)) }
        val pocketed = linkedMapOf<String, String>()
        var t = 0.0
        val maxSteps = (maxSeconds / fixedStep).toInt()

        for (step in 0 until maxSteps) {
            if (discs.all { it.id in pocketed || it.velocity.length() < 0.003 }) break
            // Detect discs already inside a pocket before advancing (including stationary discs).
            for (d in discs) {
                if (d.id in pocketed) continue
                val enteredPocket = board.pockets.firstOrNull {
                    d.position.distance(it.center) <= it.radius * 0.78
                }
                if (enteredPocket != null) {
                    pocketed[d.id] = enteredPocket.id
                    d.velocity = Vec2(0.0, 0.0)
                }
            }
            for (d in discs) {
                if (d.id in pocketed) continue
                d.position = d.position + d.velocity * fixedStep
                applyWalls(d)
            }
            resolveDiscCollisions(discs, pocketed)
            for (d in discs) {
                if (d.id in pocketed) continue
                val pocket = board.pockets.firstOrNull { d.position.distance(it.center) <= it.radius * 0.78 }
                if (pocket != null) {
                    pocketed[d.id] = pocket.id
                    d.velocity = Vec2(0.0, 0.0)
                    continue
                }
                val speed = d.velocity.length()
                if (speed > 0.0) {
                    val next = max(0.0, speed - friction * fixedStep)
                    d.velocity = if (next < 0.003) Vec2(0.0, 0.0) else d.velocity * (next / speed)
                }
            }
            t += fixedStep
            for (d in discs) {
                val list = points.getValue(d.id)
                if (list.isEmpty() || list.last().position.distance(d.position) >= 0.004 || t >= maxSeconds) {
                    list.add(PathPoint(d.position, t))
                }
            }
        }
        val stopped = discs.filter { it.id !in pocketed }.associate { it.id to it.position }
        return SimulationResult(points.map { DiscPath(it.key, it.value.toList()) }, pocketed, stopped, t)
    }

    private fun applyWalls(d: Disc) {
        val minX = d.radius
        val maxX = board.width - d.radius
        val minY = d.radius
        val maxY = board.height - d.radius
        if (d.position.x < minX) {
            d.position = Vec2(minX, d.position.y)
            d.velocity = Vec2(abs(d.velocity.x) * wallRestitution, d.velocity.y)
        } else if (d.position.x > maxX) {
            d.position = Vec2(maxX, d.position.y)
            d.velocity = Vec2(-abs(d.velocity.x) * wallRestitution, d.velocity.y)
        }
        if (d.position.y < minY) {
            d.position = Vec2(d.position.x, minY)
            d.velocity = Vec2(d.velocity.x, abs(d.velocity.y) * wallRestitution)
        } else if (d.position.y > maxY) {
            d.position = Vec2(d.position.x, maxY)
            d.velocity = Vec2(d.velocity.x, -abs(d.velocity.y) * wallRestitution)
        }
    }

    private fun resolveDiscCollisions(discs: List<Disc>, pocketed: Map<String, String>) {
        for (i in 0 until discs.size) for (j in i + 1 until discs.size) {
            val a = discs[i]; val b = discs[j]
            if (a.id in pocketed || b.id in pocketed) continue
            val delta = b.position - a.position
            val distance = delta.length()
            val minDistance = a.radius + b.radius
            if (distance <= 1e-9 || distance >= minDistance) continue
            val normal = delta / distance
            val overlap = minDistance - distance
            a.position = a.position - normal * (overlap * 0.5)
            b.position = b.position + normal * (overlap * 0.5)
            val relative = (b.velocity - a.velocity).dot(normal)
            if (relative < 0.0) {
                val impulse = -(1.0 + discRestitution) * relative / 2.0
                a.velocity = a.velocity - normal * impulse
                b.velocity = b.velocity + normal * impulse
            }
        }
    }
}

/** Candidate search for direct potting shots. Results are hypotheses, not calibrated game advice. */
class ShotPlanner(private val physics: CarromPhysics = CarromPhysics()) {
    fun bestShot(
        striker: Disc,
        targets: List<Disc>,
        pockets: List<Pocket> = Board().pockets,
        speedCandidates: List<Double> = listOf(0.48, 0.62, 0.78, 0.94, 1.10)
    ): ShotPlan? {
        var best: ShotPlan? = null
        for (target in targets) for (pocket in pockets) {
            val targetToPocket = (pocket.center - target.position).normalized()
            if (targetToPocket.length() < 0.5) continue
            val contact = target.position - targetToPocket * (target.radius + striker.radius)
            val baseAngle = atan2(contact.y - striker.position.y, contact.x - striker.position.x)
            for (offsetDeg in -14..14 step 2) for (speed in speedCandidates) {
                val angle = baseAngle + Math.toRadians(offsetDeg.toDouble())
                val movingStriker = striker.copy(velocity = Vec2(cos(angle), sin(angle)) * speed)
                val result = physics.simulate(listOf(movingStriker) + targets)
                val pocketedTarget = result.pocketed[target.id]
                val finalTarget = result.stopped[target.id]
                val distancePenalty = if (finalTarget != null) finalTarget.distance(pocket.center) else 0.0
                val successBonus = if (pocketedTarget == pocket.id) 1000.0 else 0.0
                val otherPocketPenalty = if (pocketedTarget != null && pocketedTarget != pocket.id) 300.0 else 0.0
                val score = successBonus - distancePenalty * 100.0 - otherPocketPenalty - abs(offsetDeg) * 0.02 - speed * 0.01
                if (best == null || score > best!!.score) {
                    best = ShotPlan(angle, speed, target.id, pocket.id, result, score)
                }
            }
        }
        return best
    }
}
