package com.example.poolaimapp

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

data class BallMotionInput(
    val ball: PoolBall,
    val vx: Float,
    val vy: Float,
    val spin: Float = 0f
)

data class MotionPoint(val timeSeconds: Float, val position: TablePoint)

enum class CollisionKind { BALL, CUSHION }

data class MotionCollision(
    val timeSeconds: Float,
    val kind: CollisionKind,
    val firstBallNumber: Int,
    val secondBallNumber: Int? = null,
    val position: TablePoint
)

data class BallFinalState(
    val ballNumber: Int,
    val position: TablePoint,
    val stopped: Boolean
)

data class PoolSimulationResult(
    val paths: Map<Int, List<MotionPoint>>,
    val collisions: List<MotionCollision>,
    val finalStates: List<BallFinalState>,
    val durationSeconds: Float,
    val reachedTimeLimit: Boolean
)

data class PoolPhysicsConfig(
    /** Deceleration in normalized table units per second squared. */
    val rollingFriction: Float = 0.18f,
    /** Fraction of normal speed retained after a cushion impact. */
    val cushionRestitution: Float = 0.78f,
    /** Fraction of normal relative speed retained after a ball collision. */
    val ballRestitution: Float = 0.96f,
    val timeStep: Float = 1f / 120f,
    val maxDurationSeconds: Float = 12f,
    /** Small spin-induced sideways acceleration scale; approximate, not game-calibrated. */
    val sideSpinCurve: Float = 0.025f,
    val stopSpeed: Float = 0.003f
) {
    init {
        require(rollingFriction >= 0f)
        require(cushionRestitution in 0f..1f)
        require(ballRestitution in 0f..1f)
        require(timeStep in 0.001f..0.05f)
        require(maxDurationSeconds > 0f)
        require(stopSpeed >= 0f)
    }
}

/**
 * Deterministic 2-D rolling-ball approximation.
 *
 * All positions, radii, and velocities use normalized screenshot coordinates.
 * This is a first physics layer: actual Miniclip calibration is still required
 * for friction, cushion response, spin, table geometry and shot power.
 */
object PoolPhysicsSimulator {
    private data class Body(
        val number: Int,
        val radius: Float,
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var spin: Float,
        var stopped: Boolean = false
    )

