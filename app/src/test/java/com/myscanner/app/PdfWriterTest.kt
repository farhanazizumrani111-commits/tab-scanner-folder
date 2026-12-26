package com.myscanner.app

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfWriterTest {
    private fun pdf(vararg pages: PdfPage): String {
        val out = ByteArrayOutputStream()
        PdfWriter.write(pages.toList(), out)
        return out.toString("ISO-8859-1")
    }

    private fun page(width: Int, height: Int) = PdfPage(width, height) { ByteArray(300) { it.toByte() } }

    @Test
    fun `every xref entry points at its object`() {
        val text = pdf(page(1000, 1400), page(2800, 1752))
        val xref = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.startsWith("xref\n0 9\n", xref))

        val entries = text.substring(xref).lines().drop(3).take(8)
        entries.forEachIndexed { index, line ->
            assertTrue(text.startsWith("${index + 1} 0 obj\n", line.take(10).toInt()))
        }
    }

    @Test
    fun `page turns to match the image`() {
        val text = pdf(page(1000, 1400), page(2800, 1752))
        assertTrue(text.contains("/MediaBox [0 0 595.00 842.00]"))
        assertTrue(text.contains("/MediaBox [0 0 842.00 595.00]"))
        assertTrue(text.contains("/Count 2"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `an empty document is refused`() {
        pdf()
    }

    @Test
    fun `file names are made safe`() {
        assertEquals("Week 3_Task 1.pdf", PageStore.fileName(" Week 3/Task 1.pdf "))
        assertEquals("Scan.pdf", PageStore.fileName("  "))
    }
}
