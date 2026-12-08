package com.example.poolaimapp

import org.junit.Assert.assertTrue
import org.junit.Test

class PoolShotPlannerObstacleTest {
    private val geometry = TableGeometry.rectangularSixPocket(
        TableBounds(0.02f, 0.02f, 0.98f, 0.98f), 0.02f
    )

    @Test
    fun unknownBallBlocksTargetRouteButIsNeverSelectedAsTarget() {
        val cue = PoolBall.create(0, TablePoint(0.20f, 0.50f), 0.02f, PoolGameMode.EIGHT_BALL)
        val target = PoolBall.create(1, TablePoint(0.50f, 0.50f), 0.02f, PoolGameMode.EIGHT_BALL)
        val unknown = PoolBall(-1, TablePoint(0.50f, 0.72f), 0.02f, BallGroup.NONE)

        val shots = PoolShotPlanner.findDirectShots(
            geometry, listOf(cue, target, unknown), PoolGameMode.EIGHT_BALL
        )

        assertTrue(shots.none { it.pocket.id == 5 })
        assertTrue(shots.all { it.targetBall.number == 1 })
    }

    @Test
    fun cueBallIsConsideredAnObstacleOnTargetBallRoute() {
        val cue = PoolBall.create(0, TablePoint(0.50f, 0.72f), 0.02f, PoolGameMode.EIGHT_BALL)
        val target = PoolBall.create(1, TablePoint(0.50f, 0.50f), 0.02f, PoolGameMode.EIGHT_BALL)

        val shots = PoolShotPlanner.findDirectShots(
            geometry, listOf(cue, target), PoolGameMode.EIGHT_BALL
        )

        assertTrue(shots.none { it.pocket.id == 5 })
    }
}
