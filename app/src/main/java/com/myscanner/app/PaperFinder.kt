package com.myscanner.app

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A point as a share of the picture: 0,0 is the top left corner and 1,1 the bottom right one. */
data class Spot(val x: Float, val y: Float)

/** Four corners, clockwise from the top left. */
data class Corners(val points: List<Spot>) {
    /** The largest distance any corner moved, as a share of the picture. */
    fun distanceTo(other: Corners): Float =
        points.zip(other.points).maxOf { (a, b) -> hypot(a.x - b.x, a.y - b.y) }
}

/**
 * Finds a sheet of paper or a lit screen in a grey picture. It looks for one large even area that differs from what is
 * around it and has four straight sides. When that is not clear it finds nothing, and the whole photo is kept.
 */
object PaperFinder {
    /** Enough for the photo itself. The live picture uses less, to keep up with the camera. */
    const val FINE = 240
    const val QUICK = 150

    /**
     * [light] holds the brightness of every point, 0 to 255, row by row. [colour] says how colourful each point is, from
     * 0 for grey. Paper is white and wood is not, so colour finds paper on a table that is just as bright. [last] is where
     * the paper was a moment ago, which keeps the answer from jumping between two that are equally good.
     */
    fun find(light: IntArray, width: Int, height: Int, colour: IntArray? = null, last: Corners? = null, detail: Int = FINE): Corners? {
        val step = max(1, (max(width, height) + detail / 2) / detail)
        val w = width / step
        val h = height / step
        if (w < 24 || h < 24) return null
        val small = shrunk(light, width, step, w, h)
        val tint = colour?.let { shrunk(it, width, step, w, h) }
        val white = if (tint == null) small else IntArray(small.size) { (small[it] - 2 * tint[it]).coerceIn(0, 255) }
        val edges = EdgeLines(small, tint, w, h)

        val shapes = ArrayList<List<P>>()
        val whiteLevel = splitLevel(white)
        for (offset in intArrayOf(0, -14, 14, 30)) {
            largestArea(BooleanArray(white.size) { white[it] > whiteLevel + offset }, w, h)?.let { shapes += it }
        }
        // A dark cover or a dark screen on something bright.
        val middle = splitLevel(small)
        largestArea(BooleanArray(small.size) { small[it] <= middle }, w, h)?.let { shapes += it }
        shapes += fourLines(edges.lines(if (detail >= FINE) 16 else 12), w, h)

        var best: Corners? = null
        var bestScore = 0f
        for (shape in shapes) {
            val score = score(shape, edges, white, w, h) ?: continue
            val corners = Corners(
                clockwiseFromTopLeft(shape).map { Spot((it.x / w).coerceIn(0f, 1f), (it.y / h).coerceIn(0f, 1f)) }
            )
            val total = score + if (last != null && corners.distanceTo(last) < 0.04f) 0.12f else 0f
            if (total > bestScore) {
                bestScore = total
                best = corners
            }
        }
        return best
    }

    /** Every four lines that could be the sides of a sheet. */
    private fun fourLines(lines: List<EdgeLines.Line>, w: Int, h: Int): List<List<P>> {
        fun apart(a: EdgeLines.Line, b: EdgeLines.Line): Float {
            val d = abs(a.angle - b.angle)
            return min(d, Math.PI.toFloat() - d)
        }
        fun meet(a: EdgeLines.Line, b: EdgeLines.Line): P? {
            val across = a.nx * b.ny - a.ny * b.nx
            if (abs(across) < 0.3f) return null
            val x = (a.distance * b.ny - b.distance * a.ny) / across
            val y = (b.distance * a.nx - a.distance * b.nx) / across
            return if (x < -w * 0.04f || y < -h * 0.04f || x > w * 1.04f || y > h * 1.04f) null else P(x, y)
        }
        val pairs = ArrayList<Pair<EdgeLines.Line, EdgeLines.Line>>()
        for (i in lines.indices) for (j in i + 1 until lines.size) if (apart(lines[i], lines[j]) < 0.6f) pairs += lines[i] to lines[j]
        val found = ArrayList<List<P>>()
        for (i in pairs.indices) for (j in i + 1 until pairs.size) {
            val (a, c) = pairs[i]
            val (b, d) = pairs[j]
            if (apart(a, b) < 0.8f) continue
            val quad = listOf(meet(a, b) ?: continue, meet(b, c) ?: continue, meet(c, d) ?: continue, meet(d, a) ?: continue)
            if (sizeOf(quad) > w * h * 0.1f) found += quad
        }
        return found
    }

