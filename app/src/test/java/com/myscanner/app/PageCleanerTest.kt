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
    fun `pale writing becomes as dark as print`() {
        for (ink in listOf(0.85f, 0.7f, 0.3f)) for (look in listOf(PageLook.DARK_TEXT, PageLook.BLACK_WHITE)) {
            val pixels = page(ink)
            PageCleaner.clean(pixels, width, height, look)
            for (x in listOf(60, 300, 540)) {
                assertTrue("$look, ink $ink at $x is only ${pixels.green(x, 411)}", pixels.green(x, 411) < 70)
                assertTrue("$look, paper at $x is ${pixels.green(x, 425)}", pixels.green(x, 425) > 250)
            }
        }
    }

    @Test
    fun `empty paper stays empty`() {
        val random = java.util.Random(3)
        val pixels = IntArray(width * height) { at ->
            val level = (210f - 80f * (at % width) / width + random.nextGaussian() * 3).toInt()
            (255 shl 24) or (level shl 16) or (level shl 8) or level
        }
        PageCleaner.clean(pixels, width, height, PageLook.DARK_TEXT)
        val specks = pixels.count { (it shr 8 and 255) < 200 }
        assertTrue("$specks specks", specks < pixels.size / 2000)
    }

    @Test
    fun `the lines of an exercise book stay pale`() {
        val pixels = page(ink = 0.4f)
        for (y in 30 until height step 40) for (x in 0 until width) {
            val paper = 235f - 110f * x / width
            pixels[y * width + x] =
                (255 shl 24) or ((paper * 0.83f).toInt() shl 16) or ((paper * 0.9f).toInt() shl 8) or (paper * 0.99f).toInt()
        }
        PageCleaner.clean(pixels, width, height, PageLook.DARK_TEXT)
        for (x in listOf(60, 300, 540)) assertTrue("line at $x is ${pixels.green(x, 430)}", pixels.green(x, 430) > 185)
    }

    @Test
    fun `a rim of the table goes away`() {
        val pixels = page(ink = 0.4f)
        for (y in 0 until height) for (x in 0 until 5) pixels[y * width + x] = 0xFF402818.toInt()
        PageCleaner.clean(pixels, width, height, PageLook.DARK_TEXT)
        assertTrue(pixels.green(1, 425) > 250)
    }

    @Test
    fun `only a page gets strong writing by itself`() {
        assertEquals(PageLook.DARK_TEXT, PageCleaner.bestLook(page(ink = 0.5f), width, height, cutOut = true))
        assertEquals(PageLook.DARK_TEXT, PageCleaner.bestLook(page(ink = 0.5f), width, height, cutOut = false))
        // A dark screen with bright letters would become unreadable.
        val screen = IntArray(width * height) { if (it / width % 40 in 10..12) 0xFFE0E0E0.toInt() else 0xFF202020.toInt() }
        assertEquals(PageLook.ORIGINAL, PageCleaner.bestLook(screen, width, height, cutOut = true))
        // A view: blue sky over green land.
        val view = IntArray(width * height) { at ->
            val y = at / width
            if (y < 350) (255 shl 24) or ((90 + y / 5) shl 16) or ((140 + y / 6) shl 8) or 235 else 0xFF4C7A36.toInt()
        }
        assertEquals(PageLook.ORIGINAL, PageCleaner.bestLook(view, width, height, cutOut = false))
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
