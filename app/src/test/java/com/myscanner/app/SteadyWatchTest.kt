package com.myscanner.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SteadyWatchTest {
    private fun sheet(shift: Float = 0f) =
        Corners(listOf(Spot(0.2f + shift, 0.2f), Spot(0.8f + shift, 0.2f), Spot(0.8f + shift, 0.8f), Spot(0.2f + shift, 0.8f)))

    /** Shows the same frame every 50 ms and returns when the photo is taken, or null. */
    private fun SteadyWatch.hold(corners: Corners?, from: Long, until: Long): Long? =
        (from..until step 50).firstOrNull { update(corners, it) >= 1f }

    @Test
    fun `takes the photo soon after the sheet is still`() {
        val taken = SteadyWatch(0, null).hold(sheet(), 0, 3_000)
        assertTrue("taken at $taken", taken != null && taken in 600..1_300)
    }

    @Test
    fun `waits while the sheet moves`() {
        val watch = SteadyWatch(0, null)
        for (step in 0..40) assertTrue(watch.update(sheet(shift = (step % 2) * 0.05f), step * 50L) < 1f)
    }

    @Test
    fun `does not take the same page twice at once`() {
        assertEquals(null, SteadyWatch(0, sheet()).hold(sheet(), 0, 3_500))
        val watch = SteadyWatch(0, sheet())
        watch.hold(null, 0, 1_000)
        assertTrue(watch.hold(sheet(), 1_050, 2_500) != null)
    }
}