    /** How much a shape looks like a sheet, or null when it does not. */
    private fun score(quad: List<P>, edges: EdgeLines, white: IntArray, w: Int, h: Int): Float? {
        val share = sizeOf(quad) / (w * h)
        if (share < 0.1f || share > 0.97f) return null
        if ((0..3).any { hypot(quad[it].x - quad[(it + 1) % 4].x, quad[it].y - quad[(it + 1) % 4].y) < max(w, h) * 0.14f }) return null
        for (i in 0..3) {
            val angle = angleAt(quad[(i + 3) % 4], quad[i], quad[(i + 1) % 4])
            if (angle < 50f || angle > 130f) return null
        }
        var sum = 0f
        var sides = 0
        for (i in 0..3) {
            val next = quad[(i + 1) % 4]
            val support = edges.support(quad[i].x, quad[i].y, next.x, next.y)
            // A side on the edge of the picture cannot be judged. One such side is allowed.
            if (support < 0) continue
            if (support < 0.5f) return null
            sum += support
            sides++
        }
        if (sides < 3 || sum / sides < 0.72f) return null
        val difference = whiter(quad, white, w, h)
        // Paper is whiter than its surroundings. Something dark has to stand out much more to count.
        if (difference > -28f && difference < 9f) return null
        return sum / sides + 0.5f * min(share, 0.6f) + (difference / 90f).coerceIn(-0.1f, 0.4f) - (4 - sides) * 0.15f
    }

    /** How much whiter the inside is than what lies just around it. */
    private fun whiter(quad: List<P>, white: IntArray, w: Int, h: Int): Float {
        val cx = quad.map { it.x }.average().toFloat()
        val cy = quad.map { it.y }.average().toFloat()
        var inside = 0f
        var outside = 0f
        var used = 0
        for (i in 0..3) {
            val next = quad[(i + 1) % 4]
            for (step in 1..15) {
                val x = quad[i].x + (next.x - quad[i].x) * step / 16f
                val y = quad[i].y + (next.y - quad[i].y) * step / 16f
                val far = hypot(cx - x, cy - y).coerceAtLeast(1f)
                val ix = (cx - x) / far * 5f
                val iy = (cy - y) / far * 5f
                val a = at(white, x + ix, y + iy, w, h) ?: continue
                val b = at(white, x - ix, y - iy, w, h) ?: continue
                inside += a
                outside += b
                used++
            }
        }
        return if (used == 0) 0f else (inside - outside) / used
    }

    private fun shrunk(values: IntArray, width: Int, step: Int, w: Int, h: Int) = IntArray(w * h) { at ->
        val x = at % w * step
        val y = at / w * step
        var sum = 0
        for (dy in 0 until step) for (dx in 0 until step) sum += values[(y + dy) * width + x + dx]
        sum / (step * step)
    }

    /** The level that best splits a picture into dark and bright (Otsu's method). */
    private fun splitLevel(light: IntArray): Int {
        val counts = IntArray(256)
        var total = 0L
        for (value in light) {
            counts[value.coerceIn(0, 255)]++
            total += value
        }
        var darkCount = 0
        var darkSum = 0L
        var best = 0.0
        var level = 127
        for (value in 0..254) {
            darkCount += counts[value]
            darkSum += value.toLong() * counts[value]
            val brightCount = light.size - darkCount
            if (darkCount == 0 || brightCount == 0) continue
            val difference = darkSum.toDouble() / darkCount - (total - darkSum).toDouble() / brightCount
            val spread = darkCount.toDouble() * brightCount * difference * difference
            if (spread > best) {
                best = spread
                level = value
            }
        }
        return level
    }

