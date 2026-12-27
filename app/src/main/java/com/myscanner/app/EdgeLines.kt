package com.myscanner.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** The clear edges in a small picture, and the long straight lines they form. Shadows on the paper do not disturb this. */
class EdgeLines(private val light: IntArray, private val w: Int, private val h: Int) {

    class Line(val angle: Float, val distance: Float, val votes: Int) {
        val nx = cos(angle)
        val ny = sin(angle)
    }

    private val strength = FloatArray(w * h)
    private val direction = FloatArray(w * h)

    /** Which way it gets whiter, and how fast. */
    private val slopeX = FloatArray(w * h)
    private val slopeY = FloatArray(w * h)
    private val limit: Float

    init {
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val gx = slope(x, y, across = true).toFloat()
            val gy = slope(x, y, across = false).toFloat()
            strength[y * w + x] = sqrt(gx * gx + gy * gy) / 4f
            slopeX[y * w + x] = gx
            slopeY[y * w + x] = gy
        }
        val counts = IntArray(512)
        for (value in strength) counts[value.toInt().coerceAtMost(511)]++
        var level = 511
        var above = 0
        while (level > 0 && above + counts[level] < strength.size * 0.14f) above += counts[level--]
        limit = max(7f, level.toFloat())
        // Working out an angle is slow, so only edges that can count get one.
        for (at in strength.indices) {
            if (strength[at] >= limit * 0.6f) {
                direction[at] = turn(Math.atan2(slopeY[at].toDouble(), slopeX[at].toDouble()).toFloat())
            }
        }
    }

    private fun slope(x: Int, y: Int, across: Boolean): Int {
        val of = light
        val at = y * w + x
        return if (across) {
            of[at - w + 1] + 2 * of[at + 1] + of[at + w + 1] - of[at - w - 1] - 2 * of[at - 1] - of[at + w - 1]
        } else {
            of[at + w - 1] + 2 * of[at + w] + of[at + w + 1] - of[at - w - 1] - 2 * of[at - w] - of[at - w + 1]
        }
    }

    /** Angles that point the opposite way describe the same line. */
    private fun turn(angle: Float): Float {
        var result = angle
        while (result < 0) result += PI.toFloat()
        while (result >= PI.toFloat()) result -= PI.toFloat()
        return result
    }

    /** The strongest straight lines, each clearly different from the others. */
    fun lines(most: Int): List<Line> {
        val reach = hypot(w.toFloat(), h.toFloat())
        val steps = (reach * 2 / STEP).toInt() + 2
        val votes = IntArray(ANGLES * steps)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val at = y * w + x
            if (strength[at] < limit) continue
            val middle = (direction[at] / PI.toFloat() * ANGLES).roundToInt()
            for (offset in -2..2) {
                val angle = Math.floorMod(middle + offset, ANGLES)
                val distance = x * COS[angle] + y * SIN[angle]
                votes[angle * steps + ((distance + reach) / STEP).toInt()]++
            }
        }
        val found = ArrayList<Line>()
        while (found.size < most) {
            var best = 0
            for (at in votes.indices) if (votes[at] > votes[best]) best = at
            if (votes[best] < max(w, h) * 0.12f) break
            val angle = best / steps
            val slot = best % steps
            found += Line(angle * PI.toFloat() / ANGLES, slot * STEP - reach + STEP / 2, votes[best])
            for (da in -4..4) {
                val a = angle + da
                val near = Math.floorMod(a, ANGLES)
                // Passing half a turn mirrors the distance.
                val mirrored = a < 0 || a >= ANGLES
                val centre = if (mirrored) ((2 * reach - slot * STEP) / STEP).toInt() else slot
                for (ds in -3..3) {
                    val s = centre + ds
                    if (s in 0 until steps) votes[near * steps + s] = 0
                }
            }
        }
        return found
    }

    /** The share of a side that lies on an edge running the same way. Points outside the picture do not count. */
    fun support(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val length = hypot(x2 - x1, y2 - y1)
        val across = turn(Math.atan2((x2 - x1).toDouble(), -(y2 - y1).toDouble()).toFloat())
        val nx = -(y2 - y1) / length
        val ny = (x2 - x1) / length
        val points = (length / 3).toInt().coerceIn(12, 60)
        var used = 0
        var hits = 0
        for (i in 1 until points) {
            val x = x1 + (x2 - x1) * i / points
            val y = y1 + (y2 - y1) * i / points
            if (x < 2 || y < 2 || x > w - 3 || y > h - 3) continue
            used++
            for (off in -2..2) {
                val at = (y + ny * off).roundToInt() * w + (x + nx * off).roundToInt()
                var apart = abs(direction[at] - across)
                if (apart > PI / 2) apart = PI.toFloat() - apart
                if (strength[at] >= limit * 0.6f && apart < 0.45f) {
                    hits++
                    break
                }
            }
        }
        return if (used < points * 0.4f) -1f else hits.toFloat() / used
    }

    /**
     * The points where an edge really runs near a side, for laying the side exactly on it. Looks up to [reach] to both
     * sides. The sheet is to the right of the side and is [whiter] than its surroundings, or darker. An edge the other
     * way round belongs to something else. Gives x and y one after the other.
     */
    fun pointsNear(x1: Float, y1: Float, x2: Float, y2: Float, reach: Int, whiter: Boolean): List<Float> {
        val length = hypot(x2 - x1, y2 - y1)
        val across = turn(Math.atan2((x2 - x1).toDouble(), -(y2 - y1).toDouble()).toFloat())
        val nx = -(y2 - y1) / length
        val ny = (x2 - x1) / length
        val points = (length / 2).toInt().coerceIn(12, 90)
        val found = ArrayList<Float>()
        for (i in points / 14 + 1 until points - points / 14) {
            val x = x1 + (x2 - x1) * i / points
            val y = y1 + (y2 - y1) * i / points
            val profile = FloatArray(2 * reach + 1)
            var best = -1
            for (off in -reach..reach) {
                val px = (x + nx * off).toInt()
                val py = (y + ny * off).toInt()
                if (px < 1 || py < 1 || px > w - 2 || py > h - 2) continue
                val at = py * w + px
                var apart = abs(direction[at] - across)
                if (apart > PI / 2) apart = PI.toFloat() - apart
                if (strength[at] < limit * 0.6f || apart > 0.4f) continue
                if ((slopeX[at] * nx + slopeY[at] * ny > 0f) != whiter) continue
                // Of two edges that are equally strong, the nearer one is meant.
                profile[off + reach] = strength[at] * (1f - 0.7f * abs(off) / reach)
                if (best < 0 || profile[off + reach] > profile[best]) best = off + reach
            }
            if (best < 0) continue
            val before = if (best > 0) profile[best - 1] else 0f
            val after = if (best < 2 * reach) profile[best + 1] else 0f
            val fine = best - reach + (after - before) / (before + profile[best] + after)
            found += x + nx * fine
            found += y + ny * fine
        }
        return found
    }

    private companion object {
        const val ANGLES = 90
        const val STEP = 1.5f
        val COS = FloatArray(ANGLES) { cos(it * PI / ANGLES).toFloat() }
        val SIN = FloatArray(ANGLES) { sin(it * PI / ANGLES).toFloat() }
    }
}
