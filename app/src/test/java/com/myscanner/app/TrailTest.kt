package com.myscanner.app

import com.myscanner.app.Screen.ADDED
import com.myscanner.app.Screen.CAMERA
import com.myscanner.app.Screen.HOME
import com.myscanner.app.Screen.PAGES
import com.myscanner.app.Screen.SAVE
import org.junit.Assert.assertEquals
import org.junit.Test

class TrailTest {
    private fun walk(vararg screens: Screen): List<Screen> =
        screens.toList().zipWithNext().fold(emptyList()) { trail, (from, to) -> trailAfter(trail, from, to) }

    @Test
    fun `back returns to the screen before`() {
        assertEquals(listOf(HOME, ADDED), walk(HOME, ADDED, SAVE))
        assertEquals(listOf(HOME, ADDED, SAVE), walk(HOME, ADDED, SAVE, PAGES))
    }

    @Test
    fun `going round does not grow the way back`() {
        assertEquals(listOf(HOME, ADDED), walk(HOME, ADDED, SAVE, PAGES, SAVE))
        assertEquals(listOf(HOME), walk(HOME, ADDED, SAVE, ADDED, ADDED))
    }

    @Test
    fun `back from the camera returns to the pages, never the other way`() {
        assertEquals(listOf(HOME), walk(HOME, CAMERA, ADDED))
        assertEquals(listOf(HOME, ADDED), walk(HOME, CAMERA, ADDED, CAMERA))
        assertEquals(listOf(HOME, ADDED), walk(HOME, CAMERA, ADDED, CAMERA, ADDED, SAVE))
    }

    @Test
    fun `the front page is the end of the way back`() {
        assertEquals(emptyList<Screen>(), walk(HOME, ADDED, SAVE, HOME))
    }
}
