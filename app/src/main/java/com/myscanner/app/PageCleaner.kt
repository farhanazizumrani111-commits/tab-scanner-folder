package com.myscanner.app

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The first group is for paper, the second for photos. */
enum class PageLook(val title: String, val forPhotos: Boolean = false) {
    ORIGINAL("Original"),
    NATURAL("Natural"),
    DARK_TEXT("Dark text"),
    BLACK_WHITE("Black & white"),
    VIVID("Vivid", forPhotos = true),
    WARM("Warm", forPhotos = true),
    COOL("Cool", forPhotos = true),
    SOFT("Soft", forPhotos = true),
    GREY("Grey", forPhotos = true),
    OLD_PHOTO("Old photo", forPhotos = true),
}

/**
 * Makes a photographed page easy to read without losing pale writing.
 *
 * It first works out how bright the paper itself is in each part of the page, and divides that out. Shadows go away
 * and the paper becomes even, while every stroke keeps its own strength. Only then is the ink made darker. "Dark text"
 * and "Black & white" also measure how pale the writing is in each part, and bring all of it to the same strong ink.
 */
object PageCleaner {

    /** Changes [pixels] (ARGB, row by row) in place. */
    fun clean(pixels: IntArray, width: Int, height: Int, look: PageLook) {
        if (look == PageLook.ORIGINAL) return
        if (look.forPhotos) {
            PhotoFilters.apply(pixels, width, height, look)
            return
        }
        val paper = Paper.measure(pixels, width, height)
        if (look == PageLook.NATURAL) {
            val tone = FloatArray(TONE_STEPS + 1) { min(1f, it / (0.97f * TONE_STEPS)).pow(2.1f) }
            inBands(height) { rows -> cleanRows(pixels, width, rows, paper, tone) }
            sharpen(pixels, width, height, 0.4f)
        } else {
            val ink = Ink.measure(pixels, width, height, paper)
            inBands(height) { rows -> writeRows(pixels, width, rows, paper, ink, grey = look == PageLook.BLACK_WHITE) }
            whitenBorder(pixels, width, height)
        }
    }

    /**
     * The look a new photo gets by itself: strong writing on white when it shows a page, and nothing changed when it is
     * something else, such as a view or a dark screen. [cutOut] says that a sheet was already found and cut out.
     */
    fun bestLook(pixels: IntArray, width: Int, height: Int, cutOut: Boolean): PageLook {
        val paper = Paper.measure(pixels, width, height)
        val ink = Ink.measure(pixels, width, height, paper)
        val isPage = paper.brightness > 60f && ink.glowing < 0.02f &&
            (cutOut || paper.share > 0.6f && paper.colourfulness < 0.3f && ink.written in 0.004f..0.25f && ink.solidShare < 0.12f)
        return if (isPage) PageLook.DARK_TEXT else PageLook.ORIGINAL
    }

    /** Bands of rows run side by side, but some cores stay free so the screen keeps moving. */
    private fun inBands(height: Int, work: (IntRange) -> Unit) {
        IntStream.range(0, BANDS).parallel().forEach { band -> work(height * band / BANDS until height * (band + 1) / BANDS) }
    }

    /** Paper becomes white, and writing gets the same strong ink everywhere, however pale it was. */
    private fun writeRows(pixels: IntArray, width: Int, rows: IntRange, paper: Paper, ink: Ink, grey: Boolean) {
        val rowRed = FloatArray(width)
        val rowGreen = FloatArray(width)
        val rowBlue = FloatArray(width)
        val from = FloatArray(width)
        val full = FloatArray(width)
        val picture = FloatArray(width)
        for (y in rows) {
            paper.row(y, rowRed, rowGreen, rowBlue)
            ink.row(y, from, full, picture)
            for (x in 0 until width) {
                val at = y * width + x
                val pixel = pixels[at]
                val red = 1f - min(1f, (pixel shr 16 and 255) / rowRed[x])
                val green = 1f - min(1f, (pixel shr 8 and 255) / rowGreen[x])
                val blue = 1f - min(1f, (pixel and 255) / rowBlue[x])
                val dark = brightness(red, green, blue)
                val strongest = max(red, max(green, blue))
                val spread = if (strongest > 0f) (strongest - min(red, min(green, blue))) / strongest else 0f

                // Below [from] it is only the grain of the paper. From [full] on it is ink. In between, things that are
                // no writing, such as the lines of an exercise book, stay as pale as they are.
                val ink = inkOf(dark, spread)
                var wanted = max(INK * smoothStep(from[x], full[x], ink), dark * smoothStep(from[x] * 0.5f, from[x] * 1.1f, dark))
                // Pictures and marked areas keep their own shades.
                if (picture[x] > 0f) wanted += (min(1f, dark * 1.15f) - wanted) * picture[x]
                if (wanted <= 0.004f) {
                    pixels[at] = WHITE
                    continue
                }
                if (grey) {
                    val level = 255f * (1f - wanted)
                    pixels[at] = rgb(level, level, level)
                    continue
                }
                // The same factor for all three keeps the colour of the ink. Grey pencil becomes a clean black.
                val factor = wanted / dark
                val colour = max(((spread - 0.3f) * 2.8f).coerceIn(0f, 0.85f), picture[x])
                pixels[at] = rgb(
                    255f * (1f - wanted - (red * factor - wanted) * colour),
                    255f * (1f - wanted - (green * factor - wanted) * colour),
                    255f * (1f - wanted - (blue * factor - wanted) * colour),
                )
            }
        }
    }

