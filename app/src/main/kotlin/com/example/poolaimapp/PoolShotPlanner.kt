package com.example.poolaimapp

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

data class PlannedShot(
    val cueBall: PoolBall,
    val targetBall: PoolBall,
    val pocket: TablePocket,
    val ghostBallCenter: TablePoint,
    val cuePathDistance: Float,
    val targetPathDistance: Float,
    val score: Float,
    /** Ordered target-ball route: target position, optional cushion point, pocket. */
    val targetWaypoints: List<TablePoint> = listOf(pocket.center),
    val isBankShot: Boolean = false
)

object PoolShotPlanner {
    fun findDirectShots(
        geometry: TableGeometry,
        balls: Collection<PoolBall>,
        mode: PoolGameMode,
        assignedGroup: BallGroup? = null
    ): List<PlannedShot> = findShots(geometry, balls, mode, assignedGroup, includeBanks = false)

    /** Direct and one-cushion bank routes; every detected ball is collision-tested. */
    fun findShots(
        geometry: TableGeometry,
        balls: Collection<PoolBall>,
        mode: PoolGameMode,
        assignedGroup: BallGroup? = null,
        includeBanks: Boolean = true
    ): List<PlannedShot> {
        val cue = balls.firstOrNull { it.isCueBall } ?: return emptyList()
        val objects = balls.filter { it.isTargetBall }
        val results = mutableListOf<PlannedShot>()

        // Keep unknown-number detections in the obstacle set. They can block either
        // leg of a shot, but PoolRules never makes them legal target balls.
        for (target in objects) {
            if (!PoolRules.legalFirstContact(mode, balls, target, assignedGroup)) continue
            for (pocket in geometry.pockets) {
                val direct = buildCandidate(geometry, cue, target, pocket, listOf(pocket.center), balls, false)
                if (direct != null) results += direct
                if (includeBanks) {
                    for (wall in Wall.values()) {
                        val bounce = bankPoint(geometry, target.position, pocket.center, wall, target.radius)
                            ?: continue
                        val candidate = buildCandidate(
                            geometry, cue, target, pocket,
                            listOf(bounce, pocket.center), balls, true
                        )
                        if (candidate != null) results += candidate
                    }
                }
            }
        }
        return results.distinctBy {
            "${it.targetBall.number}-${it.pocket.id}-${it.isBankShot}-" +
                (it.targetWaypoints.getOrNull(1)?.let { p -> "${(p.x * 10000).toInt()}:${(p.y * 10000).toInt()}" } ?: "direct")
        }.sortedByDescending { it.score }
    }

    private enum class Wall { LEFT, RIGHT, TOP, BOTTOM }

    private fun bankPoint(
        geometry: TableGeometry,
        start: TablePoint,
        pocket: TablePoint,
        wall: Wall,
        radius: Float
    ): TablePoint? {
        val b = geometry.bounds
        val xWall = when (wall) {
            Wall.LEFT -> b.left + radius
            Wall.RIGHT -> b.right - radius
            else -> null
        }
        val yWall = when (wall) {
            Wall.TOP -> b.top + radius
            Wall.BOTTOM -> b.bottom - radius
            else -> null
        }
        val mirrored = when (wall) {
            Wall.LEFT -> TablePoint(2f * xWall!! - pocket.x, pocket.y)
            Wall.RIGHT -> TablePoint(2f * xWall!! - pocket.x, pocket.y)
            Wall.TOP -> TablePoint(pocket.x, 2f * yWall!! - pocket.y)
            Wall.BOTTOM -> TablePoint(pocket.x, 2f * yWall!! - pocket.y)
        }
        val dx = mirrored.x - start.x
        val dy = mirrored.y - start.y
        if (abs(dx) + abs(dy) < 0.00001f) return null
        val point = if (xWall != null) {
            if (abs(dx) < 0.000001f) return null
            val t = (xWall - start.x) / dx
            if (t <= 0.02f || t >= 0.98f) return null
            TablePoint(xWall, start.y + t * dy)
        } else {
            if (abs(dy) < 0.000001f) return null
            val t = (yWall!! - start.y) / dy
            if (t <= 0.02f || t >= 0.98f) return null
            TablePoint(start.x + t * dx, yWall)
        }
        if (point.x <= b.left + radius || point.x >= b.right - radius ||
            point.y <= b.top + radius || point.y >= b.bottom - radius) return null
        return point
    }

    private fun buildCandidate(
        geometry: TableGeometry,
        cue: PoolBall,
        target: PoolBall,
        pocket: TablePocket,
        route: List<TablePoint>,
        allBalls: Collection<PoolBall>,
        bank: Boolean
    ): PlannedShot? {
        val firstWaypoint = route.first()
        val dx = firstWaypoint.x - target.position.x
        val dy = firstWaypoint.y - target.position.y
        val firstDistance = hypot(dx, dy)
        if (firstDistance < 0.0001f) return null
        val ux = dx / firstDistance
        val uy = dy / firstDistance
        val ghost = TablePoint(
            target.position.x - ux * (cue.radius + target.radius),
            target.position.y - uy * (cue.radius + target.radius)
        )
        if (!geometry.isBallInside(ghost)) return null

        // The cue leg excludes the moving cue and intended first-contact target.
        val cueLegObstacles = allBalls.filter { it.number != cue.number && it.number != target.number }
        if (hasBlockingBall(cue.position, ghost, cue.radius, cueLegObstacles)) return null

        // The object-ball leg must also consider the cue ball: after contact it is
        // a separate physical ball and can obstruct the target's route to the pocket.
        val objectLegObstacles = allBalls.filter { it.number != target.number }
        var routeStart = target.position
        var targetDistance = 0f
        for (waypoint in route) {
            if (hasBlockingBall(routeStart, waypoint, target.radius, objectLegObstacles)) return null
            targetDistance += routeStart.distanceTo(waypoint)
            routeStart = waypoint
        }
        val cueDistance = cue.position.distanceTo(ghost)
        val bankPenalty = if (bank) 0.72f else 1f
        val score = bankPenalty / (0.001f + cueDistance + targetDistance)
        return PlannedShot(
            cue, target, pocket, ghost, cueDistance, targetDistance, score,
            targetWaypoints = listOf(target.position) + route,
            isBankShot = bank
        )
    }

    private fun hasBlockingBall(
        start: TablePoint,
        end: TablePoint,
        movingRadius: Float,
        obstacles: Collection<PoolBall>
    ): Boolean {
        return obstacles.any { obstacle ->
            val requiredClearance = movingRadius + obstacle.radius
            // Allow only a tiny floating-point tolerance, not the previous 8% overlap.
            distanceFromPointToSegment(obstacle.position, start, end) <
                max(0f, requiredClearance - 0.00001f)
        }
    }

    private fun distanceFromPointToSegment(point: TablePoint, start: TablePoint, end: TablePoint): Float {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= 0.0000001f) return point.distanceTo(start)
        val projection = (((point.x - start.x) * dx + (point.y - start.y) * dy) /
            lengthSquared).coerceIn(0f, 1f)
        return hypot(point.x - (start.x + projection * dx), point.y - (start.y + projection * dy))
    }
}
