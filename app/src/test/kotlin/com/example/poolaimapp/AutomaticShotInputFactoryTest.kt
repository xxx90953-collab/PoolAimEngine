package com.example.poolaimapp

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomaticShotInputFactoryTest {
    @Test
    fun unreadableBallIsKeptAsAnonymousCollisionObstacle() {
        val detections = listOf(
            DetectedBall(250f, 500f, 12f, Color.WHITE, group = BallGroup.CUE,
                colorName = "أبيض", confidence = 0.82f),
            DetectedBall(720f, 500f, 12f, Color.YELLOW, number = 1,
                group = BallGroup.SOLID, colorName = "أصفر", confidence = 0.88f),
            DetectedBall(470f, 500f, 12f, Color.BLUE,
                group = BallGroup.NONE, colorName = "أزرق", confidence = 0.42f)
        )

        val input = AutomaticShotInputFactory.create(
            detections, 1000, 1000, PoolGameMode.EIGHT_BALL,
            TableBounds(0.05f, 0.05f, 0.95f, 0.95f)
        )

        assertTrue(input != null)
        val anonymous = input!!.balls.filter { it.number < 0 }
        assertEquals(1, anonymous.size)
        assertEquals(BallGroup.NONE, anonymous.single().group)
        assertEquals(0.47f, anonymous.single().position.x, 0.0001f)
        assertEquals(3, input.balls.size)
    }
}
