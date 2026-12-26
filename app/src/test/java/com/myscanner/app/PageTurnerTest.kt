package com.myscanner.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PageTurnerTest {
    @Test
    fun `the angle of the text gives the turns`() {
        assertEquals(0, PageTurner.turnsFor(3.5f))
        assertEquals(0, PageTurner.turnsFor(-12f))
        // Text that runs downwards needs three turns to the right, which is one to the left.
        assertEquals(3, PageTurner.turnsFor(89.6f))
        assertEquals(1, PageTurner.turnsFor(-90.2f))
        assertEquals(2, PageTurner.turnsFor(179f))
        assertEquals(2, PageTurner.turnsFor(-178f))
    }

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
