package com.yousef.carromassist

import kotlin.math.*

/** Deterministic 2-D carrom model. Length, mass and time use consistent board units. */
data class Vec2(val x: Double, val y: Double) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Double) = Vec2(x * k, y * k)
    operator fun div(k: Double) = Vec2(x / k, y / k)
    fun dot(o: Vec2) = x * o.x + y * o.y
    fun cross(o: Vec2) = x * o.y - y * o.x
    fun length() = hypot(x, y)
    fun normalized(): Vec2 = if (length() < 1e-12) Vec2(0.0, 0.0) else this / length()
    fun distance(o: Vec2) = (this - o).length()
}

data class Disc(
    val id: String,
    var position: Vec2,
    var velocity: Vec2 = Vec2(0.0, 0.0),
    val radius: Double = 0.018,
    val isStriker: Boolean = false,
    val mass: Double = 1.0,
    var angularVelocity: Double = 0.0,
    var angleRadians: Double = 0.0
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
data class PathPoint(val position: Vec2, val timeSeconds: Double, val angleRadians: Double = 0.0)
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

data class PhysicsConfig(
    val slidingFriction: Double = 0.32,
    val rollingFriction: Double = 0.32,
    val discRestitution: Double = 0.92,
    val wallRestitution: Double = 0.78,
    /** Coulomb tangential impulse coefficient, not a measured Yalla value. */
    val discFriction: Double = 0.08,
    val wallFriction: Double = 0.06,
    val fixedStep: Double = 1.0 / 240.0,
    val solverIterations: Int = 8,
    val stopSpeed: Double = 0.003,
    val stopSpin: Double = 0.03,
    val maxAdaptiveSubsteps: Int = 32
) {
    init {
        require(slidingFriction >= 0 && rollingFriction >= 0)
        require(discRestitution in 0.0..1.0 && wallRestitution in 0.0..1.0)
        require(discFriction >= 0 && wallFriction >= 0)
        require(fixedStep > 0 && solverIterations > 0 && maxAdaptiveSubsteps > 0)
    }
}

/**
 * Physics core with linear/angular state, Coulomb friction impulses and adaptive
 * sub-stepping. Defaults are provisional; calibrate them against recorded game shots.
 */
class CarromPhysics(
    private val board: Board = Board(),
    private val config: PhysicsConfig = PhysicsConfig()
) {
    constructor(
        board: Board = Board(),
        friction: Double,
        wallRestitution: Double = 0.78,
        discRestitution: Double = 0.92,
        fixedStep: Double = 1.0 / 240.0
    ) : this(board, PhysicsConfig(
        slidingFriction = friction,
        rollingFriction = friction,
        wallRestitution = wallRestitution,
        discRestitution = discRestitution,
        fixedStep = fixedStep
    ))

    fun simulate(initial: List<Disc>, maxSeconds: Double = 12.0): SimulationResult {
        require(maxSeconds >= 0.0)
        require(initial.map { it.id }.toSet().size == initial.size) { "Disc IDs must be unique" }
        require(initial.all { it.radius > 0 && it.mass > 0 && it.position.x.isFinite() && it.position.y.isFinite() })
        val discs = initial.map { it.copy() }.toMutableList()
        val paths = discs.associate { it.id to mutableListOf(PathPoint(it.position, 0.0, 0.0)) }
        val pocketed = linkedMapOf<String, String>()
        capturePockets(discs, pocketed)
        var elapsed = 0.0
        val maxSteps = ceil(maxSeconds / config.fixedStep).toInt()

        for (step in 0 until maxSteps) {
            if (discs.all { it.id in pocketed || (it.velocity.length() <= config.stopSpeed && abs(it.angularVelocity) <= config.stopSpin) }) break
            val moving = discs.filter { it.id !in pocketed }
            val maxSpeed = moving.maxOfOrNull { it.velocity.length() } ?: 0.0
            val minRadius = moving.minOfOrNull { it.radius } ?: 1.0
            val substeps = ceil(maxSpeed * config.fixedStep / (minRadius * 0.35)).toInt()
                .coerceIn(1, config.maxAdaptiveSubsteps)
            val dt = config.fixedStep / substeps
            repeat(substeps) {
                capturePockets(discs, pocketed)
                for (d in discs) if (d.id !in pocketed) {
                    d.position = d.position + d.velocity * dt
                    d.angleRadians += d.angularVelocity * dt
                }
                repeat(config.solverIterations) {
                    resolveDiscCollisions(discs, pocketed)
                    for (d in discs) if (d.id !in pocketed) resolveWalls(d)
                }
                capturePockets(discs, pocketed)
                for (d in discs) if (d.id !in pocketed) applyFriction(d, dt)
                elapsed += dt
            }
            for (d in discs) {
                val list = paths.getValue(d.id)
                if (list.last().position.distance(d.position) >= 0.003 ||
                    abs(list.last().angleRadians - d.angleRadians) >= 0.08) {
                    list.add(PathPoint(d.position, elapsed, d.angleRadians))
                }
            }
        }
        val stopped = discs.filter { it.id !in pocketed }.associate { it.id to it.position }
        return SimulationResult(paths.map { DiscPath(it.key, it.value.toList()) }, pocketed, stopped, elapsed)
    }

    private fun capturePockets(discs: List<Disc>, pocketed: MutableMap<String, String>) {
        for (d in discs) {
            if (d.id in pocketed) continue
            val pocket = board.pockets.firstOrNull { d.position.distance(it.center) <= it.radius - d.radius * 0.15 }
            if (pocket != null) {
                pocketed[d.id] = pocket.id
                d.velocity = Vec2(0.0, 0.0)
                d.angularVelocity = 0.0
            }
        }
    }

    private fun applyFriction(d: Disc, dt: Double) {
        val speed = d.velocity.length()
        if (speed > 0.0) {
            val decel = if (abs(d.angularVelocity) > config.stopSpin) config.slidingFriction else config.rollingFriction
            val next = max(0.0, speed - decel * dt)
            d.velocity = if (next <= config.stopSpeed) Vec2(0.0, 0.0) else d.velocity * (next / speed)
        }
        val spinDecay = config.rollingFriction * dt / max(d.radius, 1e-6)
        d.angularVelocity = when {
            abs(d.angularVelocity) <= max(config.stopSpin, spinDecay) -> 0.0
            else -> d.angularVelocity - sign(d.angularVelocity) * spinDecay
        }
    }

    private fun resolveWalls(d: Disc) {
        val minX = d.radius
        val maxX = board.width - d.radius
        val minY = d.radius
        val maxY = board.height - d.radius
        if (d.position.x < minX) {
            d.position = Vec2(minX, d.position.y)
            wallImpulse(d, Vec2(1.0, 0.0))
        } else if (d.position.x > maxX) {
            d.position = Vec2(maxX, d.position.y)
            wallImpulse(d, Vec2(-1.0, 0.0))
        }
        if (d.position.y < minY) {
            d.position = Vec2(d.position.x, minY)
            wallImpulse(d, Vec2(0.0, 1.0))
        } else if (d.position.y > maxY) {
            d.position = Vec2(d.position.x, maxY)
            wallImpulse(d, Vec2(0.0, -1.0))
        }
    }

    private fun wallImpulse(d: Disc, normal: Vec2) {
        val vn = d.velocity.dot(normal)
        if (vn >= 0.0) return
        val invMass = 1.0 / d.mass
        val jn = -(1.0 + config.wallRestitution) * vn / invMass
        d.velocity = d.velocity + normal * (jn * invMass)
        val tangent = Vec2(-normal.y, normal.x)
        val contactVelocity = d.velocity.dot(tangent) - d.angularVelocity * d.radius
        val inertia = 0.5 * d.mass * d.radius * d.radius
        val jt = (-contactVelocity / (invMass + d.radius * d.radius / inertia))
            .coerceIn(-config.wallFriction * jn, config.wallFriction * jn)
        d.velocity = d.velocity + tangent * (jt * invMass)
        d.angularVelocity -= d.radius * jt / inertia
    }

    private fun resolveDiscCollisions(discs: List<Disc>, pocketed: Map<String, String>) {
        for (i in 0 until discs.size) for (j in i + 1 until discs.size) {
            val a = discs[i]; val b = discs[j]
            if (a.id in pocketed || b.id in pocketed) continue
            val delta = b.position - a.position
            val distance = delta.length()
            val minDistance = a.radius + b.radius
            if (distance >= minDistance) continue
            val normal = if (distance > 1e-10) delta / distance else Vec2(1.0, 0.0)
            val overlap = minDistance - distance
            val invA = 1.0 / a.mass
            val invB = 1.0 / b.mass
            val invTotal = invA + invB
            val correction = normal * (max(0.0, overlap - 1e-7) * 0.8 / invTotal)
            a.position = a.position - correction * invA
            b.position = b.position + correction * invB

            val relative = b.velocity - a.velocity
            val vn = relative.dot(normal)
            if (vn >= 0.0) continue
            val jn = -(1.0 + config.discRestitution) * vn / invTotal
            val normalImpulse = normal * jn
            a.velocity = a.velocity - normalImpulse * invA
            b.velocity = b.velocity + normalImpulse * invB

            val tangent = Vec2(-normal.y, normal.x)
            val ra = a.radius
            val rb = b.radius
            val inertiaA = 0.5 * a.mass * ra * ra
            val inertiaB = 0.5 * b.mass * rb * rb
            val tangentSpeed = (b.velocity - a.velocity).dot(tangent) -
                a.angularVelocity * ra - b.angularVelocity * rb
            val denom = invTotal + ra * ra / inertiaA + rb * rb / inertiaB
            val jt = (-tangentSpeed / denom).coerceIn(-config.discFriction * jn, config.discFriction * jn)
            val tangentImpulse = tangent * jt
            a.velocity = a.velocity - tangentImpulse * invA
            b.velocity = b.velocity + tangentImpulse * invB
            a.angularVelocity -= ra * jt / inertiaA
            b.angularVelocity -= rb * jt / inertiaB
        }
    }
}

/** Initial search implementation; score is a heuristic, not a calibrated success probability. */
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
                if (best == null || score > best.score) best = ShotPlan(angle, speed, target.id, pocket.id, result, score)
            }
        }
        return best
    }
}
