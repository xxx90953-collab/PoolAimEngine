package com.example.poolaimapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PoolGameStateTrackerTest {
    private fun ball(
        x: Float,
        number: Int? = null,
        group: BallGroup = BallGroup.SOLID,
        colorName: String = "أصفر",
        confidence: Float = 0.42f
    ) = DetectedBall(
        x = x,
        y = 100f,
        radius = 12f,
        color = 0,
        number = number,
        group = group,
        colorName = colorName,
        confidence = confidence
    )

    @Test
    fun unknownBallIsDisplayedAndSurvivesBriefDetectorDropouts() {
        val tracker = PoolGameStateTracker(maxMissingFrames = 2)

        val first = tracker.update(listOf(ball(80f)))
        assertEquals(1, first.detections.size)
        assertTrue(first.identifiedDetections.isEmpty())

        val missedOnce = tracker.update(emptyList())
        assertEquals(1, missedOnce.detections.size)
        assertTrue(missedOnce.identifiedDetections.isEmpty())

        val missedTwice = tracker.update(emptyList())
        assertEquals(1, missedTwice.detections.size)

        val expired = tracker.update(emptyList())
        assertTrue(expired.detections.isEmpty())
    }

    @Test
    fun nearbyAnonymousTrackIsPromotedWhenNumberBecomesReadable() {
        val tracker = PoolGameStateTracker()

        tracker.update(listOf(ball(80f)))
        val identified = tracker.update(
            listOf(ball(82f, number = 3, confidence = 0.88f))
        )

        assertEquals(1, identified.detections.size)
        assertEquals(1, identified.identifiedDetections.size)
        assertEquals(3, identified.identifiedDetections.single().number)
        assertFalse(identified.identifiedDetections.single().group == BallGroup.NONE)
    }

    @Test
    fun cueBallIsSeparatedAsConfirmedIdentity() {
        val tracker = PoolGameStateTracker()
        val frame = tracker.update(
            listOf(ball(100f, group = BallGroup.CUE, colorName = "أبيض", confidence = 0.82f))
        )

        assertEquals(1, frame.detections.size)
        assertEquals(1, frame.identifiedDetections.size)
        assertEquals(BallGroup.CUE, frame.identifiedDetections.single().group)
        assertEquals(null, frame.identifiedDetections.single().number)
    }
}
