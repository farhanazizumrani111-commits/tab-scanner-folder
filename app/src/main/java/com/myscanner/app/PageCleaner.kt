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
 * and the paper becomes even, while every stroke keeps its own strength. Only then is the ink made darker.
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
        val tone = toneCurve(look)
        // How much of the paper's own shade is kept. A little looks real, none is easiest to read.
        val keepShade = if (look == PageLook.NATURAL) 0.22f else 0f

        // Bands of rows run side by side, but some cores stay free so the screen keeps moving.
        IntStream.range(0, BANDS).parallel().forEach { band ->
            val rows = height * band / BANDS until height * (band + 1) / BANDS
            cleanRows(pixels, width, rows, look, paper, tone, keepShade)
        }
        if (look != PageLook.BLACK_WHITE) sharpen(pixels, width, height, if (look == PageLook.NATURAL) 0.4f else 0.5f)
    }

    private fun cleanRows(
        pixels: IntArray, width: Int, rows: IntRange, look: PageLook, paper: Paper, tone: FloatArray, keepShade: Float,
    ) {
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
                if (look == PageLook.BLACK_WHITE) {
                    red = wanted
                    green = wanted
                    blue = wanted
                } else {
                    // The same factor for all three keeps the colour. Strong colours are darkened less, so pen ink and
                    // pictures stay lively, while grey pencil gets the full effect.
                    val strongest = max(red, max(green, blue))
                    val spread = (strongest - min(red, min(green, blue))) / max(strongest, 0.004f)
                    val colour = ((spread - 0.12f) * 1.9f).coerceIn(0f, 1f)
                    val factor = (wanted + (light - wanted) * colour * 0.85f) / max(light, 0.004f)
                    red *= factor * shade(rowRed[x], keepShade)
                    green *= factor * shade(rowGreen[x], keepShade)
                    blue *= factor * shade(rowBlue[x], keepShade)
                }
                pixels[at] = rgb(red * 255f, green * 255f, blue * 255f)
            }
        }
    }

    private val BANDS = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 4)
    private const val TONE_STEPS = 1023

    private fun toneCurve(look: PageLook) = FloatArray(TONE_STEPS + 1) {
        val light = it.toFloat() / TONE_STEPS
        when (look) {
            PageLook.NATURAL -> min(1f, light / 0.97f).pow(2.1f)
            PageLook.DARK_TEXT -> min(1f, light / 0.955f).pow(3f)
            PageLook.BLACK_WHITE -> smoothStep(0.74f, 0.95f, light)
            else -> light
        }
    }

    private fun smoothStep(from: Float, to: Float, value: Float): Float {
        val t = ((value - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    private fun shade(paper: Float, keep: Float) = 1f - keep * (1f - min(1f, paper / 255f))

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

    /** The colour of the empty paper, measured on a coarse grid. */
    private class Paper(
        private val columns: Int,
        private val rows: Int,
        private val cell: Int,
        private val red: FloatArray,
        private val green: FloatArray,
        private val blue: FloatArray,
    ) {
        /** Works out the paper colour for every point of one row, smoothly between the grid cells. */
        fun row(y: Int, outRed: FloatArray, outGreen: FloatArray, outBlue: FloatArray) {
            val gridY = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, rows - 1f)
            val top = gridY.toInt()
            val bottom = min(rows - 1, top + 1)
            val down = gridY - top
            for (x in outRed.indices) {
                val gridX = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, columns - 1f)
                val left = gridX.toInt()
                val right = min(columns - 1, left + 1)
                val across = gridX - left
                outRed[x] = between(red, top, bottom, left, right, down, across)
                outGreen[x] = between(green, top, bottom, left, right, down, across)
                outBlue[x] = between(blue, top, bottom, left, right, down, across)
            }
        }

        private fun between(from: FloatArray, top: Int, bottom: Int, left: Int, right: Int, down: Float, across: Float): Float {
            val upper = from[top * columns + left] * (1 - across) + from[top * columns + right] * across
            val lower = from[bottom * columns + left] * (1 - across) + from[bottom * columns + right] * across
            return max(8f, upper * (1 - down) + lower * down)
        }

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
                fillUnknown(columns, rows, known, red, green, blue)
                repeat(2) {
                    smooth(columns, rows, red)
                    smooth(columns, rows, green)
                    smooth(columns, rows, blue)
                }
                return Paper(columns, rows, cell, red, green, blue)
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

            private fun gray(pixel: Int) =
                ((pixel shr 16 and 255) * 77 + (pixel shr 8 and 255) * 150 + (pixel and 255) * 29) shr 8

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
        }
    }
}
