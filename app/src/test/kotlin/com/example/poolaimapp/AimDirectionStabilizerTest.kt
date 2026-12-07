package com.example.poolaimapp

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class AimDirectionStabilizerTest {
    @Test
    fun firstReliableDirectionIsAccepted() {
        val stabilizer = AimDirectionStabilizer()
        val result = stabilizer.update(AimDirection(0.4f, 0.8f))
        assertNotNull(result)
        assertTrue(result!!.confidence >= 0.8f)
    }

    @Test
    fun lowConfidenceOppositeJumpDoesNotFlipAim() {
        val stabilizer = AimDirectionStabilizer()
        stabilizer.update(AimDirection(0f, 0.9f))
        val result = stabilizer.update(AimDirection(PI.toFloat(), 0.3f))
        assertNotNull(result)
        assertTrue(kotlin.math.abs(result!!.angleRadians) < 0.2f)
    }

    @Test
    fun resetClearsPreviousDirection() {
        val stabilizer = AimDirectionStabilizer()
        stabilizer.update(AimDirection(1f, 0.9f))
        stabilizer.reset()
        val result = stabilizer.update(null)
        org.junit.Assert.assertEquals(null, result)
    }
}
