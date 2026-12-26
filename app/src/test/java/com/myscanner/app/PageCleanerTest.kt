package com.myscanner.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageCleanerTest {
    private val width = 600
    private val height = 800

    /** Paper with a shadow from left (bright) to right (dark), and strokes that are [ink] as bright as the paper. */
    private fun page(ink: Float, blue: Float = ink) = IntArray(width * height) { at ->
        val x = at % width
        val y = at / width
        val paper = 235f - 110f * x / width
        val stroke = y % 40 in 10..12
        val level = (paper * if (stroke) ink else 1f).toInt()
        val blueLevel = (paper * if (stroke) blue else 1f).toInt()
        (255 shl 24) or (level shl 16) or (level shl 8) or blueLevel
    }

    private fun IntArray.green(x: Int, y: Int) = this[y * width + x] shr 8 and 255

    @Test
    fun `pale writing gets stronger in bright and shaded parts`() {
        for (look in listOf(PageLook.NATURAL, PageLook.DARK_TEXT, PageLook.BLACK_WHITE)) {
            val pixels = page(ink = 0.85f)
            PageCleaner.clean(pixels, width, height, look)
            for (x in listOf(60, 300, 540)) {
                val contrast = pixels.green(x, 411).toFloat() / pixels.green(x, 425)
                assertTrue("$look at $x keeps only $contrast", contrast < 0.8f)
            }
        }
    }

    @Test
    fun `the shadow goes away`() {
        val pixels = page(ink = 0.4f)
        PageCleaner.clean(pixels, width, height, PageLook.DARK_TEXT)
        assertTrue(pixels.green(60, 425) > 240)
        assertTrue(pixels.green(540, 425) > 240)
    }

    @Test
    fun `blue ink stays blue`() {
        val pixels = page(ink = 0.45f, blue = 0.8f)
        PageCleaner.clean(pixels, width, height, PageLook.NATURAL)
        val stroke = pixels[411 * width + 300]
        assertTrue((stroke and 255) > (stroke shr 16 and 255) * 1.4)
    }

    @Test
    fun `a large dark picture stays dark`() {
        val pixels = page(ink = 0.4f)
        for (y in 300 until 560) for (x in 150 until 450) pixels[y * width + x] = 0xFF282828.toInt()
        PageCleaner.clean(pixels, width, height, PageLook.NATURAL)
        assertTrue(pixels.green(300, 430) < 60)
    }

    @Test
    fun `a coloured picture is not washed out`() {
        val pixels = page(ink = 0.4f)
        for (y in 300 until 560) for (x in 150 until 450) pixels[y * width + x] = 0xFF6E8C50.toInt()
        PageCleaner.clean(pixels, width, height, PageLook.NATURAL)
        val green = pixels.green(300, 430)
        assertTrue("green is $green", green in 100..215)
    }

    @Test
    fun `a picture with a slanted edge stays whole`() {
        // As in a photo that was not taken quite straight. The slant leaves many cells half paper, half picture.
        val pixels = page(ink = 0.4f)
        for (y in 300 until 640) for (x in (150 + (y - 300) / 15) until 450) {
            val shade = 60 + (y - 300) / 12
            pixels[y * width + x] = (255 shl 24) or (shade * 3 / 4 shl 16) or (shade shl 8) or (shade * 2 / 3)
        }
        PageCleaner.clean(pixels, width, height, PageLook.NATURAL)
        for (y in listOf(330, 470, 620)) for (x in listOf(200, 300, 430)) {
            assertTrue("at $x,$y green is ${pixels.green(x, y)}", pixels.green(x, y) < 150)
        }
    }

    @Test
    fun `original is left alone`() {
        val pixels = page(ink = 0.5f)
        val before = pixels.copyOf()
        PageCleaner.clean(pixels, width, height, PageLook.ORIGINAL)
        assertEquals(before.toList(), pixels.toList())
    }
}