    /** How much of the [dark] is ink. Pale and colourful at once is a printed line and no pencil, so it counts for less. */
    private fun inkOf(dark: Float, spread: Float): Float =
        if (dark > 0.24f) dark else dark * (1f - 0.5f * smoothStep(0.45f, 0.8f, spread) * min(1f, (0.24f - dark) * 12f))

    /** A dark rim of the table can be left where the paper was cut out. It goes, unless something larger starts there. */
    private fun whitenBorder(pixels: IntArray, width: Int, height: Int) {
        val reach = max(width, height) / 70
        fun whiten(start: Int, step: Int, length: Int) {
            var depth = 0
            while (depth <= reach && depth < length && (pixels[start + depth * step] shr 8 and 255) < 215) depth++
            if (depth <= reach) for (i in 0 until depth) pixels[start + i * step] = WHITE
        }
        for (y in 0 until height) {
            whiten(y * width, 1, width)
            whiten(y * width + width - 1, -1, width)
        }
        for (x in 0 until width) {
            whiten(x, width, height)
            whiten((height - 1) * width + x, -width, height)
        }
    }

    private fun cleanRows(pixels: IntArray, width: Int, rows: IntRange, paper: Paper, tone: FloatArray) {
        val rowRed = FloatArray(width)
        val rowGreen = FloatArray(width)
        val rowBlue = FloatArray(width)
        for (y in rows) {
            paper.row(y, rowRed, rowGreen, rowBlue)
            for (x in 0 until width) {
                val at = y * width + x
                val pixel = pixels[at]
                var red = min(1f, (pixel shr 16 and 255) / rowRed[x])
                var green = min(1f, (pixel shr 8 and 255) / rowGreen[x])
                var blue = min(1f, (pixel and 255) / rowBlue[x])

                val light = brightness(red, green, blue)
                val wanted = tone[(light * TONE_STEPS).toInt()]
                // The same factor for all three keeps the colour. Strong colours are darkened less, so pen ink and
                // pictures stay lively, while grey pencil gets the full effect.
                val strongest = max(red, max(green, blue))
                val spread = (strongest - min(red, min(green, blue))) / max(strongest, 0.004f)
                val colour = ((spread - 0.12f) * 1.9f).coerceIn(0f, 1f)
                val factor = (wanted + (light - wanted) * colour * 0.85f) / max(light, 0.004f)
                red *= factor * shade(rowRed[x])
                green *= factor * shade(rowGreen[x])
                blue *= factor * shade(rowBlue[x])
                pixels[at] = rgb(red * 255f, green * 255f, blue * 255f)
            }
        }
    }

