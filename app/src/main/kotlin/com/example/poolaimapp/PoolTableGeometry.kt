package com.example.poolaimapp

import kotlin.math.hypot

/** Normalized coordinates (0..1) relative to the source screenshot. */
data class TablePoint(val x: Float, val y: Float) {
    fun distanceTo(other: TablePoint): Float = hypot(x - other.x, y - other.y)
}

data class TableBounds(
    val left: Float, val top: Float, val right: Float, val bottom: Float
) {
    init {
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f)
        require(left < right && top < bottom)
    }

    fun containsCenter(point: TablePoint, radius: Float): Boolean =
        point.x >= left + radius && point.x <= right - radius &&
            point.y >= top + radius && point.y <= bottom - radius
}

data class TablePocket(val id: Int, val center: TablePoint, val captureRadius: Float) {
    init { require(id in 1..6 && captureRadius > 0f) }
}

data class TableGeometry(
    val bounds: TableBounds,
    val pockets: List<TablePocket>,
    val ballRadius: Float
) {
    init {
        require(ballRadius > 0f)
        require(pockets.size == 6 && pockets.map { it.id }.toSet().size == 6)
    }

    fun isBallInside(point: TablePoint): Boolean = bounds.containsCenter(point, ballRadius)

    fun pocketFor(point: TablePoint): TablePocket? =
        pockets.firstOrNull { it.center.distanceTo(point) <= it.captureRadius }

    companion object {
        /** Initial six-pocket layout; calibrate bounds and pocket centers per screenshot. */
        fun rectangularSixPocket(bounds: TableBounds, ballRadius: Float): TableGeometry {
            val midX = (bounds.left + bounds.right) / 2f
            val radius = ballRadius * 1.8f
            return TableGeometry(bounds, listOf(
                TablePocket(1, TablePoint(bounds.left, bounds.top), radius),
                TablePocket(2, TablePoint(midX, bounds.top), radius),
                TablePocket(3, TablePoint(bounds.right, bounds.top), radius),
                TablePocket(4, TablePoint(bounds.left, bounds.bottom), radius),
                TablePocket(5, TablePoint(midX, bounds.bottom), radius),
                TablePocket(6, TablePoint(bounds.right, bounds.bottom), radius)
            ), ballRadius)
        }
    }
}
