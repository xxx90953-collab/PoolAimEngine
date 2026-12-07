package com.example.poolaimapp

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class PlannedShot(
    val cueBall: PoolBall,
    val targetBall: PoolBall,
    val pocket: TablePocket,
    val ghostBallCenter: TablePoint,
    val cuePathDistance: Float,
    val targetPathDistance: Float,
    val score: Float
)

object PoolShotPlanner {
    /**
     * Finds simple direct potting candidates. This first version deliberately
     * rejects blocked paths instead of drawing misleading lines through balls.
     * Coordinates and radii must all use the same normalized image space.
     */
    fun findDirectShots(
        geometry: TableGeometry,
        balls: Collection<PoolBall>,
        mode: PoolGameMode,
        assignedGroup: BallGroup? = null
    ): List<PlannedShot> {
        val cue = balls.firstOrNull { it.isCueBall } ?: return emptyList()
        val objects = balls.filter { it.isTargetBall }
        val results = mutableListOf<PlannedShot>()

        for (target in objects) {
            if (!PoolRules.legalFirstContact(mode, balls, target, assignedGroup)) continue

            for (pocket in geometry.pockets) {
                val targetToPocketX = pocket.center.x - target.position.x
                val targetToPocketY = pocket.center.y - target.position.y
                val targetDistance = hypot(targetToPocketX, targetToPocketY)
                if (targetDistance <= 0.0001f) continue

                val ux = targetToPocketX / targetDistance
                val uy = targetToPocketY / targetDistance

                // The cue-ball center must stop one ball diameter behind the
                // target center at impact (the ghost-ball contact position).
                val ghost = TablePoint(
                    target.position.x - ux * (cue.radius + target.radius),
                    target.position.y - uy * (cue.radius + target.radius)
                )
                if (!geometry.isBallInside(ghost)) continue

                val targetBlocked = hasBlockingBall(
                    target.position, pocket.center, target.radius,
                    objects.filter { it.number != target.number }
                )
                if (targetBlocked) continue

                val cueBlocked = hasBlockingBall(
                    cue.position, ghost, cue.radius,
                    objects.filter { it.number != target.number }
                )
                if (cueBlocked) continue

                val cueDistance = cue.position.distanceTo(ghost)
                // Prefer shorter, unobstructed cue and object-ball paths.
                val score = 1f / (0.001f + cueDistance + targetDistance)
                results += PlannedShot(
                    cue, target, pocket, ghost, cueDistance, targetDistance, score
                )
            }
        }
        return results.sortedByDescending { it.score }
    }

    private fun hasBlockingBall(
        start: TablePoint,
        end: TablePoint,
        movingRadius: Float,
        obstacles: Collection<PoolBall>
    ): Boolean {
        val minClearance = movingRadius * 0.90f
        return obstacles.any { obstacle ->
            val clearance = movingRadius + obstacle.radius
            distanceFromPointToSegment(obstacle.position, start, end) < max(minClearance, clearance * 0.92f)
        }
    }

    private fun distanceFromPointToSegment(
        point: TablePoint,
        start: TablePoint,
        end: TablePoint
    ): Float {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= 0.0000001f) return point.distanceTo(start)

        val projection = (((point.x - start.x) * dx + (point.y - start.y) * dy) /
            lengthSquared).coerceIn(0f, 1f)
        val closestX = start.x + projection * dx
        val closestY = start.y + projection * dy
        return hypot(point.x - closestX, point.y - closestY)
    }
}