    private val BANDS = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 4)
    private const val TONE_STEPS = 1023
    private const val WHITE = -1

    /** How dark writing becomes. A little less than black looks like print. */
    private const val INK = 0.93f

    private fun smoothStep(from: Float, to: Float, value: Float): Float {
        val t = ((value - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** A little of the paper's own shade is kept, which looks real. */
    private fun shade(paper: Float) = 1f - 0.22f * (1f - min(1f, paper / 255f))

    private fun brightness(red: Float, green: Float, blue: Float) = 0.299f * red + 0.587f * green + 0.114f * blue

    private fun rgb(red: Float, green: Float, blue: Float): Int =
        (255 shl 24) or (byte(red) shl 16) or (byte(green) shl 8) or byte(blue)

    private fun byte(value: Float) = value.roundToInt().coerceIn(0, 255)

    /** Compares each point with its four neighbours and makes the difference a little stronger. */
    private fun sharpen(pixels: IntArray, width: Int, height: Int, amount: Float) {
        if (width < 3 || height < 3) return
        var above = pixels.copyOfRange(0, width)
        var here = pixels.copyOfRange(width, 2 * width)
        for (y in 1 until height - 1) {
            val below = pixels.copyOfRange((y + 1) * width, (y + 2) * width)
            for (x in 1 until width - 1) {
                var result = 255 shl 24
                var shift = 16
                while (shift >= 0) {
                    val value = here[x] shr shift and 255
                    val around = (above[x] shr shift and 255) + (below[x] shr shift and 255) +
                        (here[x - 1] shr shift and 255) + (here[x + 1] shr shift and 255)
                    result = result or (byte(value + amount * (value - around / 4f)) shl shift)
                    shift -= 8
                }
                pixels[y * width + x] = result
            }
            above = here
            here = below
        }
    }

    /** Three values for every cell of a coarse grid, read smoothly between the cells. */
    private open class Grid(
        val columns: Int,
        val rows: Int,
        val cell: Int,
        private val first: FloatArray,
        private val second: FloatArray,
        private val third: FloatArray,
    ) {
        /** Works out the three values for every point of one row. */
        fun row(y: Int, outFirst: FloatArray, outSecond: FloatArray, outThird: FloatArray) {
            val gridY = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, rows - 1f)
            val top = gridY.toInt()
            val bottom = min(rows - 1, top + 1)
            val down = gridY - top
            for (x in outFirst.indices) {
                val gridX = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, columns - 1f)
                val left = gridX.toInt()
                val right = min(columns - 1, left + 1)
                val across = gridX - left
                outFirst[x] = between(first, top, bottom, left, right, down, across)
                outSecond[x] = between(second, top, bottom, left, right, down, across)
                outThird[x] = between(third, top, bottom, left, right, down, across)
            }
        }

        private fun between(from: FloatArray, top: Int, bottom: Int, left: Int, right: Int, down: Float, across: Float): Float {
            val upper = from[top * columns + left] * (1 - across) + from[top * columns + right] * across
            val lower = from[bottom * columns + left] * (1 - across) + from[bottom * columns + right] * across
            return upper * (1 - down) + lower * down
        }
    }

    /** How pale the writing is in each part of the page, and what is a picture and not writing. */
    private class Ink(
        columns: Int, rows: Int, cell: Int, from: FloatArray, full: FloatArray, picture: FloatArray,
        /** Shares of the page: brighter than the paper, covered with ink, and cells that are filled with colour. */
        val glowing: Float, val written: Float, val solidShare: Float,
    ) : Grid(columns, rows, cell, from, full, picture) {
        companion object {
            private const val SOLID = 0.78f

            fun measure(pixels: IntArray, width: Int, height: Int, paper: Paper): Ink {
                val columns = paper.columns
                val rows = paper.rows
                val cell = paper.cell
                val from = FloatArray(columns * rows)
                val full = FloatArray(columns * rows)
                val picture = FloatArray(columns * rows)
                val depth = FloatArray(columns * rows)
                val filled = FloatArray(columns * rows)
                val counts = IntArray(101)
                var glowing = 0
                var written = 0
                var points = 0
                for (row in 0 until rows) for (column in 0 until columns) {
                    val at = row * columns + column
                    val white = max(8f, paper.level(at))
                    counts.fill(0)
                    var total = 0
                    var grain = 0f
                    var grains = 0
                    for (y in row * cell until min(height, (row + 1) * cell) step 2) {
                        var before = Float.NaN
                        for (x in column * cell until min(width, (column + 1) * cell)) {
                            val pixel = pixels[y * width + x]
                            val dark = 1f - gray(pixel) / white
                            if (dark < -0.25f) glowing++
                            if (dark > 0.15f) written++
                            counts[(paper.ink(at, pixel, dark) * 100f).toInt().coerceIn(0, 100)]++
                            total++
                            // How much empty paper changes from one point to the next is the grain of the camera.
                            if (dark < 0.1f && !before.isNaN()) {
                                grain += abs(dark - before)
                                grains++
                            }
                            before = if (dark < 0.1f) dark else Float.NaN
                        }
                    }
                    points += total
                    val noise = if (grains > total / 5) 0.886f * grain / grains else 0.015f
                    from[at] = min(0.13f, 0.035f + 2.2f * noise)
                    var solid = 0
                    for (level in 12..100) solid += counts[level]
                    filled[at] = solid.toFloat() / total
                    var left = (total * 0.025f).toInt()
                    var level = 100
                    while (level > 0 && left >= counts[level]) left -= counts[level--]
                    depth[at] = level / 100f
                }
                // Empty cells follow the writing beside them. Far from any writing nothing has to be made stronger.
                for (row in 0 until rows) for (column in 0 until columns) {
                    val at = row * columns + column
                    val least = max(0.08f, from[at] + 0.025f)
                    var strength = depth[at]
                    if (strength < least) {
                        val beside = neighbours(row, column, rows, columns).filter { depth[it] >= least }
                        strength = beside.minOfOrNull { depth[it] } ?: 0.6f
                    }
                    full[at] = max(from[at] + 0.05f, strength.coerceIn(0.12f, 0.7f) * 0.7f)
                    // A picture is filled all over. The cells along its edge belong to it too.
                    val inPicture = filled[at] > SOLID ||
                        filled[at] > 0.2f && neighbours(row, column, rows, columns).any { filled[it] > SOLID }
                    picture[at] = if (inPicture) 1f else 0f
                }
                smooth(columns, rows, from)
                smooth(columns, rows, full)
                val solidShare = picture.sum() / picture.size
                smooth(columns, rows, picture)
                return Ink(
                    columns, rows, cell, from, full, picture,
                    glowing.toFloat() / points, written.toFloat() / points, solidShare,
                )
            }
        }
    }

    private fun gray(pixel: Int) =
        ((pixel shr 16 and 255) * 77 + (pixel shr 8 and 255) * 150 + (pixel and 255) * 29) shr 8

    private fun smooth(columns: Int, rows: Int, values: FloatArray) {
        val before = values.copyOf()
        for (row in 0 until rows) for (column in 0 until columns) {
            val near = neighbours(row, column, rows, columns)
            var sum = 0f
            for (at in near) sum += before[at]
            values[row * columns + column] = sum / near.size
        }
    }

    private fun neighbours(row: Int, column: Int, rows: Int, columns: Int): List<Int> = buildList(9) {
        for (y in max(0, row - 1)..min(rows - 1, row + 1)) {
            for (x in max(0, column - 1)..min(columns - 1, column + 1)) add(y * columns + x)
        }
    }

    /** The colour of the empty paper. [share] says how much of the picture is paper. */
    private class Paper(
        columns: Int, rows: Int, cell: Int,
        private val red: FloatArray, private val green: FloatArray, private val blue: FloatArray, val share: Float,
    ) : Grid(columns, rows, cell, red, green, blue) {
        fun level(at: Int) = brightness(red[at], green[at], blue[at])

        /** How much ink a point in one cell has. */
        fun ink(at: Int, pixel: Int, dark: Float): Float {
            if (dark > 0.24f || dark < 0.06f) return dark
            val r = 1f - min(1f, (pixel shr 16 and 255) / red[at])
            val g = 1f - min(1f, (pixel shr 8 and 255) / green[at])
            val b = 1f - min(1f, (pixel and 255) / blue[at])
            val strongest = max(r, max(g, b))
            return if (strongest <= 0f) dark else inkOf(dark, (strongest - min(r, min(g, b))) / strongest)
        }

        val brightness: Float get() = red.indices.map { level(it) }.average().toFloat()
        val colourfulness: Float get() = red.indices.map {
            1f - min(red[it], min(green[it], blue[it])) / max(red[it], max(green[it], blue[it]))
        }.average().toFloat()

        companion object {
            fun measure(pixels: IntArray, width: Int, height: Int): Paper {
                val cell = max(12, max(width, height) / 60)
                val columns = (width + cell - 1) / cell
                val rows = (height + cell - 1) / cell
                val red = FloatArray(columns * rows)
                val green = FloatArray(columns * rows)
                val blue = FloatArray(columns * rows)
                val light = FloatArray(columns * rows)
                val even = BooleanArray(columns * rows)
                val counts = IntArray(256)

                for (row in 0 until rows) for (column in 0 until columns) {
                    val left = column * cell
                    val top = row * cell
                    val right = min(width, left + cell)
                    val bottom = min(height, top + cell)

                    // The brighter part of a cell is paper, the darker part is ink.
                    counts.fill(0)
                    var total = 0
                    for (y in top until bottom step 2) for (x in left until right step 2) {
                        counts[gray(pixels[y * width + x])]++
                        total++
                    }
                    val level = brightnessOf(counts, total * 0.3f)
                    // Part paper and part picture or ink: the brightest points are much brighter than the rest.
                    even[row * columns + column] = level >= brightnessOf(counts, total * 0.05f) * 0.85f

                    var sumRed = 0L
                    var sumGreen = 0L
                    var sumBlue = 0L
                    var used = 0
                    for (y in top until bottom step 2) for (x in left until right step 2) {
                        val pixel = pixels[y * width + x]
                        if (gray(pixel) >= level) {
                            sumRed += pixel shr 16 and 255
                            sumGreen += pixel shr 8 and 255
                            sumBlue += pixel and 255
                            used++
                        }
                    }
                    val at = row * columns + column
                    red[at] = max(1f, sumRed.toFloat() / used)
                    green[at] = max(1f, sumGreen.toFloat() / used)
                    blue[at] = max(1f, sumBlue.toFloat() / used)
                    light[at] = level.toFloat()
                }

                // Cells that do not belong to the paper are pictures. Their paper colour comes from around them.
                val known = findPaper(columns, rows, light, even, red, green, blue)
                val share = known.count { it }.toFloat() / known.size
                fillUnknown(columns, rows, known, red, green, blue)
                repeat(2) {
                    smooth(columns, rows, red)
                    smooth(columns, rows, green)
                    smooth(columns, rows, blue)
                }
                for (colour in listOf(red, green, blue)) for (at in colour.indices) colour[at] = max(8f, colour[at])
                return Paper(columns, rows, cell, red, green, blue, share)
            }

            /**
             * Starts at the brightest cells and walks outwards. Paper changes slowly, or gets darker but keeps its colour
             * where a shadow begins. The edge of a picture is a jump in both, so the walk stops there. Cells that are not
             * [even] lie across such an edge and would lead into the picture, so they are never used.
             */
            private fun findPaper(
                columns: Int, rows: Int, light: FloatArray, even: BooleanArray,
                red: FloatArray, green: FloatArray, blue: FloatArray,
            ): BooleanArray {
                val bright = light.sorted()[(light.size * 0.85f).toInt().coerceAtMost(light.size - 1)]
                val paper = BooleanArray(light.size) { even[it] && light[it] >= bright * 0.92f }
                val waiting = ArrayDeque(light.indices.filter { paper[it] })
                while (waiting.isNotEmpty()) {
                    val from = waiting.removeFirst()
                    for (to in neighbours(from / columns, from % columns, rows, columns)) {
                        if (paper[to] || !even[to]) continue
                        val drop = light[to] / max(1f, light[from])
                        val sameColour = abs(red[to] / green[to] * green[from] / red[from] - 1f) < 0.05f &&
                            abs(blue[to] / green[to] * green[from] / blue[from] - 1f) < 0.05f
                        if (sameColour && drop > 0.6f || drop > 0.9f) {
                            paper[to] = true
                            waiting.addLast(to)
                        }
                    }
                }
                return paper
            }

            /** The level that [share] of the counted points reach, starting from the brightest. */
            private fun brightnessOf(counts: IntArray, share: Float): Int {
                var level = 255
                var seen = 0
                while (level > 0 && seen + counts[level] < share) seen += counts[level--]
                return level
            }

            private fun fillUnknown(columns: Int, rows: Int, known: BooleanArray, vararg colours: FloatArray) {
                var left = known.count { !it }
                while (left > 0) {
                    val before = known.copyOf()
                    var filled = 0
                    for (row in 0 until rows) for (column in 0 until columns) {
                        val at = row * columns + column
                        if (before[at]) continue
                        val near = neighbours(row, column, rows, columns).filter { before[it] }
                        if (near.isEmpty()) continue
                        for (colour in colours) colour[at] = near.map { colour[it] }.average().toFloat()
                        known[at] = true
                        filled++
                    }
                    if (filled == 0) return
                    left -= filled
                }
            }
        }
    }
}
