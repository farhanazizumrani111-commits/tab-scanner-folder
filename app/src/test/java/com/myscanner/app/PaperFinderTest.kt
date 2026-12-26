package com.myscanner.app

import java.util.Random
import kotlin.math.hypot
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperFinderTest {
    private val width = 640
    private val height = 480
    private val sheet = listOf(Spot(0.22f, 0.15f), Spot(0.74f, 0.2f), Spot(0.8f, 0.88f), Spot(0.16f, 0.82f))

    /** A sheet with writing on it, lying on a table, with camera grain and light that falls off to one side. */
    private fun scene(corners: List<Spot>, paper: Int, table: Int, falloff: Float = 0.25f): IntArray {
        val random = Random(7)
        return IntArray(width * height) { at ->
            val x = (at % width + 0.5f) / width
            val y = (at / width + 0.5f) / height
            val inside = corners.indices.all { i ->
                val a = corners[i]
                val b = corners[(i + 1) % corners.size]
                (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x) > 0
            }
            val writing = inside && (at / width) % 24 in 10..12 && (at % width) % 90 > 12
            val base = if (writing) paper * 0.35f else if (inside) paper.toFloat() else table.toFloat()
            (base * (1 - falloff * x) + random.nextGaussian() * 4).toInt().coerceIn(0, 255)
        }
    }

    private fun assertFound(scene: IntArray, corners: List<Spot>) {
        val found = PaperFinder.find(scene, width, height)
        assertNotNull("nothing found", found)
        found!!.points.zip(corners).forEach { (a, b) ->
            assertTrue("corner $a should be near $b", hypot(a.x - b.x, a.y - b.y) < 0.02f)
        }
    }

    @Test
    fun `finds white paper on a dark table`() = assertFound(scene(sheet, 225, 60), sheet)

    @Test
    fun `finds paper on a light wooden table`() = assertFound(scene(sheet, 230, 140, falloff = 0.15f), sheet)

    @Test
    fun `finds paper on wood that is just as bright, by its colour`() {
        val light = scene(sheet, 170, 165, falloff = 0.2f)
        val onPaper = scene(sheet, 200, 0, falloff = 0f)
        val colour = IntArray(light.size) { if (onPaper[it] > 35) 3 else 34 }
        val found = PaperFinder.find(light, width, height, colour)
        assertNotNull(found)
        found!!.points.zip(sheet).forEach { (a, b) -> assertTrue("$a $b", hypot(a.x - b.x, a.y - b.y) < 0.03f) }
    }

    @Test
    fun `finds a dark cover on a bright table`() = assertFound(scene(sheet, 45, 210, falloff = 0.1f), sheet)

    @Test
    fun `finds nothing on an empty table`() {
        assertNull(PaperFinder.find(scene(emptyList<Spot>().ifEmpty { listOf(Spot(2f, 2f), Spot(3f, 2f), Spot(3f, 3f)) }, 230, 120), width, height))
    }

    @Test
    fun `finds nothing when the picture is only paper`() {
        val everything = listOf(Spot(-1f, -1f), Spot(2f, -1f), Spot(2f, 2f), Spot(-1f, 2f))
        assertNull(PaperFinder.find(scene(everything, 225, 60), width, height))
    }

    @Test
    fun `a triangle is not a sheet`() {
        assertNull(PaperFinder.find(scene(listOf(Spot(0.5f, 0.1f), Spot(0.9f, 0.9f), Spot(0.1f, 0.9f)), 225, 60), width, height))
    }
}
