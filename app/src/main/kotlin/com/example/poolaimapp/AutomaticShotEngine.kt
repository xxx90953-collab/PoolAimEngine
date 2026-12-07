package com.example.poolaimapp

import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Automatic shot decision layer. It consumes detected/calibrated balls and
 * returns a ranked shot plus a predicted multi-ball simulation.
 *
 * No user-selected aim point is required. The vision layer must supply the
 * detected ball centers, table geometry, and an estimate of shot power/spin.
 */
data class AutomaticShotSettings(
    val estimatedCueSpeed: Float,
    val estimatedSideSpin: Float = 0f,
    val estimatedVerticalSpin: Float = 0f,
    val assignedGroup: BallGroup? = null,
    val physics: PoolPhysicsConfig = PoolPhysicsConfig()
) {
    init {
        require(estimatedCueSpeed > 0f)
        require(estimatedSideSpin in -1f..1f)
        require(estimatedVerticalSpin in -1f..1f)
    }
}

data class AutomaticShotCandidate(
    val shot: PlannedShot,
    val directionRadians: Float,
    val simulation: PoolSimulationResult,
    val rating: Float
)

data class AutomaticAnalysis(
    val bestShot: AutomaticShotCandidate?,
    val alternatives: List<AutomaticShotCandidate>,
    val explanation: String
)

object AutomaticShotEngine {
    /**
     * Enumerates direct potting candidates, simulates each one, and ranks them.
     * A candidate is only a prediction; power/spin calibration is required
     * before presenting its stop points as reliable.
     */
    fun analyze(
        geometry: TableGeometry,
        balls: Collection<PoolBall>,
        mode: PoolGameMode,
        settings: AutomaticShotSettings
    ): AutomaticAnalysis {
        val cue = balls.firstOrNull { it.isCueBall }
            ?: return AutomaticAnalysis(null, emptyList(), "لم يتم تحديد الكرة البيضاء تلقائيًا")

        val candidates = PoolShotPlanner.findShots(
            geometry, balls, mode, settings.assignedGroup, includeBanks = true
        )
        if (candidates.isEmpty()) {
            return AutomaticAnalysis(null, emptyList(), "لم يتم العثور على مسار مباشر قانوني؛ يلزم فحص الضربات المركبة والارتدادات")
        }

        val evaluated = candidates.mapNotNull { candidate ->
            val dx = candidate.ghostBallCenter.x - cue.position.x
            val dy = candidate.ghostBallCenter.y - cue.position.y
            val distance = hypot(dx, dy)
            if (distance <= 0.00001f) return@mapNotNull null
            val angle = atan2(dy, dx)
            val vx = kotlin.math.cos(angle) * settings.estimatedCueSpeed
            val vy = kotlin.math.sin(angle) * settings.estimatedCueSpeed

            val motionInputs = balls.map { ball ->
                if (ball.isCueBall) {
                    BallMotionInput(
                        ball, vx, vy,
                        settings.estimatedSideSpin
                    )
                } else {
                    BallMotionInput(ball, 0f, 0f, 0f)
                }
            }
            val simulation = PoolPhysicsSimulator.simulate(
                geometry, motionInputs, settings.physics
            )
            val targetPath = simulation.paths[candidate.targetBall.number].orEmpty()
            val targetFinal = simulation.finalStates.firstOrNull {
                it.ballNumber == candidate.targetBall.number
            }
            val pocketedTarget = targetFinal?.let {
                geometry.pocketFor(it.position) != null
            } ?: false

            // Rank legal, shorter paths higher; reward target finishing near
            // the intended pocket. Simulation limitations are reflected in
            // the conservative score rather than treated as certainty.
            val pocketDistance = targetFinal?.position?.distanceTo(candidate.pocket.center)
                ?: candidate.targetPathDistance
            val score = candidate.score / (1f + minOf(pocketDistance, 0.25f) * 2f) +
                if (pocketedTarget) 0.05f else 0f
            AutomaticShotCandidate(candidate, angle, simulation, score)
        }.sortedByDescending { it.rating }

        val best = evaluated.firstOrNull()
        return AutomaticAnalysis(
            best,
            evaluated.take(5),
            if (best == null) "تعذر تقييم الضربات" else
                "تم ترتيب المسارات المباشرة ومسارات الارتداد عن حافة واحدة وفق الهندسة والعوائق"
        )
    }
}
