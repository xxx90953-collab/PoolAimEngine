package com.example.poolaimapp

import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Conservative multi-factor evaluator inspired by billiards shot-analysis
 * pipelines: reward actual pocket capture, penalize difficult cuts/banks,
 * and strongly reject cue-ball scratches.
 */
object ShotQualityEvaluator {
    fun score(
        shot: PlannedShot,
        simulation: PoolSimulationResult,
        geometry: TableGeometry
    ): Float {
        val targetFinal = simulation.finalStates.firstOrNull {
            it.ballNumber == shot.targetBall.number
        } ?: return shot.score * 0.15f
        val cueFinal = simulation.finalStates.firstOrNull {
            it.ballNumber == shot.cueBall.number
        } ?: return shot.score * 0.15f

        val targetCaptured = geometry.pocketFor(targetFinal.position) != null
        val targetDistance = targetFinal.position.distanceTo(shot.pocket.center)
        val captureScale = max(shot.pocket.captureRadius, 0.0001f)
        val potQuality = if (targetCaptured) {
            1f
        } else {
            // A near miss is still ranked below a simulated pot.
            0.12f + 0.28f * (1f - (targetDistance / (captureScale * 4f)).coerceIn(0f, 1f))
        }

        val cueScratched = geometry.pocketFor(cueFinal.position) != null
        val nearestPocketRatio = geometry.pockets.minOfOrNull {
            cueFinal.position.distanceTo(it.center) / max(it.captureRadius, 0.0001f)
        } ?: Float.POSITIVE_INFINITY
        val safety = when {
            cueScratched -> 0.02f
            nearestPocketRatio < 1.25f -> 0.28f
            nearestPocketRatio < 2.0f -> 0.62f
            nearestPocketRatio < 3.0f -> 0.84f
            else -> 1f
        }

        val cueDx = shot.ghostBallCenter.x - shot.cueBall.position.x
        val cueDy = shot.ghostBallCenter.y - shot.cueBall.position.y
        val targetWaypoint = shot.targetWaypoints.getOrNull(1) ?: shot.pocket.center
        val targetDx = targetWaypoint.x - shot.targetBall.position.x
        val targetDy = targetWaypoint.y - shot.targetBall.position.y
        val cueLength = hypot(cueDx, cueDy).coerceAtLeast(0.000001f)
        val targetLength = hypot(targetDx, targetDy).coerceAtLeast(0.000001f)
        val cosine = ((cueDx * targetDx + cueDy * targetDy) / (cueLength * targetLength))
            .coerceIn(-1f, 1f)
        val cutAngle = acos(cosine)
        val cutFactor = 1f - 0.30f * (cutAngle / Math.PI.toFloat())

        val bankFactor = if (shot.isBankShot) 0.88f else 1f
        return shot.score * potQuality * safety * cutFactor * bankFactor
    }
}
