package com.myscanner.app

import java.io.File
import java.io.IOException
import java.io.OutputStream

data class PastScan(val file: File, val name: String, val modified: Long, val bytes: Long)

/** The finished PDFs the app keeps for the "Past scans" list. */
class ScanLibrary(private val dir: File) {

    fun list(): List<PastScan> = dir.listFiles().orEmpty()
        .filter { it.extension == "pdf" }
        .map { PastScan(it, it.nameWithoutExtension, it.lastModified(), it.length()) }
        .sortedWith(compareByDescending<PastScan> { it.modified }.thenBy { it.name })

    /** Writes to a temporary file first, so a failure never leaves a broken PDF in the list. */
    fun create(name: String, write: (OutputStream) -> Unit): File {
        dir.mkdirs()
        val temp = File.createTempFile("new", ".part", dir)
        try {
            temp.outputStream().buffered().use(write)
            val target = freeFile(safeName(name))
            if (!temp.renameTo(target)) throw IOException("Could not store the PDF")
            return target
        } finally {
            temp.delete()
        }
    }

    fun delete(scan: PastScan) {
        scan.file.delete()
    }

    private fun freeFile(base: String): File {
        var file = File(dir, "$base.pdf")
        var number = 2
        while (file.exists()) file = File(dir, "$base (${number++}).pdf")
        return file
    }

    companion object {
        fun safeName(name: String): String = name.trim()
            .removeSuffix(".pdf")
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim(' ', '.')
            .take(80)
            .ifEmpty { "Scan" }
    }
}
