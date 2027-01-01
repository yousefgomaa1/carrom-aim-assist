package com.yousef.carromassist

import org.junit.Assert.*
import org.junit.Test

class PhysicsCalibratorTest {
    @Test fun emptyDatasetKeepsBaselineAndReportsNoMeasurements() {
        val baseline = PhysicsConfig()
        val report = PhysicsCalibrator(baseline).calibrate(CalibrationDataset())
        assertEquals(baseline, report.config)
        assertFalse(report.hasMeasuredParameters)
    }

    @Test fun freeRollEstimatesConstantDeceleration() {
        val report = PhysicsCalibrator().calibrate(
            CalibrationDataset(freeRolls = listOf(FreeRollObservation(2.0, 4.0)))
        )
        assertEquals(0.5, report.config.slidingFriction, 1e-9)
        assertEquals(1, report.freeRollSamples)
    }

    @Test fun discAndWallRestitutionAreEstimatedFromSpeedRatios() {
        val report = PhysicsCalibrator().calibrate(
            CalibrationDataset(
                discImpacts = listOf(DiscImpactObservation(2.0, 1.6)),
                wallImpacts = listOf(WallImpactObservation(3.0, 2.1))
            )
        )
        assertEquals(0.8, report.config.discRestitution, 1e-9)
        assertEquals(0.7, report.config.wallRestitution, 1e-9)
    }

    @Test fun spinDecayEstimatesRollingFriction() {
        val report = PhysicsCalibrator().calibrate(
            CalibrationDataset(spinDecays = listOf(SpinDecayObservation(10.0, 8.0, 2.0, 0.02)))
        )
        assertEquals(0.02, report.config.rollingFriction, 1e-9)
    }

    @Test fun medianRejectsOneExtremeFreeRollMeasurement() {
        val report = PhysicsCalibrator().calibrate(
            CalibrationDataset(
                freeRolls = listOf(
                    FreeRollObservation(2.0, 4.0),
                    FreeRollObservation(2.0, 4.0),
                    FreeRollObservation(2.0, 0.1)
                )
            )
        )
        assertEquals(0.5, report.config.slidingFriction, 1e-9)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidFreeRollSampleIsRejected() {
        PhysicsCalibrator().calibrate(
            CalibrationDataset(freeRolls = listOf(FreeRollObservation(0.0, 1.0)))
        )
    }

    @Test fun missingMeasurementTypesKeepTheirBaselineValues() {
        val baseline = PhysicsConfig(discRestitution = 0.83, wallRestitution = 0.71)
        val report = PhysicsCalibrator(baseline).calibrate(
            CalibrationDataset(freeRolls = listOf(FreeRollObservation(2.0, 4.0)))
        )
        assertEquals(0.83, report.config.discRestitution, 1e-9)
        assertEquals(0.71, report.config.wallRestitution, 1e-9)
    }
}
