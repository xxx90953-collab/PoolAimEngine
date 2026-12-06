package com.example.poolengine

import kotlin.math.*

data class ShotPlan(
    val targetBallId: Int,
    val pocketId: Int,
    val ghostBallPosition: Vec2,
    val cueDirection: Vec2,
    val objectDirection: Vec2,
    val cutAngleDegrees: Double,
    val cuePathClear: Boolean,
    val objectPathClear: Boolean,
    val cueDistance: Double,
    val objectDistance: Double,
    val score: Double
)

data class PlannerConfig(
    val clearanceMargin: Double = 0.5,
    val anglePenalty: Double = 1.5,
    val distancePenalty: Double = 1.0,
    val blockedPathPenalty: Double = 1_000_000.0
)

object PoolShotPlanner {
    fun planAllShots(
        cueBall: PoolBall,
        objectBalls: List<PoolBall>,
        pockets: List<PoolPocket>,
        allBalls: List<PoolBall>,
        config: PlannerConfig = PlannerConfig()
    ): List<ShotPlan> {
        val plans = mutableListOf<ShotPlan>()
        for (target in objectBalls) {
            if (target.id == cueBall.id || target.pocketed) continue
            for (pocket in pockets) {
                buildPlan(cueBall, target, pocket, allBalls, config)?.let(plans::add)
            }
        }
        return plans.sortedBy { it.score }
    }

    fun findBestShot(
        cueBall: PoolBall,
        objectBalls: List<PoolBall>,
        pockets: List<PoolPocket>,
        allBalls: List<PoolBall>,
        config: PlannerConfig = PlannerConfig()
    ): ShotPlan? = planAllShots(cueBall, objectBalls, pockets, allBalls, config)
        .firstOrNull { it.cuePathClear && it.objectPathClear }

    private fun buildPlan(
        cue: PoolBall,
        target: PoolBall,
        pocket: PoolPocket,
        allBalls: List<PoolBall>,
        config: PlannerConfig
    ): ShotPlan? {
        val toPocket = pocket.position - target.position
        val objectDistance = toPocket.length()
        if (objectDistance <= 1e-8 || objectDistance <= target.radius) return null

        val objectDirection = toPocket.normalized()
        val ghost = target.position - objectDirection * (cue.radius + target.radius)
        val cueVector = ghost - cue.position
        val cueDistance = cueVector.length()
        if (cueDistance <= 1e-8) return null

        val cueDirection = cueVector.normalized()
        val cueClear = pathClear(
            cue.position, ghost, allBalls, setOf(cue.id, target.id),
            cue.radius + config.clearanceMargin
        )
        val objectClear = pathClear(
            target.position, pocket.position, allBalls, setOf(cue.id, target.id),
            target.radius + config.clearanceMargin
        )

        val angle = Math.toDegrees(
            acos(cueDirection.dot(objectDirection).coerceIn(-1.0, 1.0))
        )
        val score = cueDistance * config.distancePenalty +
            objectDistance * config.distancePenalty +
            angle * config.anglePenalty +
            (if (cueClear) 0.0 else config.blockedPathPenalty) +
            (if (objectClear) 0.0 else config.blockedPathPenalty)

        return ShotPlan(
            target.id, pocket.id, ghost, cueDirection, objectDirection,
            angle, cueClear, objectClear, cueDistance, objectDistance, score
        )
    }

    private fun pathClear(
        start: Vec2,
        end: Vec2,
        balls: List<PoolBall>,
        ignoredIds: Set<Int>,
        clearanceRadius: Double
    ): Boolean {
        for (ball in balls) {
            if (ball.pocketed || ball.id in ignoredIds) continue
            if (distancePointToSegment(ball.position, start, end) <
                clearanceRadius + ball.radius) return false
        }
        return true
    }
}
