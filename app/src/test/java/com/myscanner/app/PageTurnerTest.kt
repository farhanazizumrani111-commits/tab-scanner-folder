package com.myscanner.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PageTurnerTest {
    @Test
    fun `a sideways page is turned to the readable direction`() {
        assertEquals(1, PageTurner.bestTurn(floatArrayOf(3f, 60f, 2f, 5f)))
        assertEquals(3, PageTurner.bestTurn(floatArrayOf(0f, 4f, 1f, 25f)))
    }

    @Test
    fun `an upside down page is turned twice`() {
        assertEquals(2, PageTurner.bestTurn(floatArrayOf(12f, 0f, 48f, 0f)))
    }

    @Test
    fun `a page that is upright or hard to read stays as it is`() {
        assertEquals(0, PageTurner.bestTurn(floatArrayOf(30f, 5f, 33f, 0f)))
        assertEquals(0, PageTurner.bestTurn(floatArrayOf(0f, 0f, 0f, 0f)))
        assertEquals(0, PageTurner.bestTurn(floatArrayOf(0f, 5f, 0f, 2f)))
    }
}
