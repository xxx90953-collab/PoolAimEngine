package com.example.poolaimapp

enum class PoolGameMode { EIGHT_BALL, NINE_BALL }
enum class BallGroup { CUE, SOLID, STRIPE, EIGHT, NONE }

data class PoolBall(
    val number: Int,
    val position: TablePoint,
    val radius: Float,
    val group: BallGroup
) {
    init {
        require(number <= 15)
        require(radius > 0f)
        require(
            (number < 0 && group == BallGroup.NONE) ||
            (number == 0 && group == BallGroup.CUE) ||
            (number == 8 && group == BallGroup.EIGHT) ||
            (number in 1..7 && group == BallGroup.SOLID) ||
            (number == 8 && group == BallGroup.SOLID) ||
            (number in 9..15 && group == BallGroup.STRIPE)
        )
    }

    val isCueBall: Boolean get() = number == 0
    val isEightBall: Boolean get() = number == 8
    val isTargetBall: Boolean get() = number in 1..15

    companion object {
        fun groupFor(number: Int, mode: PoolGameMode): BallGroup {
            require(number in 0..15)
            if (number == 0) return BallGroup.CUE
            return when (mode) {
                PoolGameMode.EIGHT_BALL -> when (number) {
                    in 1..7 -> BallGroup.SOLID
                    8 -> BallGroup.EIGHT
                    in 9..15 -> BallGroup.STRIPE
                    else -> BallGroup.NONE
                }
                // Miniclip 9-ball: balls 1-8 are solid, ball 9 is striped.
                PoolGameMode.NINE_BALL -> when (number) {
                    in 1..8 -> BallGroup.SOLID
                    9 -> BallGroup.STRIPE
                    else -> BallGroup.NONE
                }
            }
        }

        fun create(number: Int, position: TablePoint, radius: Float, mode: PoolGameMode) =
            PoolBall(number, position, radius, groupFor(number, mode))
    }
}

/** Rule helpers kept separate from image recognition and trajectory physics. */
object PoolRules {
    fun lowestRemainingNineBall(balls: Collection<PoolBall>): PoolBall? =
        balls.filter { it.number in 1..9 }.minByOrNull { it.number }

    fun legalFirstContact(
        mode: PoolGameMode,
        balls: Collection<PoolBall>,
        contacted: PoolBall,
        assignedGroup: BallGroup? = null
    ): Boolean {
        if (contacted.isCueBall || !contacted.isTargetBall) return false
        return when (mode) {
            PoolGameMode.NINE_BALL ->
                lowestRemainingNineBall(balls)?.number == contacted.number
            PoolGameMode.EIGHT_BALL ->
                when (assignedGroup) {
                    BallGroup.SOLID, BallGroup.STRIPE -> contacted.group == assignedGroup
                    // Before groups are assigned, any non-8 object ball is eligible.
                    else -> !contacted.isEightBall
                }
        }
    }

    fun requiredNineBallTarget(balls: Collection<PoolBall>): Int? =
        lowestRemainingNineBall(balls)?.number
}
