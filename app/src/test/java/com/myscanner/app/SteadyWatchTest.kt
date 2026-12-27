package com.myscanner.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SteadyWatchTest {
    private fun sheet(shift: Float = 0f) =
        Corners(listOf(Spot(0.2f + shift, 0.2f), Spot(0.8f + shift, 0.2f), Spot(0.8f + shift, 0.8f), Spot(0.2f + shift, 0.8f)))

    /** Shows a frame every 50 ms and returns when the photo is taken, or null. */
    private fun SteadyWatch.watch(from: Long, until: Long, turning: Float = 0f, frame: (Int) -> Corners?): Long? =
        (from..until step 50).withIndex().firstOrNull { (number, time) -> update(frame(number), time, turning) >= 1f }?.value

    private fun SteadyWatch.hold(corners: Corners?, from: Long, until: Long) = watch(from, until) { corners }

    @Test
    fun `takes the photo soon after the sheet is still`() {
        val taken = SteadyWatch(0, null).hold(sheet(), 0, 3_000)
        assertTrue("taken at $taken", taken != null && taken in 500..900)
    }

    @Test
    fun `a trembling hand does not stop it`() {
        val taken = SteadyWatch(0, null).watch(0, 3_000, turning = 0.1f) { sheet(shift = (it % 2) * 0.03f) }
        assertTrue("taken at $taken", taken != null && taken < 1_200)
    }

    @Test
    fun `missed frames and a corner that jumps do not stop it`() {
        val wrong = Corners(sheet().points.toMutableList().also { it[2] = Spot(0.6f, 0.95f) })
        val taken = SteadyWatch(0, null).watch(0, 3_000) { listOf(sheet(), null, sheet(), wrong)[it % 4] }
        assertTrue("taken at $taken", taken != null && taken < 1_500)
    }

    @Test
    fun `waits while the camera still moves`() {
        assertEquals(null, SteadyWatch(0, null).watch(0, 3_000) { sheet(shift = if (it % 2 == 0) -0.09f else 0.09f) })
        assertEquals(null, SteadyWatch(0, null).watch(0, 3_000, turning = 1f) { sheet() })
    }

    @Test
    fun `does not cut off a sheet that runs out of the picture`() {
        assertEquals(null, SteadyWatch(0, null).hold(sheet(shift = 0.25f).let { s -> Corners(s.points.map { Spot(it.x.coerceAtMost(1f), it.y) }) }, 0, 3_000))
    }

    @Test
    fun `the outline follows without trembling`() {
        val watch = SteadyWatch(0, null)
        watch.watch(0, 300) { sheet(shift = (it % 2) * 0.02f) }
        val before = watch.sheet!!
        watch.update(sheet(shift = 0.02f), 350)
        assertTrue(watch.sheet!!.distanceTo(before) < 0.01f)
    }

    @Test
    fun `does not take the same page twice at once`() {
        assertEquals(null, SteadyWatch(0, sheet()).hold(sheet(), 0, 2_500))
        val watch = SteadyWatch(0, sheet())
        watch.hold(null, 0, 1_000)
        assertTrue(watch.hold(sheet(), 1_050, 2_500) != null)
    }
}
