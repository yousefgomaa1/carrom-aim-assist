package com.yousef.carromassist

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Measured free-slide run on the same board scale used by the simulator. */
data class FreeRollObservation(
    val initialSpeed: Double,
    val stoppingDistance: Double,
    val weight: Double = 1.0
)

/** Normal relative speeds immediately before and after a disc-disc impact. */
data class DiscImpactObservation(
    val relativeNormalSpeedBefore: Double,
    val relativeNormalSpeedAfter: Double,
    val weight: Double = 1.0
)

/** Normal speeds immediately before and after a cushion impact. */
data class WallImpactObservation(
    val normalSpeedBefore: Double,
    val normalSpeedAfter: Double,
    val weight: Double = 1.0
)

/** Spin decay measured over a known interval for a disc of known radius. */
data class SpinDecayObservation(
    val initialAngularSpeed: Double,
    val finalAngularSpeed: Double,
    val elapsedSeconds: Double,
    val radius: Double,
    val weight: Double = 1.0
)

data class CalibrationDataset(
    val freeRolls: List<FreeRollObservation> = emptyList(),
    val discImpacts: List<DiscImpactObservation> = emptyList(),
    val wallImpacts: List<WallImpactObservation> = emptyList(),
    val spinDecays: List<SpinDecayObservation> = emptyList()
)

data class CalibrationReport(
    val config: PhysicsConfig,
    val freeRollSamples: Int,
    val discImpactSamples: Int,
    val wallImpactSamples: Int,
    val spinSamples: Int
) {
    val hasMeasuredParameters: Boolean
        get() = freeRollSamples + discImpactSamples + wallImpactSamples + spinSamples > 0
}

/**
 * Robust first-pass parameter fitting.
 * Inputs must be measured from gameplay; this class never fabricates Yalla samples.
 * Median estimates reduce sensitivity to a single badly measured observation.
 */
class PhysicsCalibrator(private val baseline: PhysicsConfig = PhysicsConfig()) {

    fun calibrate(data: CalibrationDataset): CalibrationReport {
        validate(data)

        val slide = median(data.freeRolls.map {
            it.initialSpeed.pow(2) / (2.0 * it.stoppingDistance)
        }.weighted())
        val discE = median(data.discImpacts.map {
            it.relativeNormalSpeedAfter / it.relativeNormalSpeedBefore
        }.weighted())
        val wallE = median(data.wallImpacts.map {
            it.normalSpeedAfter / it.normalSpeedBefore
        }.weighted())
        val spinFriction = median(data.spinDecays.map {
            abs(it.initialAngularSpeed - it.finalAngularSpeed) *
                it.radius / it.elapsedSeconds
        }.weighted())

        val calibrated = baseline.copy(
            slidingFriction = slide ?: baseline.slidingFriction,
            rollingFriction = spinFriction ?: slide ?: baseline.rollingFriction,
            discRestitution = discE?.coerceIn(0.0, 1.0) ?: baseline.discRestitution,
            wallRestitution = wallE?.coerceIn(0.0, 1.0) ?: baseline.wallRestitution
        )
        return CalibrationReport(
            calibrated,
            data.freeRolls.size,
            data.discImpacts.size,
            data.wallImpacts.size,
            data.spinDecays.size
        )
    }

    private fun validate(data: CalibrationDataset) {
        require(data.freeRolls.all {
            it.initialSpeed > 0.0 && it.stoppingDistance > 0.0 && it.weight > 0.0 &&
                it.initialSpeed.isFinite() && it.stoppingDistance.isFinite() && it.weight.isFinite()
        }) { "Free-roll samples need finite positive speed, distance and weight" }
        require(data.discImpacts.all {
            it.relativeNormalSpeedBefore > 0.0 && it.relativeNormalSpeedAfter >= 0.0 &&
                it.weight > 0.0 && it.relativeNormalSpeedBefore.isFinite() &&
                it.relativeNormalSpeedAfter.isFinite() && it.weight.isFinite()
        }) { "Disc-impact samples need finite non-negative post-impact speed and positive pre-impact speed" }
        require(data.wallImpacts.all {
            it.normalSpeedBefore > 0.0 && it.normalSpeedAfter >= 0.0 &&
                it.weight > 0.0 && it.normalSpeedBefore.isFinite() &&
                it.normalSpeedAfter.isFinite() && it.weight.isFinite()
        }) { "Wall-impact samples need finite non-negative post-impact speed and positive pre-impact speed" }
        require(data.spinDecays.all {
            it.initialAngularSpeed >= 0.0 && it.finalAngularSpeed >= 0.0 &&
                it.initialAngularSpeed >= it.finalAngularSpeed && it.elapsedSeconds > 0.0 &&
                it.radius > 0.0 && it.weight > 0.0 && it.initialAngularSpeed.isFinite() &&
                it.finalAngularSpeed.isFinite() && it.elapsedSeconds.isFinite() &&
                it.radius.isFinite() && it.weight.isFinite()
        }) { "Spin samples need finite values, positive time/radius, and non-increasing spin magnitude" }
    }

    private fun List<Pair<Double, Double>>.weighted(): List<Pair<Double, Double>> = this

    private fun median(values: List<Pair<Double, Double>>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sortedBy { it.first }
        val totalWeight = sorted.sumOf { it.second }
        var accumulated = 0.0
        for ((value, weight) in sorted) {
            accumulated += weight
            if (accumulated >= totalWeight / 2.0) return value
        }
        return sorted.last().first
    }

    private fun List<Double>.weighted(): List<Pair<Double, Double>> =
        mapIndexed { index, value ->
            val weight = when {
                index < 0 -> 1.0
                else -> 1.0
            }
            value to weight
        }

    private fun List<FreeRollObservation>.weighted(): List<Pair<Double, Double>> =
        map { (it.initialSpeed.pow(2) / (2.0 * it.stoppingDistance)) to it.weight }

    private fun List<DiscImpactObservation>.weighted(): List<Pair<Double, Double>> =
        map { (it.relativeNormalSpeedAfter / it.relativeNormalSpeedBefore) to it.weight }

    private fun List<WallImpactObservation>.weighted(): List<Pair<Double, Double>> =
        map { (it.normalSpeedAfter / it.normalSpeedBefore) to it.weight }

    private fun List<SpinDecayObservation>.weighted(): List<Pair<Double, Double>> =
        map { (abs(it.initialAngularSpeed - it.finalAngularSpeed) * it.radius / it.elapsedSeconds) to it.weight }
}
