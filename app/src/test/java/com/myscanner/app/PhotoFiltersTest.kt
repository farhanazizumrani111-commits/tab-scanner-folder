package com.myscanner.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoFiltersTest {
    private val filters = listOf(
        PageLook.VIVID, PageLook.WARM, PageLook.COOL, PageLook.SOFT, PageLook.GREY, PageLook.OLD_PHOTO
    )

    /** The colour in the middle of an even picture after a filter: red, green, blue. */
    private fun after(look: PageLook, colour: Int): List<Int> {
        val pixels = IntArray(21 * 21) { colour or (255 shl 24) }
        PageCleaner.clean(pixels, 21, 21, look)
        val middle = pixels[10 * 21 + 10]
        return listOf(middle shr 16 and 255, middle shr 8 and 255, middle and 255)
    }

    @Test
    fun `every filter changes the picture and stays solid`() {
        for (look in filters) {
            assertTrue("$look does nothing", after(look, 0x6A4C9C) != listOf(0x6A, 0x4C, 0x9C))
            val pixels = IntArray(9) { 0xFF336699.toInt() }
            PageCleaner.clean(pixels, 3, 3, look)
            assertTrue(pixels.all { it ushr 24 == 255 })
        }
    }

    @Test
    fun `grey has no colour, vivid has more`() {
        assertEquals(1, after(PageLook.GREY, 0xB04020).toSet().size)
        val vivid = after(PageLook.VIVID, 0xA06050)
        assertTrue(vivid.max() - vivid.min() > 0x50)
    }

    @Test
    fun `warm leans to red and cool to blue`() {
        val warm = after(PageLook.WARM, 0x808080)
        val cool = after(PageLook.COOL, 0x808080)
        assertTrue(warm[0] > warm[2])
        assertTrue(cool[2] > cool[0])
    }

    @Test
    fun `dark writing on white paper stays readable`() {
        for (look in filters) assertTrue("$look", after(look, 0xF5F5F5).sum() - after(look, 0x202020).sum() > 350)
    }
}