    /** The corners of the largest connected area, when it has four straight sides. */
    private fun largestArea(mask: BooleanArray, w: Int, h: Int): List<P>? {
        // Writing and lines make gaps in the paper. Growing and shrinking the area closes them.
        val solid = shrink(grow(mask, w, h), w, h)
        val seen = BooleanArray(solid.size)
        val queue = IntArray(solid.size)
        var area = IntArray(0)
        for (start in solid.indices) {
            if (!solid[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            while (head < tail) {
                val at = queue[head++]
                val x = at % w
                if (x > 0) tail = visit(at - 1, solid, seen, queue, tail)
                if (x < w - 1) tail = visit(at + 1, solid, seen, queue, tail)
                if (at >= w) tail = visit(at - w, solid, seen, queue, tail)
                if (at < solid.size - w) tail = visit(at + w, solid, seen, queue, tail)
            }
            if (tail > area.size) area = queue.copyOf(tail)
        }
        if (area.size < solid.size * 0.1f) return null
        return cornersOf(area, w, h)
    }

    private fun visit(at: Int, solid: BooleanArray, seen: BooleanArray, queue: IntArray, tail: Int): Int {
        if (!solid[at] || seen[at]) return tail
        seen[at] = true
        queue[tail] = at
        return tail + 1
    }

    private fun grow(mask: BooleanArray, w: Int, h: Int) = spread(mask, w, h, value = true)

    private fun shrink(mask: BooleanArray, w: Int, h: Int) = spread(mask, w, h, value = false)

    /** Gives every point within two steps of a [value] point that value, first along the rows and then along the columns. */
    private fun spread(mask: BooleanArray, w: Int, h: Int, value: Boolean): BooleanArray {
        val across = mask.copyOf()
        for (y in 0 until h) for (x in 0 until w) {
            if (mask[y * w + x] == value) for (n in max(0, x - 2)..min(w - 1, x + 2)) across[y * w + n] = value
        }
        val done = across.copyOf()
        for (y in 0 until h) for (x in 0 until w) {
            if (across[y * w + x] == value) for (n in max(0, y - 2)..min(h - 1, y + 2)) done[n * w + x] = value
        }
        return done
    }

    private class P(val x: Float, val y: Float)

    private fun cornersOf(area: IntArray, w: Int, h: Int): List<P>? {
        // The outline is enough: the first and last point of every row and column.
        val left = IntArray(h) { Int.MAX_VALUE }
        val right = IntArray(h) { -1 }
        val top = IntArray(w) { Int.MAX_VALUE }
        val bottom = IntArray(w) { -1 }
        for (at in area) {
            val x = at % w
            val y = at / w
            left[y] = min(left[y], x)
            right[y] = max(right[y], x)
            top[x] = min(top[x], y)
            bottom[x] = max(bottom[x], y)
        }
        val outline = ArrayList<P>()
        for (y in 0 until h) if (right[y] >= 0) {
            outline += P(left[y].toFloat(), y + 0.5f)
            outline += P(right[y] + 1f, y + 0.5f)
        }
        for (x in 0 until w) if (bottom[x] >= 0) {
            outline += P(x + 0.5f, top[x].toFloat())
            outline += P(x + 0.5f, bottom[x] + 1f)
        }

        val rough = fourCorners(outline) ?: return null
        val quad = straighten(rough, outline, w, h)
        val filled = area.size / sizeOf(quad).coerceAtLeast(1f)
        if (filled < 0.86f || filled > 1.12f) return null
        // Something bright that runs out of the picture on several sides is a wall or a table, not a sheet.
        val outside = quad.count { it.x < 1.5f || it.y < 1.5f || it.x > w - 1.5f || it.y > h - 1.5f }
        return if (outside >= 3) null else quad
    }

    /** The two points farthest apart are corners, and so are the points farthest from the line between them. */
    private fun fourCorners(outline: List<P>): List<P>? {
        var a = outline.first()
        var b = outline.first()
        repeat(4) {
            b = outline.maxBy { hypot(it.x - a.x, it.y - a.y) }
            a = outline.maxBy { hypot(it.x - b.x, it.y - b.y) }
        }
        fun side(p: P) = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
        val c = outline.maxBy { side(it) }
        val d = outline.minBy { side(it) }
        if (side(c) <= 0f || side(d) >= 0f) return null
        return listOf(a, d, b, c)
    }

    /** Lays a line along all outline points of each side and takes the crossings, which is finer than single points. */
    private fun straighten(quad: List<P>, outline: List<P>, w: Int, h: Int): List<P> {
        val reach = max(w, h) * 0.02f
        val lines = (0..3).map { i ->
            val from = quad[i]
            val to = quad[(i + 1) % 4]
            val length = hypot(to.x - from.x, to.y - from.y)
            if (length < 8f) return quad
            val dx = (to.x - from.x) / length
            val dy = (to.y - from.y) / length
            val along = outline.filter {
                val t = ((it.x - from.x) * dx + (it.y - from.y) * dy) / length
                val off = abs((it.x - from.x) * dy - (it.y - from.y) * dx)
                t in 0.1f..0.9f && off < reach
            }
            if (along.size < 8) return quad
            fit(along)
        }
        return (0..3).map { i -> crossing(lines[(i + 3) % 4], lines[i]) ?: return quad }
            .also { fine -> if (fine.zip(quad).any { (a, b) -> hypot(a.x - b.x, a.y - b.y) > reach * 4 }) return quad }
    }

    /** A line as a point and a direction. */
    private class Line(val x: Float, val y: Float, val dx: Float, val dy: Float)

    private fun fit(points: List<P>): Line {
        val cx = points.sumOf { it.x.toDouble() } / points.size
        val cy = points.sumOf { it.y.toDouble() } / points.size
        var xx = 0.0
        var xy = 0.0
        var yy = 0.0
        for (p in points) {
            xx += (p.x - cx) * (p.x - cx)
            xy += (p.x - cx) * (p.y - cy)
            yy += (p.y - cy) * (p.y - cy)
        }
        val turn = 0.5 * Math.atan2(2 * xy, xx - yy)
        return Line(cx.toFloat(), cy.toFloat(), Math.cos(turn).toFloat(), Math.sin(turn).toFloat())
    }

    private fun crossing(a: Line, b: Line): P? {
        val across = a.dx * b.dy - a.dy * b.dx
        if (abs(across) < 0.2f) return null
        val t = ((b.x - a.x) * b.dy - (b.y - a.y) * b.dx) / across
        return P(a.x + t * a.dx, a.y + t * a.dy)
    }

    private fun sizeOf(quad: List<P>): Float {
        var twice = 0f
        for (i in 0..3) {
            val next = quad[(i + 1) % 4]
            twice += quad[i].x * next.y - next.x * quad[i].y
        }
        return abs(twice) / 2f
    }

    private fun angleAt(before: P, at: P, after: P): Float {
        val ax = before.x - at.x
        val ay = before.y - at.y
        val bx = after.x - at.x
        val by = after.y - at.y
        val lengths = hypot(ax, ay) * hypot(bx, by)
        if (lengths == 0f) return 0f
        return Math.toDegrees(acos(((ax * bx + ay * by) / lengths).coerceIn(-1f, 1f)).toDouble()).toFloat()
    }

    private fun at(light: IntArray, x: Float, y: Float, w: Int, h: Int): Int? =
        if (x < 0 || y < 0 || x >= w || y >= h) null else light[y.toInt() * w + x.toInt()]

    private fun clockwiseFromTopLeft(quad: List<P>): List<P> {
        val cx = quad.map { it.x }.average()
        val cy = quad.map { it.y }.average()
        val round = quad.sortedBy { Math.atan2(it.y - cy, it.x - cx) }
        val first = round.indices.minBy { round[it].x + round[it].y }
        return List(4) { round[(first + it) % 4] }
    }
}
