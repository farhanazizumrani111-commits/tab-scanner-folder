package com.myscanner.app

import android.app.Application
import android.net.Uri
import android.os.Environment
import android.text.format.Formatter
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** [depth] says how far a screen is from the front page. */
enum class Screen(val depth: Int) { HOME(0), ADDED(1), PAGES(1), PAGE(2), SAVE(2), PAST(1), READ(2), CAMERA(1), CORNERS(2) }

enum class Folder(val title: String, val path: String) {
    DOWNLOADS("Downloads", Environment.DIRECTORY_DOWNLOADS),
    DOCUMENTS("Documents", Environment.DIRECTORY_DOCUMENTS),
}

/** Going to a screen that is already behind us drops everything after it, so Back never goes round in circles. */
fun trailAfter(trail: List<Screen>, from: Screen, to: Screen): List<Screen> = when {
    to == from -> trail
    to == Screen.HOME -> emptyList()
    to in trail -> trail.take(trail.indexOf(to))
    // The camera is only passed through. Back should not open it again.
    from == Screen.CAMERA -> trail
    else -> trail + from
}

data class ReadingPdf(val file: File, val title: String)

data class SavedPdf(val name: String, val place: String, val size: String)

sealed interface ScannerEvent {
    data class Message(val text: String, val canUndo: Boolean = false) : ScannerEvent
    data class Share(val pdf: Uri) : ScannerEvent
}

