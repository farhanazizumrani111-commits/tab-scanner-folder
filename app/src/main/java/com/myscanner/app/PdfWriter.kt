package com.myscanner.app

import java.io.OutputStream
import java.util.Locale

/** One JPEG image that becomes one PDF page. */
class PdfPage(val width: Int, val height: Int, val readJpeg: () -> ByteArray)

/**
 * Writes a PDF that embeds the JPEG files as they are. Android's own PdfDocument stores
 * photos uncompressed-style, which makes files too big for typical Moodle upload limits.
 */
object PdfWriter {
    private const val A4_SHORT = 595.0
    private const val A4_LONG = 842.0

    fun write(pages: List<PdfPage>, output: OutputStream) {
        require(pages.isNotEmpty()) { "A PDF needs at least one page" }

        val out = CountingWriter(output)
        val objectCount = 2 + pages.size * 3
        val offsets = LongArray(objectCount + 1)

        fun beginObject(id: Int) {
            offsets[id] = out.position
            out.text("$id 0 obj\n")
        }

        out.text("%PDF-1.4\n")
        out.bytes(byteArrayOf('%'.code.toByte(), -30, -29, -49, -45, '\n'.code.toByte()))

        beginObject(1)
        out.text("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        beginObject(2)
        val kids = pages.indices.joinToString(" ") { "${3 + it * 3} 0 R" }
        out.text("<< /Type /Pages /Count ${pages.size} /Kids [$kids] >>\nendobj\n")

        pages.forEachIndexed { index, page ->
            val pageId = 3 + index * 3
            val contentId = pageId + 1
            val imageId = pageId + 2

            // The page is A4, turned to match the image.
            val landscape = page.width > page.height
            val pageWidth = if (landscape) A4_LONG else A4_SHORT
            val pageHeight = if (landscape) A4_SHORT else A4_LONG
            val scale = minOf(pageWidth / page.width, pageHeight / page.height)
            val drawWidth = page.width * scale
            val drawHeight = page.height * scale
            val x = (pageWidth - drawWidth) / 2
            val y = (pageHeight - drawHeight) / 2

            beginObject(pageId)
            out.text(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${num(pageWidth)} ${num(pageHeight)}] " +
                    "/Resources << /XObject << /Im0 $imageId 0 R >> >> /Contents $contentId 0 R >>\nendobj\n"
            )

            val content = "q\n${num(drawWidth)} 0 0 ${num(drawHeight)} ${num(x)} ${num(y)} cm\n/Im0 Do\nQ\n"
            beginObject(contentId)
            out.text("<< /Length ${content.length} >>\nstream\n${content}endstream\nendobj\n")

            val jpeg = page.readJpeg()
            beginObject(imageId)
            out.text(
                "<< /Type /XObject /Subtype /Image /Width ${page.width} /Height ${page.height} " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n"
            )
            out.bytes(jpeg)
            out.text("\nendstream\nendobj\n")
        }

        val xref = out.position
        out.text("xref\n0 ${objectCount + 1}\n0000000000 65535 f \n")
        for (id in 1..objectCount) {
            out.text(String.format(Locale.US, "%010d 00000 n \n", offsets[id]))
        }
        out.text("trailer\n<< /Size ${objectCount + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        output.flush()
    }

    private fun num(value: Double) = String.format(Locale.US, "%.2f", value)

    private class CountingWriter(private val output: OutputStream) {
        var position = 0L
            private set

        fun text(value: String) = bytes(value.toByteArray(Charsets.US_ASCII))

        fun bytes(value: ByteArray) {
            output.write(value)
            position += value.size
        }
    }
}
