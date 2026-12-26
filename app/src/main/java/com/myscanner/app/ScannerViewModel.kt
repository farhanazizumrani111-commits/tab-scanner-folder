package com.myscanner.app

import android.app.Application
import android.net.Uri
import android.os.Environment
import android.text.format.Formatter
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
enum class Screen(val depth: Int) { HOME(0), PAGES(1), PAGE(2), SAVE(2), PAST(1), READ(2) }

enum class Folder(val title: String, val path: String) {
    DOWNLOADS("Downloads", Environment.DIRECTORY_DOWNLOADS),
    DOCUMENTS("Documents", Environment.DIRECTORY_DOCUMENTS),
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

    fun go(screen: Screen) {
        state["screen"] = screen.name
        _screen.value = screen
    }

    fun back() = go(
        when (screen.value) {
            Screen.PAGE, Screen.SAVE -> Screen.PAGES
            Screen.READ -> if (state.get<Boolean>("readingPastScan") == true) Screen.PAST else Screen.HOME
            else -> Screen.HOME
        }
    )

    fun showPage(index: Int) {
        state["page"] = index.coerceIn(0, maxOf(0, _pages.value.lastIndex))
        go(Screen.PAGE)
    }

    // Working on pages

    fun addFiles(uris: List<Uri>, look: PageLook = PageLook.ORIGINAL) {
        if (uris.isEmpty()) return
        runTask("Adding pages", "Could not add the pages") {
            var failed = 0
            var problem: String? = null
            // Three at a time is clearly faster and still light on memory. The order stays the same.
            for (group in uris.chunked(3)) {
                val results = coroutineScope {
                    group.map { uri -> async(Dispatchers.IO) { runCatching { store.importFile(uri, look) } } }.awaitAll()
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
        setPages(_pages.value.map { if (it == path) turned else it })
    }

    /** Changes how one page looks, or all of them. */
    fun setLook(paths: List<String>, look: PageLook) = runTask("Improving the page", "Could not change the page") {
        for (path in paths) {
            val changed = withContext(Dispatchers.IO) { store.withLook(path, look) }
            if (changed != path) setPages(_pages.value.map { if (it == path) changed else it })
        }
    }

    /** The image file stays until the app next starts, so this can be undone. */
    fun removePage(index: Int) {
        val path = _pages.value.getOrNull(index) ?: return
        lastRemoved = index to path
        setPages(_pages.value - path)
        if (_pages.value.isEmpty()) go(Screen.PAGES)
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
        runTask("Saving", "Could not save the PDF") {
            val pdf = createPdf(name, small)
            val stored = withContext(Dispatchers.IO) { store.copyToFolder(pdf, folder.path) }
            _savedPdf.value = SavedPdf(stored, folder.title, sizeOf(pdf))
        }

    fun saveToPlace(place: Uri, name: String, small: Boolean) =
        runTask("Saving", "Could not save the PDF") {
            val pdf = createPdf(name, small)
            val stored = withContext(Dispatchers.IO) {
                store.copyTo(pdf, place)
                runCatching { store.displayName(place) }.getOrNull() ?: pdf.name
            }
            _savedPdf.value = SavedPdf(stored, "the place you chose", sizeOf(pdf))
        }

    fun send(name: String, small: Boolean) = runTask("Preparing", "Could not create the PDF") {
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

    fun openScan(scan: PastScan) = read(ReadingPdf(scan.file, scan.name), pastScan = true)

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
        read(pdf, pastScan = false)
    }

    private fun read(pdf: ReadingPdf, pastScan: Boolean) {
        state["readingFile"] = pdf.file.path
        state["readingTitle"] = pdf.title
        state["readingPastScan"] = pastScan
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

    fun showMessage(text: String) {
        _events.trySend(ScannerEvent.Message(text))
    }

    private suspend fun say(text: String) = _events.send(ScannerEvent.Message(text))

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