    fun simulate(
        geometry: TableGeometry,
        initial: Collection<BallMotionInput>,
        config: PoolPhysicsConfig = PoolPhysicsConfig()
    ): PoolSimulationResult {
        require(initial.map { it.ball.number }.toSet().size == initial.size) {
            "Each ball number must be unique."
        }
        require(initial.all { it.ball.radius > 0f })

        val bodies = initial.map {
            Body(
                number = it.ball.number,
                radius = it.ball.radius,
                x = it.ball.position.x,
                y = it.ball.position.y,
                vx = it.vx,
                vy = it.vy,
                spin = it.spin.coerceIn(-1f, 1f)
            )
        }.toMutableList()

        val paths = bodies.associate { it.number to mutableListOf(MotionPoint(0f, TablePoint(it.x, it.y))) }
        val collisions = mutableListOf<MotionCollision>()
        val dt = config.timeStep
        var time = 0f
        var anyMoving = bodies.any { speed(it) > config.stopSpeed }

        while (time < config.maxDurationSeconds && anyMoving) {
            // Integrate movement and rolling friction.
            for (body in bodies) {
                if (body.stopped) continue
                val v = speed(body)
                if (v <= config.stopSpeed) {
                    body.vx = 0f
                    body.vy = 0f
                    body.stopped = true
                    continue
                }

                if (abs(body.spin) > 0.001f) {
                    val sideAcceleration = config.sideSpinCurve * body.spin * v
                    val invSpeed = 1f / max(v, 0.000001f)
                    val ax = -body.vy * invSpeed * sideAcceleration
                    val ay = body.vx * invSpeed * sideAcceleration
                    body.vx += ax * dt
                    body.vy += ay * dt
                }

                body.x += body.vx * dt
                body.y += body.vy * dt

                val newSpeed = max(0f, speed(body) - config.rollingFriction * dt)
                if (newSpeed <= config.stopSpeed) {
                    body.vx = 0f
                    body.vy = 0f
                    body.stopped = true
                } else {
                    val scale = newSpeed / max(speed(body), 0.000001f)
                    body.vx *= scale
                    body.vy *= scale
                }
            }

            // Cushion impacts. Pocket capture is reported as a terminal stop;
            // the caller can later decide whether to remove captured balls.
            for (body in bodies) {
                if (body.stopped) continue
                val point = TablePoint(body.x, body.y)
                if (geometry.pocketFor(point) != null) {
                    body.vx = 0f
                    body.vy = 0f
                    body.stopped = true
                    continue
                }

                val b = geometry.bounds
                var hit = false
                if (body.x - body.radius < b.left) {
                    body.x = b.left + body.radius
                    body.vx = abs(body.vx) * config.cushionRestitution
                    hit = true
                } else if (body.x + body.radius > b.right) {
                    body.x = b.right - body.radius
                    body.vx = -abs(body.vx) * config.cushionRestitution
                    hit = true
                }
                if (body.y - body.radius < b.top) {
                    body.y = b.top + body.radius
                    body.vy = abs(body.vy) * config.cushionRestitution
                    hit = true
                } else if (body.y + body.radius > b.bottom) {
                    body.y = b.bottom - body.radius
                    body.vy = -abs(body.vy) * config.cushionRestitution
                    hit = true
                }
                if (hit) {
                    collisions += MotionCollision(
                        time + dt, CollisionKind.CUSHION, body.number,
                        position = TablePoint(body.x, body.y)
                    )
                }
            }

            // Resolve ball-to-ball impacts using equal-mass normal impulse.
            for (i in 0 until bodies.size) {
                for (j in i + 1 until bodies.size) {
                    val a = bodies[i]
                    val b = bodies[j]
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val distance = hypot(dx, dy)
                    val minDistance = a.radius + b.radius
                    if (distance <= 0.000001f || distance >= minDistance) continue

                    val nx = dx / distance
                    val ny = dy / distance
                    val relativeNormal = (b.vx - a.vx) * nx + (b.vy - a.vy) * ny

                    // Separate overlap even when bodies are already moving apart.
                    val overlap = minDistance - distance
                    a.x -= nx * overlap * 0.5f
                    a.y -= ny * overlap * 0.5f
                    b.x += nx * overlap * 0.5f
                    b.y += ny * overlap * 0.5f

                    if (relativeNormal < 0f) {
                        val impulse = -(1f + config.ballRestitution) * relativeNormal * 0.5f
                        a.vx -= impulse * nx
                        a.vy -= impulse * ny
                        b.vx += impulse * nx
                        b.vy += impulse * ny
                        a.stopped = false
                        b.stopped = false
                    }

                    collisions += MotionCollision(
                        time + dt, CollisionKind.BALL, a.number, b.number,
                        TablePoint((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
                    )
                }
            }

            time += dt
            for (body in bodies) {
                paths.getValue(body.number).add(MotionPoint(time, TablePoint(body.x, body.y)))
            }
            anyMoving = bodies.any { speed(it) > config.stopSpeed }
        }

        return PoolSimulationResult(
            paths = paths,
            collisions = collisions,
            finalStates = bodies.map {
                BallFinalState(it.number, TablePoint(it.x, it.y), it.stopped)
            },
            durationSeconds = time,
            reachedTimeLimit = time >= config.maxDurationSeconds && anyMoving
        )
    }

    fun velocityFromShot(angleRadians: Float, speed: Float): Pair<Float, Float> {
        require(speed >= 0f)
        return cos(angleRadians) * speed to sin(angleRadians) * speed
    }

    private fun speed(body: Body): Float = hypot(body.vx, body.vy)
}
