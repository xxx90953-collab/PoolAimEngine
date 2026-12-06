package com.example.poolengine

import kotlin.math.*

data class Vec2(val x: Double, val y: Double) {
    operator fun plus(v: Vec2) = Vec2(x + v.x, y + v.y)
    operator fun minus(v: Vec2) = Vec2(x - v.x, y - v.y)
    operator fun times(k: Double) = Vec2(x * k, y * k)
    operator fun div(k: Double) = Vec2(x / k, y / k)

    fun dot(v: Vec2) = x * v.x + y * v.y
    fun lengthSquared() = dot(this)
    fun length() = sqrt(lengthSquared())
    fun normalized(): Vec2 {
        val n = length()
        return if (n <= 1e-10) Vec2(0.0, 0.0) else this / n
    }
    fun distanceTo(v: Vec2) = (this - v).length()
    fun perpendicular() = Vec2(-y, x)
    fun isFinite() = x.isFinite() && y.isFinite()
}

internal fun clamp(value: Double, low: Double, high: Double) =
    value.coerceIn(low, high)

internal fun distancePointToSegment(point: Vec2, start: Vec2, end: Vec2): Double {
    val d = end - start
    val len2 = d.lengthSquared()
    if (len2 <= 1e-12) return point.distanceTo(start)
    val t = clamp((point - start).dot(d) / len2, 0.0, 1.0)
    return point.distanceTo(start + d * t)
}

internal fun segmentCircleEntry(
    start: Vec2, end: Vec2, center: Vec2, radius: Double
): Double? {
    val d = end - start
    val f = start - center
    val a = d.dot(d)
    if (a <= 1e-12) return null
    val b = 2.0 * f.dot(d)
    val c = f.dot(f) - radius * radius
    val disc = b * b - 4.0 * a * c
    if (disc < 0.0) return null
    val root = sqrt(disc)
    val t1 = (-b - root) / (2.0 * a)
    val t2 = (-b + root) / (2.0 * a)
    return listOf(t1, t2).filter { it in 0.0..1.0 }.minOrNull()
}
