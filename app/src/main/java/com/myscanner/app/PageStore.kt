package com.myscanner.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A problem that can be shown to the user as it is. */
class UserMessageException(message: String) : IOException(message)

/** An open PDF for the reader. Android draws one page at a time, so calls wait for each other. */
class PdfPages(file: File) : AutoCloseable {
    private val pdf = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
    private var closed = false

    val count = pdf.pageCount
    val firstPageShape = if (count == 0) 1f else pdf.openPage(0).use { it.width.toFloat() / it.height }

    @Synchronized
    fun render(index: Int, width: Int): Bitmap? {
        if (closed) return null
        return runCatching {
            pdf.openPage(index).use { page ->
                val height = max(1, (width.toDouble() * page.height / page.width).roundToInt())
                createBitmap(width, height).also {
                    it.eraseColor(Color.WHITE)
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }.getOrNull()
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        pdf.close()
    }
}

/** Keeps the pages of the current scan and writes them as a PDF. */
class PageStore(private val context: Context) {
    private val dir = File(context.filesDir, "pages")
    private val prefs = context.getSharedPreferences("draft", Context.MODE_PRIVATE)
    private val cleaning = Any()
    private val turner = PageTurner()

    /** Remembers the pages, so an unfinished scan is still there after the app is closed. */
    fun saveDraft(paths: List<String>) {
        prefs.edit { putString("pages", paths.joinToString("\n") { File(it).name }) }
    }

    fun loadDraft(): List<String> {
        val pages = prefs.getString("pages", "").orEmpty().lines()
            .filter { it.isNotEmpty() }
            .map { File(dir, it) }
            .filter { it.exists() }
        // A page keeps all its versions: whole or cut out, and every look.
        val keep = pages.map { idOf(it.path) }.toSet()
        dir.listFiles().orEmpty().filter { idOf(it.path) !in keep }.forEach { it.delete() }
        return pages.map { it.path }
    }

    /** Adds a picture, or every page of a PDF, as it is. */
    fun importFile(uri: Uri): List<String> = if (isPdf(uri)) importPdf(uri) else listOf(importImage(uri))

    private fun isPdf(uri: Uri): Boolean = open(uri).use { input ->
        val start = ByteArray(5)
        input.read(start) == 5 && String(start, Charsets.US_ASCII) == "%PDF-"
    }

    private fun open(uri: Uri) =
        context.contentResolver.openInputStream(uri) ?: throw IOException("Could not open the file")

    private fun importImage(uri: Uri): String {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_EDGE) {
                val scale = MAX_EDGE.toDouble() / longest
                decoder.setTargetSize(scaled(info.size.width, scale), scaled(info.size.height, scale))
            }
        }
        // JPEG has no transparency, so put the picture on white first.
        val flat = createBitmap(decoded.width, decoded.height)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(decoded, 0f, 0f, null)
        }
        decoded.recycle()
        return storePage(flat)
    }

    private fun importPdf(uri: Uri): List<String> {
        val copy = File.createTempFile("import", ".pdf", context.cacheDir)
        try {
            open(uri).use { input -> copy.outputStream().use { input.copyTo(it) } }
            return openPdf(copy) { pdf ->
                if (pdf.pageCount > MAX_PDF_PAGES) {
                    throw UserMessageException("This PDF has ${pdf.pageCount} pages. The most you can add is $MAX_PDF_PAGES.")
                }
                (0 until pdf.pageCount).map { storePage(renderPage(pdf, it, MAX_EDGE)) }
            }
        } catch (_: SecurityException) {
            throw UserMessageException("This PDF is locked with a password.")
        } finally {
            copy.delete()
        }
    }

    /** Copies a PDF in, because files from Drive and other apps cannot always be read directly. */
    fun copyForReading(uri: Uri): ReadingPdf {
        if (!isPdf(uri)) throw UserMessageException("This file is not a PDF.")
        val folder = File(context.cacheDir, "reading")
        folder.deleteRecursively()
        folder.mkdirs()
        val title = ScanLibrary.safeName(runCatching { displayName(uri) }.getOrNull() ?: "PDF")
        val file = File(folder, "$title.pdf")
        open(uri).use { input -> file.outputStream().use { input.copyTo(it) } }
        try {
            openPdf(file) { }
        } catch (_: SecurityException) {
            throw UserMessageException("This PDF is locked with a password.")
        }
        return ReadingPdf(file, title)
    }

    /**
     * Adds a photo from our own camera and makes a scan of it: the paper is cut out and straightened, the page becomes
     * white and the writing dark. The whole photo is always kept too. [seen] is where the camera saw the paper last, in
     * case it cannot be found in the photo itself. A photo of something else stays as it is.
     */
    fun importPhoto(photo: File, seen: Corners?): String {
        val whole = ImageDecoder.decodeBitmap(ImageDecoder.createSource(photo)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_EDGE) {
                val scale = MAX_EDGE.toDouble() / longest
                decoder.setTargetSize(scaled(info.size.width, scale), scaled(info.size.height, scale))
            }
        }
        val id = UUID.randomUUID().toString()
        val corners = findPaper(whole) ?: seen
        if (corners == null) {
            val look = bestLook(whole, cutOut = false)
            return withLook(storePage(whole, id), look)
        }
        keepCorners(id, corners)
        val paper = cutTo(whole, corners)
        // The files are written at the same time, because writing them is the slowest part.
        val wholeFile = CompletableFuture.runAsync { storePage(whole, id) }
        val path = storeScan(paper, id)
        wholeFile.join()
        return path
    }

    /** Stores a cut out page together with the look that suits it, and gives the page in that look. */
    private fun storeScan(paper: Bitmap, id: String, look: PageLook = bestLook(paper, cutOut = true)): String {
        val name = id + CUT
        if (look == PageLook.ORIGINAL) return storePage(paper, name)
        // Taken from memory, so the page does not have to be read again.
        val pixels = pixelsOf(paper)
        val width = paper.width
        val height = paper.height
        val plain = CompletableFuture.runAsync { storePage(paper, name) }
        val target = File(dir, "$name.${look.name}.jpg")
        synchronized(cleaning) {
            PageCleaner.clean(pixels, width, height, look)
            storeWhole(Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888), target)
        }
        plain.join()
        return target.path
    }

    private fun bestLook(page: Bitmap, cutOut: Boolean): PageLook {
        val scale = min(1.0, 900.0 / max(page.width, page.height))
        val small = page.scale(scaled(page.width, scale), scaled(page.height, scale))
        val look = PageCleaner.bestLook(pixelsOf(small), small.width, small.height, cutOut)
        if (small !== page) small.recycle()
        return look
    }

    private fun pixelsOf(bitmap: Bitmap) =
        IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }

    /** Adds a page from Google's scanner, which has cut it out already. */
    fun importScan(uri: Uri): String = importImage(uri)

    /** The untouched photo a page was made from. */
    fun wholePhoto(path: String): String = File(dir, "${idOf(path)}.jpg").path

    /** Where the paper is in the whole photo, or a frame to start from when that is not known. */
    fun cornersOf(path: String): Corners {
        val kept = cornersFile(idOf(path))
        if (kept.exists()) Corners.fromText(kept.readText())?.let { return it }
        return preview(File(wholePhoto(path)), 960)?.let { findPaper(it) } ?: Corners.START
    }

    /** Cuts the paper out again at [corners]. It gets a new name, so the page before it can be brought back. */
    fun cutAgain(path: String, corners: Corners): String {
        val photo = File(wholePhoto(path))
        val id = UUID.randomUUID().toString()
        val whole = decode(photo.path)
        val paper = cutTo(whole, corners)
        whole.recycle()
        photo.copyTo(File(dir, "$id.jpg"))
        keepCorners(id, corners)
        return if (isCut(path)) storeScan(paper, id, lookOf(path)) else storeScan(paper, id)
    }

    private fun cornersFile(id: String) = File(dir, "$id.corners")

    private fun keepCorners(id: String, corners: Corners) {
        dir.mkdirs()
        cornersFile(id).writeText(corners.toText())
    }

    private fun findPaper(photo: Bitmap): Corners? {
        val step = max(1, max(photo.width, photo.height) / 480)
        val small = photo.scale(photo.width / step, photo.height / step)
        val light = pixelsOf(small)
        val colour = IntArray(light.size)
        for (at in light.indices) {
            val red = light[at] shr 16 and 255
            val green = light[at] shr 8 and 255
            val blue = light[at] and 255
            light[at] = (red * 77 + green * 150 + blue * 29) shr 8
            colour[at] = (max(red, max(green, blue)) - min(red, min(green, blue))) / 2
        }
        return PaperFinder.find(light, small.width, small.height, colour)
    }

    /** Cuts the paper out and straightens it, as if the photo had been taken from right above. */
    private fun cutTo(photo: Bitmap, corners: Corners): Bitmap {
        val (a, b, c, d) = corners.points.map { Pair(it.x * photo.width, it.y * photo.height) }
        fun length(from: Pair<Float, Float>, to: Pair<Float, Float>) = hypot(to.first - from.first, to.second - from.second)
        var width = max(length(a, b), length(d, c)).coerceAtLeast(16f)
        var height = max(length(a, d), length(b, c)).coerceAtLeast(16f)
        // A slanted photo makes a sheet look shorter. What is nearly A4 becomes exactly A4, so it fills a PDF page.
        val shape = max(width, height) / min(width, height)
        if (shape in 1.33f..1.5f) if (height > width) height = width * A4_SHAPE else width = height * A4_SHAPE
        val move = Matrix()
        move.setPolyToPoly(
            floatArrayOf(a.first, a.second, b.first, b.second, c.first, c.second, d.first, d.second), 0,
            floatArrayOf(0f, 0f, width, 0f, width, height, 0f, height), 0, 4,
        )
        return createBitmap(width.roundToInt(), height.roundToInt()).also {
            Canvas(it).drawBitmap(photo, move, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
    }

    /** The quarter turns that make the text on a page upright. */
    fun turnsNeeded(path: String): Int =
        preview(File(path), 1200)?.let { page -> turner.quarterTurns(page).also { page.recycle() } } ?: 0

    /** Turns a page to the right, in quarters. */
    fun rotate(path: String, quarters: Int = 1): String {
        val id = idOf(path)
        val turnedId = UUID.randomUUID().toString()
        // The whole photo and the cut out paper turn together, so changing between them still works.
        for (part in listOf("", CUT)) {
            val file = File(dir, "$id$part.jpg")
            if (!file.exists()) continue
            val bitmap = decode(file.path)
            val turned = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(90f * quarters) }, true
            )
            bitmap.recycle()
            storePage(turned, turnedId + part)
        }
        val corners = cornersFile(id)
        if (corners.exists()) Corners.fromText(corners.readText())?.let { keepCorners(turnedId, it.turned(quarters)) }
        return withLook(File(dir, "$turnedId${if (isCut(path)) CUT else ""}.jpg").path, lookOf(path))
    }

    /**
     * Gives the same page in another look. The original always stays, so looks can be changed back and forth without
     * losing quality. "id.jpg" is the original and "id.NATURAL.jpg" is one of its looks.
     */
    fun withLook(path: String, look: PageLook): String {
        val original = originalOf(path)
        if (look == PageLook.ORIGINAL) return original.path
        val target = File(dir, "${original.nameWithoutExtension}.${look.name}.jpg")
        // One page at a time, because a large page needs a lot of memory while it is being improved.
        synchronized(cleaning) {
            if (!target.exists()) clean(original, target, look)
        }
        return target.path
    }

    private fun clean(original: File, target: File, look: PageLook) {
        val bitmap = BitmapFactory.decodeFile(original.path, BitmapFactory.Options().apply { inMutable = true })
            ?: throw IOException("A page could not be read")
        val pixels = pixelsOf(bitmap)
        PageCleaner.clean(pixels, bitmap.width, bitmap.height, look)
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        storeWhole(bitmap, target)
    }

    /** Written under another name first, so a half-written page is never used. */
    private fun storeWhole(bitmap: Bitmap, target: File) {
        dir.mkdirs()
        val temp = File(dir, "${UUID.randomUUID()}.part")
        temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        bitmap.recycle()
        if (!temp.renameTo(target)) throw IOException("Could not store the page")
    }

    private fun originalOf(path: String) = File(dir, "${File(path).name.substringBefore('.')}.jpg")

    private fun storePage(bitmap: Bitmap, name: String = UUID.randomUUID().toString()): String {
        dir.mkdirs()
        val file = File(dir, "$name.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        bitmap.recycle()
        return file.path
    }

    fun writePdf(paths: List<String>, small: Boolean, out: OutputStream) {
        PdfWriter.write(paths.map { if (small) smallPage(it) else fullPage(it) }, out)
    }

    private fun fullPage(path: String): PdfPage {
        val (width, height) = size(path)
        return PdfPage(width, height) { File(path).readBytes() }
    }

    private fun smallPage(path: String): PdfPage {
        val (fullWidth, fullHeight) = size(path)
        val scale = minOf(1.0, SMALL_EDGE.toDouble() / max(fullWidth, fullHeight))
        val width = scaled(fullWidth, scale)
        val height = scaled(fullHeight, scale)
        return PdfPage(width, height) {
            val bitmap = decode(path).scale(width, height)
            java.io.ByteArrayOutputStream().also {
                bitmap.compress(Bitmap.CompressFormat.JPEG, SMALL_QUALITY, it)
                bitmap.recycle()
            }.toByteArray()
        }
    }

    private fun size(path: String): Pair<Int, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) throw IOException("A page could not be read")
        return bounds.outWidth to bounds.outHeight
    }

    private fun decode(path: String): Bitmap =
        BitmapFactory.decodeFile(path) ?: throw IOException("A page could not be read")

    /** Copies a PDF into a shared folder such as Download or Documents. Returns the stored name. */
    fun copyToFolder(pdf: File, folder: String): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, pdf.name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("Could not create the file")
        try {
            copyTo(pdf, uri)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return displayName(uri) ?: pdf.name
    }

    fun copyTo(pdf: File, uri: Uri) {
        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Could not write to that place")
        stream.use { out -> pdf.inputStream().use { it.copyTo(out) } }
    }

    fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    fun shareableUri(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    companion object {
        private const val CUT = "-cut"

        /** True when this is the cut out paper of a photo that is also kept whole. */
        fun isCut(path: String): Boolean = File(path).name.substringBefore('.').endsWith(CUT)

        private fun idOf(path: String): String = File(path).name.substringBefore('.').removeSuffix(CUT)

        /** The small picture the looks are made from. Reading it once is enough for all of them. */
        private val smallPages = LruCache<String, Bitmap>(3)

        private fun smallPage(page: File, longestEdge: Int): Bitmap? = synchronized(smallPages) {
            smallPages[page.path] ?: preview(page, longestEdge)?.also { smallPages.put(page.path, it) }
        }

        fun lookOf(path: String): PageLook {
            val name = File(path).name.split('.').getOrNull(1)
            return PageLook.entries.find { it.name == name } ?: PageLook.ORIGINAL
        }

        /** A small picture of the page in another look, made from the original. */
        fun lookPreview(path: String, look: PageLook, longestEdge: Int): Bitmap? {
            val page = File(path)
            val small = smallPage(File(page.parentFile, "${page.name.substringBefore('.')}.jpg"), longestEdge) ?: return null
            if (look == PageLook.ORIGINAL) return small
            val pixels = IntArray(small.width * small.height)
            small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
            PageCleaner.clean(pixels, small.width, small.height, look)
            return Bitmap.createBitmap(pixels, small.width, small.height, Bitmap.Config.ARGB_8888)
        }

        private const val A4_SHAPE = 1.4142f
        private const val MAX_EDGE = 2400
        private const val QUALITY = 90
        private const val SMALL_EDGE = 1500
        private const val SMALL_QUALITY = 55
        private const val MAX_PDF_PAGES = 100

        private fun scaled(length: Int, scale: Double) = max(1, (length * scale).roundToInt())

        private fun <T> openPdf(file: File, block: (PdfRenderer) -> T): T =
            PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use(block)

        private fun renderPage(pdf: PdfRenderer, index: Int, longestEdge: Int): Bitmap =
            pdf.openPage(index).use { page ->
                val scale = longestEdge.toDouble() / max(page.width, page.height)
                createBitmap(scaled(page.width, scale), scaled(page.height, scale)).also {
                    it.eraseColor(Color.WHITE)
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }

        /** A small picture of a page image or of the first page of a PDF. */
        fun preview(file: File, longestEdge: Int): Bitmap? = runCatching {
            if (file.extension == "pdf") {
                openPdf(file) { renderPage(it, 0, longestEdge) }
            } else {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, options)
                var sample = 1
                while (max(options.outWidth, options.outHeight) / (sample * 2) >= longestEdge) sample *= 2
                options.inJustDecodeBounds = false
                options.inSampleSize = sample
                BitmapFactory.decodeFile(file.path, options)
            }
        }.getOrNull()
    }
}