class ScannerViewModel(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val store = PageStore(app)
    private val library = ScanLibrary(File(app.filesDir, "scans"))
    private val updater = Updater(app)
    private val work = Mutex()

    val currentVersion get() = updater.currentVersion

    // Kept as text, because Android may hand it back to a newer version of the app after an update.
    private val _screen = MutableStateFlow(Screen.entries.find { it.name == state.get<String>("screen") } ?: Screen.HOME)
    val screen = _screen.asStateFlow()
    val openPage: StateFlow<Int> = state.getStateFlow("page", 0)

    private val _reading = MutableStateFlow(
        state.get<String>("readingFile")?.let { ReadingPdf(File(it), state["readingTitle"] ?: "PDF") }
    )
    val reading = _reading.asStateFlow()

    private val _pages = MutableStateFlow<List<String>>(emptyList())
    val pages = _pages.asStateFlow()

    private val _pastScans = MutableStateFlow<List<PastScan>>(emptyList())
    val pastScans = _pastScans.asStateFlow()

    /** Set after a save, until the pages or the options change. */
    private val _savedPdf = MutableStateFlow<SavedPdf?>(null)
    val savedPdf = _savedPdf.asStateFlow()

    private val _busy = MutableStateFlow<String?>(null)
    val busy = _busy.asStateFlow()

    private val _newVersion = MutableStateFlow<Long?>(null)
    val newVersion = _newVersion.asStateFlow()

    /** True when Android lets this app install its own updates without asking each time. */
    private val _updatesAlone = MutableStateFlow(updater.canUpdateAlone())
    val updatesAlone = _updatesAlone.asStateFlow()
    val canEverUpdateAlone get() = updater.canEverUpdateAlone

    private val updateLock = Mutex()
    private var readyUpdate: Int? = null

    private val _events = Channel<ScannerEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private data class PdfRequest(val pages: List<String>, val name: String, val small: Boolean)

    private var lastPdf: Pair<PdfRequest, File>? = null
    private var lastRemoved: Pair<Int, String>? = null

    init {
        runTask(null, "Could not open your last scan") {
            _pages.value = withContext(Dispatchers.IO) { store.loadDraft() }
            refreshPastScans()
        }
        viewModelScope.launch { UpdateMessages.flow.collect { say(it) } }
        if (updater.wasJustUpdated()) showMessage("The app was updated.")
        lookForUpdateQuietly()
    }

    // Moving between screens

    /** The screens behind the current one, so Back always returns to where the user came from. */
    private var trail: List<Screen> =
        state.get<ArrayList<String>>("trail").orEmpty().mapNotNull { name -> Screen.entries.find { it.name == name } }

    fun go(screen: Screen) {
        trail = trailAfter(trail, _screen.value, screen)
        show(screen)
    }

    private fun show(screen: Screen) {
        state["trail"] = ArrayList(trail.map { it.name })
        state["screen"] = screen.name
        _screen.value = screen
    }

    fun back() {
        val last = trail.lastOrNull() ?: Screen.HOME
        trail = trail.dropLast(1)
        show(last)
    }

    fun showPage(index: Int) {
        selectPage(index)
        go(Screen.PAGE)
    }

    fun selectPage(index: Int) {
        state["page"] = index.coerceIn(0, maxOf(0, _pages.value.lastIndex))
    }

    // Working on pages

    /** A page from the camera. With [replaceLast] it takes the place of the page before it. */
    fun addScan(uris: List<Uri>, replaceLast: Boolean) {
        if (uris.isEmpty()) return
        runTask("Getting your photo ready", "Could not add the page") {
            val added = withContext(Dispatchers.IO) { uris.map { store.importScan(it) } }
            state["ownCamera"] = false
            showAdded(added, replaceLast)
            added.forEach(::turnUprightLater)
        }
    }

    /** True when the last page came from our own camera, so "Add another page" opens that one again. */
    val usesOwnCamera: Boolean get() = state["ownCamera"] ?: true

    fun openCamera(replaceLast: Boolean = false) {
        state["ownCamera"] = true
        state["retake"] = replaceLast
        go(Screen.CAMERA)
        warmUp()
    }

    private var warm = false

    /** Android runs code slowly the first few times. Doing that on a made-up page makes the first real scan quick. */
    private fun warmUp() {
        if (warm) return
        warm = true
        viewModelScope.launch(Dispatchers.Default) {
            val width = 480
            val height = 640
            val light = IntArray(width * height) { if (it % width in 90..390 && it / width in 100..540) 220 else 90 }
            val colour = IntArray(light.size)
            repeat(8) {
                PaperFinder.find(light, width, height, colour, null, if (it % 2 == 0) PaperFinder.QUICK else PaperFinder.FINE)
            }
            val page = IntArray(light.size) { if (it / width % 20 < 3) 0xFF606060.toInt() else 0xFFD8D8D8.toInt() }
            repeat(2) { PageCleaner.clean(page.copyOf(), width, height, PageLook.DARK_TEXT) }
        }
    }

    /** Automatic takes the photo by itself, in Manual a person does. Both make the same scan. The choice is remembered. */
    private val choices = app.getSharedPreferences("camera", Application.MODE_PRIVATE)
    private val _automatic = MutableStateFlow(choices.getBoolean("automatic", false))
    val automatic = _automatic.asStateFlow()

    /** Where Automatic saw the page it took last, so it does not take that page twice. */
    var lastTaken: Corners? = null
        private set

    fun setAutomatic(on: Boolean) {
        _automatic.value = on
        choices.edit { putBoolean("automatic", on) }
    }

    /** A photo from our own camera. It becomes a clean scan by itself, and the photo is kept as well. */
    fun addPhoto(photo: File, seen: Corners?) =
        runTask("Making your scan", "The photo could not be added. Please take it again") {
            try {
                val path = withContext(Dispatchers.IO) { store.importPhoto(photo, seen) }
                lastTaken = seen
                showAdded(listOf(path), replaceLast = state["retake"] ?: false)
                turnUprightLater(path)
            } finally {
                photo.delete()
            }
        }

    /** Reading the text takes a moment, so the photo is shown first and turns by itself if it lies sideways. */
    private fun turnUprightLater(path: String) {
        viewModelScope.launch {
            val turned = withContext(Dispatchers.IO) {
                runCatching { store.turnsNeeded(path).takeIf { it > 0 }?.let { store.rotate(path, it) } }.getOrNull()
            } ?: return@launch
            // Only when the page was not changed or removed meanwhile.
            if (path in _pages.value) replacePage(path, turned)
        }
    }

    /** The untouched photo behind a page, and where the paper is in it. */
    fun wholePhoto(path: String): File = File(store.wholePhoto(path))

    suspend fun cornersOf(path: String): Corners = withContext(Dispatchers.IO) { store.cornersOf(path) }

    /** Cuts a page out again where the user put the corners. */
    fun setCorners(path: String, corners: Corners) = runTask("Making your scan", "Could not cut out the paper") {
        val cut = withContext(Dispatchers.IO) { store.cutAgain(path, corners) }
        replacePage(path, cut)
        if (screen.value == Screen.CORNERS) back()
    }

    fun useWholePhoto(path: String) {
        replacePage(path, store.wholePhoto(path))
        back()
    }

    private fun replacePage(old: String, new: String) = setPages(_pages.value.map { if (it == old) new else it })

    private fun showAdded(added: List<String>, replaceLast: Boolean) {
        val before = if (replaceLast) _pages.value.dropLast(1) else _pages.value
        setPages(before + added)
        state["retake"] = false
        selectPage(_pages.value.lastIndex)
        go(Screen.ADDED)
    }

    fun addFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runTask(if (uris.size == 1) "Adding your file" else "Adding your ${uris.size} files", "Could not add the pages") {
            var failed = 0
            var problem: String? = null
            // Three at a time is clearly faster and still light on memory. The order stays the same.
            for (group in uris.chunked(3)) {
                val results = coroutineScope {
                    group.map { uri -> async(Dispatchers.IO) { runCatching { store.importFile(uri) } } }.awaitAll()
                }
                for (result in results) {
                    result.onSuccess {
                        setPages(_pages.value + it)
                        go(Screen.PAGES)
                    }.onFailure {
                        if (it is UserMessageException) problem = it.message else failed++
                    }
                }
            }
            when {
                problem != null -> say(problem)
                failed == 1 -> say("One file could not be opened.")
                failed > 1 -> say("$failed files could not be opened.")
            }
        }
    }

    fun movePage(index: Int, by: Int) {
        val list = _pages.value.toMutableList()
        val to = index + by
        if (index !in list.indices || to !in list.indices) return
        list.add(to, list.removeAt(index))
        setPages(list)
        state["page"] = to
    }

    fun rotatePage(path: String) = runTask("Turning the page", "Could not turn the page") {
        val turned = withContext(Dispatchers.IO) { store.rotate(path) }
        replacePage(path, turned)
    }

    /** Changes how one page looks, or all of them. */
    fun setLook(paths: List<String>, look: PageLook) = runTask("Changing how it looks", "Could not change the page") {
        for (path in paths) {
            val changed = withContext(Dispatchers.IO) { store.withLook(path, look) }
            if (changed != path) replacePage(path, changed)
        }
    }

    /** The image file stays until the app next starts, so this can be undone. */
    fun removePage(index: Int) {
        val path = _pages.value.getOrNull(index) ?: return
        lastRemoved = index to path
        setPages(_pages.value - path)
        if (_pages.value.isEmpty() && screen.value == Screen.PAGE) back()
        state["page"] = index.coerceAtMost(maxOf(0, _pages.value.lastIndex))
        _events.trySend(ScannerEvent.Message("Page removed", canUndo = true))
    }

    fun undoRemove() {
        val (index, path) = lastRemoved ?: return
        lastRemoved = null
        setPages(_pages.value.toMutableList().apply { add(index.coerceAtMost(size), path) })
    }

    fun startNew() {
        lastRemoved = null
        setPages(emptyList())
    }

    private fun setPages(list: List<String>) {
        _pages.value = list
        _savedPdf.value = null
        store.saveDraft(list)
    }

    // Saving and sending

    fun optionsChanged() {
        _savedPdf.value = null
    }

    fun saveToFolder(folder: Folder, name: String, small: Boolean) =
        runTask("Saving your PDF", "Could not save the PDF") {
            val pdf = createPdf(name, small)
            val stored = withContext(Dispatchers.IO) { store.copyToFolder(pdf, folder.path) }
            _savedPdf.value = SavedPdf(stored, folder.title, sizeOf(pdf))
        }

    fun saveToPlace(place: Uri, name: String, small: Boolean) =
        runTask("Saving your PDF", "Could not save the PDF") {
            val pdf = createPdf(name, small)
            val stored = withContext(Dispatchers.IO) {
                store.copyTo(pdf, place)
                runCatching { store.displayName(place) }.getOrNull() ?: pdf.name
            }
            _savedPdf.value = SavedPdf(stored, "the place you chose", sizeOf(pdf))
        }

    fun send(name: String, small: Boolean) = runTask("Making your PDF", "Could not create the PDF") {
        _events.send(ScannerEvent.Share(store.shareableUri(createPdf(name, small))))
    }

    /** Creates the PDF once, so saving and then sending gives one entry in Past scans. */
    private suspend fun createPdf(name: String, small: Boolean): File {
        val request = PdfRequest(_pages.value, name, small)
        lastPdf?.let { (made, file) -> if (made == request && file.exists()) return file }
        val file = withContext(Dispatchers.IO) {
            library.create(name) { store.writePdf(request.pages, small, it) }
        }
        lastPdf = request to file
        refreshPastScans()
        return file
    }

    private fun sizeOf(file: File) = Formatter.formatShortFileSize(getApplication(), file.length())

    // Past scans

    fun openScan(scan: PastScan) = read(ReadingPdf(scan.file, scan.name))

    fun sendScan(scan: PastScan) {
        _events.trySend(ScannerEvent.Share(store.shareableUri(scan.file)))
    }

    fun deleteScan(scan: PastScan) = runTask("Deleting", "Could not delete the PDF") {
        withContext(Dispatchers.IO) { library.delete(scan) }
        refreshPastScans()
    }

    // Reading

    /** Opens any PDF from the device or from another app in the reader. */
    fun readFile(uri: Uri) = runTask("Opening the PDF", "Could not open the PDF") {
        val pdf = withContext(Dispatchers.IO) { store.copyForReading(uri) }
        read(pdf)
    }

    private fun read(pdf: ReadingPdf) {
        state["readingFile"] = pdf.file.path
        state["readingTitle"] = pdf.title
        _reading.value = pdf
        go(Screen.READ)
    }

    fun sendReading() {
        val pdf = _reading.value ?: return
        _events.trySend(ScannerEvent.Share(store.shareableUri(pdf.file)))
    }

    fun addReadingToScan() {
        val pdf = _reading.value ?: return
        addFiles(listOf(store.shareableUri(pdf.file)))
    }

    private suspend fun refreshPastScans() {
        _pastScans.value = withContext(Dispatchers.IO) { library.list() }
    }

    // Updates

    /** Finds a new version and, where allowed, gets it ready. Being offline is fine, so problems stay silent. */
    private fun lookForUpdateQuietly() {
        viewModelScope.launch {
            try {
                val newest = withContext(Dispatchers.IO) { updater.newestVersion() }
                if (newest <= updater.currentVersion) return@launch
                _newVersion.value = newest
                if (updater.canUpdateAlone() && updater.onFreeNetwork()) {
                    updateLock.withLock {
                        if (readyUpdate == null) readyUpdate = withContext(Dispatchers.IO) { updater.prepare() }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** Called when the screen is shown again, because the permission may have changed in Settings. */
    fun refreshUpdatePermission() {
        val allowed = updater.canUpdateAlone()
        if (allowed && !_updatesAlone.value && _newVersion.value != null) lookForUpdateQuietly()
        _updatesAlone.value = allowed
    }

    /** Installs a prepared update once the user has left the app and no unsaved pages are open. */
    fun appHidden() {
        val session = readyUpdate ?: return
        val nothingUnsaved = _pages.value.isEmpty() || _savedPdf.value != null
        if (_busy.value != null || !nothingUnsaved || !updater.canUpdateAlone()) return
        readyUpdate = null
        runCatching { updater.commit(session) }
    }

    fun checkForUpdate() = runTask("Checking for updates", "Could not check for updates") {
        val newest = withContext(Dispatchers.IO) { updater.newestVersion() }
        if (newest > updater.currentVersion) _newVersion.value = newest else say("You have the newest version.")
    }

    fun installUpdate() = runTask("Downloading the update", "Could not download the update") {
        val session = updateLock.withLock {
            readyUpdate ?: withContext(Dispatchers.IO) { updater.prepare() }
        }
        readyUpdate = null
        withContext(Dispatchers.IO) { updater.commit(session) }
    }

    /** Shows "Please wait" from the tap until the camera is on screen. */
    fun waitForCamera(waiting: Boolean) {
        if (waiting) _busy.value = OPENING_CAMERA else if (_busy.value == OPENING_CAMERA) _busy.value = null
    }

    fun showMessage(text: String) {
        _events.trySend(ScannerEvent.Message(text))
    }

    private suspend fun say(text: String) = _events.send(ScannerEvent.Message(text))

    private companion object {
        const val OPENING_CAMERA = "Opening the camera. The first time can take a minute."
    }

    /** Runs one job at a time, so a save never sees a half-finished import. Shows [doing] while it works. */
    private fun runTask(doing: String?, failure: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            work.withLock {
                _busy.value = doing
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: UserMessageException) {
                    say(e.message.orEmpty())
                } catch (_: java.net.UnknownHostException) {
                    say("$failure. Check your internet connection.")
                } catch (e: Exception) {
                    say("$failure. ${e.message.orEmpty()}")
                } finally {
                    _busy.value = null
                }
            }
        }
    }
}
