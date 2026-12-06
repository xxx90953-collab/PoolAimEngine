package com.example.poolengine

import kotlin.math.*

data class PoolBall(
    val id: Int,
    var position: Vec2,
    var velocity: Vec2 = Vec2(0.0, 0.0),
    val radius: Double,
    var pocketed: Boolean = false
)

data class PoolPocket(val id: Int, val position: Vec2, val captureRadius: Double)

data class PoolTable(
    val width: Double,
    val height: Double,
    val pockets: List<PoolPocket>,
    val cushionRestitution: Double = 0.88,
    val ballRestitution: Double = 0.96,
    val railOpeningRadius: Double = 1.35
) {
    init {
        require(width > 0 && height > 0)
        require(cushionRestitution in 0.0..1.0)
        require(ballRestitution in 0.0..1.0)
    }
}

data class PhysicsConfig(
    val maxTimeSeconds: Double = 12.0,
    val timeStepSeconds: Double = 1.0 / 180.0,
    val frictionDeceleration: Double = 10.0,
    val stopSpeed: Double = 2.0,
    val pointsEveryNSteps: Int = 3,
    val maxSteps: Int = 2160
)

data class BallPath(val ballId: Int, val points: List<Vec2>, val pocketed: Boolean)
data class SimulationResult(val paths: Map<Int, BallPath>, val elapsedSeconds: Double)

object PoolPhysicsEngine {
    fun simulate(
        table: PoolTable,
        inputBalls: List<PoolBall>,
        config: PhysicsConfig = PhysicsConfig()
    ): SimulationResult {
        require(inputBalls.map { it.id }.distinct().size == inputBalls.size) {
            "Ball IDs must be unique"
        }
        require(inputBalls.all { it.radius > 0 && it.position.isFinite() && it.velocity.isFinite() })
        require(config.timeStepSeconds > 0 && config.maxTimeSeconds > 0)
        require(config.maxSteps > 0 && config.pointsEveryNSteps > 0)

        val balls = inputBalls.map { it.copy() }
        val paths = balls.associate { it.id to mutableListOf(it.position) }
        val dt = config.timeStepSeconds
        var elapsed = 0.0
        var step = 0

        while (elapsed < config.maxTimeSeconds && step < config.maxSteps) {
            val moving = balls.any { !it.pocketed && it.velocity.length() > config.stopSpeed }
            if (!moving) break

            for (ball in balls) {
                if (ball.pocketed) continue
                val speed = ball.velocity.length()
                if (speed > 0.0) {
                    val nextSpeed = max(0.0, speed - config.frictionDeceleration * dt)
                    ball.velocity = if (nextSpeed <= config.stopSpeed) Vec2(0.0, 0.0)
                                    else ball.velocity.normalized() * nextSpeed
                }
                ball.position += ball.velocity * dt
            }

            for (ball in balls) {
                if (ball.pocketed) continue
                val pocket = table.pockets.firstOrNull {
                    ball.position.distanceTo(it.position) <= it.captureRadius
                }
                if (pocket != null) {
                    ball.pocketed = true
                    ball.velocity = Vec2(0.0, 0.0)
                }
            }

            for (ball in balls) {
                if (!ball.pocketed) resolveCushions(table, ball)
            }

            repeat(2) {
                for (i in 0 until balls.size) {
                    for (j in i + 1 until balls.size) {
                        val a = balls[i]
                        val b = balls[j]
                        if (!a.pocketed && !b.pocketed) resolveBallCollision(a, b, table.ballRestitution)
                    }
                }
            }

            step++
            if (step % config.pointsEveryNSteps == 0) {
                for (ball in balls) {
                    if (!ball.pocketed) paths[ball.id]?.add(ball.position)
                }
            }
            elapsed += dt
        }

        val result = balls.associate { ball ->
            ball.id to BallPath(ball.id, paths[ball.id].orEmpty().toList(), ball.pocketed)
        }
        return SimulationResult(result, elapsed)
    }

    private fun resolveCushions(table: PoolTable, ball: PoolBall) {
        val r = ball.radius
        val p = ball.position
        val nearLeftPocket = table.pockets.any { abs(it.position.x) <= table.railOpeningRadius * r && abs(it.position.y - p.y) < table.railOpeningRadius * r }
        val nearRightPocket = table.pockets.any { abs(it.position.x - table.width) <= table.railOpeningRadius * r && abs(it.position.y - p.y) < table.railOpeningRadius * r }
        val nearTopPocket = table.pockets.any { abs(it.position.y) <= table.railOpeningRadius * r && abs(it.position.x - p.x) < table.railOpeningRadius * r }
        val nearBottomPocket = table.pockets.any { abs(it.position.y - table.height) <= table.railOpeningRadius * r && abs(it.position.x - p.x) < table.railOpeningRadius * r }

        if (p.x < r && !nearLeftPocket) {
            ball.position = Vec2(r, p.y)
            if (ball.velocity.x < 0) ball.velocity = Vec2(-ball.velocity.x * table.cushionRestitution, ball.velocity.y)
        } else if (p.x > table.width - r && !nearRightPocket) {
            ball.position = Vec2(table.width - r, p.y)
            if (ball.velocity.x > 0) ball.velocity = Vec2(-ball.velocity.x * table.cushionRestitution, ball.velocity.y)
        }

        if (ball.position.y < r && !nearTopPocket) {
            ball.position = Vec2(ball.position.x, r)
            if (ball.velocity.y < 0) ball.velocity = Vec2(ball.velocity.x, -ball.velocity.y * table.cushionRestitution)
        } else if (ball.position.y > table.height - r && !nearBottomPocket) {
            ball.position = Vec2(ball.position.x, table.height - r)
            if (ball.velocity.y > 0) ball.velocity = Vec2(ball.velocity.x, -ball.velocity.y * table.cushionRestitution)
        }
    }

    private fun resolveBallCollision(a: PoolBall, b: PoolBall, restitution: Double) {
        val delta = b.position - a.position
        val distance = delta.length()
        val minDistance = a.radius + b.radius
        if (distance >= minDistance || distance <= 1e-10) return

        val normal = delta / distance
        val overlap = minDistance - distance
        a.position -= normal * (overlap * 0.5)
        b.position += normal * (overlap * 0.5)

        val relativeVelocity = b.velocity - a.velocity
        val alongNormal = relativeVelocity.dot(normal)
        if (alongNormal >= 0.0) return

        val impulseMagnitude = -(1.0 + restitution) * alongNormal / 2.0
        val impulse = normal * impulseMagnitude
        a.velocity -= impulse
        b.velocity += impulse
    }
}
