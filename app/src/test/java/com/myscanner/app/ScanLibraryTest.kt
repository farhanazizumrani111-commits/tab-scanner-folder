package com.myscanner.app

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScanLibraryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val library by lazy { ScanLibrary(folder.root) }

    @Test
    fun `the same name twice keeps both PDFs`() {
        library.create("Essay") { it.write(1) }
        library.create("Essay") { it.write(2) }
        assertEquals(setOf("Essay", "Essay (2)"), library.list().map { it.name }.toSet())
        assertArrayEquals(byteArrayOf(1), folder.root.resolve("Essay.pdf").readBytes())
    }

    @Test
    fun `a failed PDF leaves nothing behind`() {
        assertThrows(IOException::class.java) { library.create("Broken") { throw IOException("full") } }
        assertEquals(0, folder.root.list()?.size)
    }

    @Test
    fun `newest comes first and delete removes it`() {
        library.create("Old") { it.write(1) }.setLastModified(1_000)
        library.create("New") { it.write(1) }.setLastModified(9_000)
        assertEquals(listOf("New", "Old"), library.list().map { it.name })
        library.delete(library.list().first())
        assertEquals(listOf("Old"), library.list().map { it.name })
    }

    @Test
    fun `names are made safe`() {
        assertEquals("Week 3_Task 1", ScanLibrary.safeName(" Week 3/Task 1.pdf "))
        assertEquals("Scan", ScanLibrary.safeName("  "))
        assertEquals("_.._etc", ScanLibrary.safeName("/../etc"))
    }

    @Test
    fun `version numbers are read strictly`() {
        assertEquals(12L, Updater.parseVersion("12\n"))
        assertThrows(IOException::class.java) { Updater.parseVersion("<html>") }
    }
}
