package com.example.poolengine

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoolPhysicsEngineTest {
    @Test fun stationaryBallsProducePaths() {
        val table = PoolTable(100.0, 50.0, emptyList())
        val ball = PoolBall(1, Vec2(20.0, 20.0), radius = 2.0)
        val result = PoolPhysicsEngine.simulate(table, listOf(ball))
        assertNotNull(result.paths[1])
        assertTrue(result.paths[1]!!.points.isNotEmpty())
    }

    @Test fun movingBallPathIsRecorded() {
        val table = PoolTable(100.0, 50.0, emptyList())
        val ball = PoolBall(1, Vec2(20.0, 20.0), Vec2(30.0, 0.0), 2.0)
        val result = PoolPhysicsEngine.simulate(table, listOf(ball))
        assertTrue(result.paths[1]!!.points.size > 1)
    }
}
