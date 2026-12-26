package com.myscanner.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** Keeps page images in the app's private cache and turns them into PDFs. */
class PageStore(private val context: Context) {
    private val pagesDir = File(context.cacheDir, "pages")
    private val shareDir = File(context.cacheDir, "share")

    class SavedPdf(val name: String, val bytes: Long)

    /** Copies an image in as an upright JPEG, shrunk if it is very large. */
    fun importImage(uri: Uri): String {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_EDGE) {
                val scale = MAX_EDGE.toDouble() / longest
                decoder.setTargetSize(
                    max(1, (info.size.width * scale).roundToInt()),
                    max(1, (info.size.height * scale).roundToInt()),
                )
            }
        }

        // JPEG has no transparency, so put the image on white first.
        val flat = Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(decoded, 0f, 0f, null)
        }
        decoded.recycle()

        pagesDir.mkdirs()
        val file = File(pagesDir, "${UUID.randomUUID()}.jpg")
        file.outputStream().use { flat.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        flat.recycle()
        return file.path
    }

    fun delete(path: String) {
        File(path).delete()
    }

    fun deleteAllExcept(keep: Collection<String>) {
        pagesDir.listFiles()?.filter { it.path !in keep }?.forEach { it.delete() }
    }

    fun saveToDownloads(paths: List<String>, name: String): SavedPdf {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName(name))
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create a file in Downloads")
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException("Could not open the new file")
            stream.buffered().use { PdfWriter.write(toPdfPages(paths), it) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }

        // Android may have added "(1)" to the name, so read back what was stored.
        val columns = arrayOf(MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.SIZE)
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return SavedPdf(cursor.getString(0), cursor.getLong(1))
        }
        return SavedPdf(fileName(name), 0)
    }

    fun createShareable(paths: List<String>, name: String): Uri {
        shareDir.deleteRecursively()
        shareDir.mkdirs()
        val file = File(shareDir, fileName(name))
        file.outputStream().buffered().use { PdfWriter.write(toPdfPages(paths), it) }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    private fun toPdfPages(paths: List<String>) = paths.map { path ->
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        PdfPage(bounds.outWidth, bounds.outHeight) { File(path).readBytes() }
    }

    companion object {
        private const val MAX_EDGE = 2400
        private const val JPEG_QUALITY = 88

        fun fileName(name: String): String {
            val clean = name.trim()
                .removeSuffix(".pdf")
                .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                .trim(' ', '.')
                .take(100)
            return "${clean.ifEmpty { "Scan" }}.pdf"
        }
    }
}
