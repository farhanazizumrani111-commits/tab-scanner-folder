package com.myscanner.app

import android.app.Application
import android.net.Uri
import android.text.format.Formatter
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface ScannerEvent {
    data class Message(val text: String) : ScannerEvent
    data class Share(val pdf: Uri) : ScannerEvent
}

class ScannerViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val store = PageStore(app)
    private val work = Mutex()

    val pages: StateFlow<ArrayList<String>> = saved.getStateFlow(KEY_PAGES, arrayListOf())

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    private val _events = Channel<ScannerEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        val keep = pages.value.toList()
        runTask("Could not tidy up old pages") { withContext(Dispatchers.IO) { store.deleteAllExcept(keep) } }
    }

    fun addImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runTask("Could not add the images") {
            var failed = 0
            for (uri in uris) {
                val path = withContext(Dispatchers.IO) { runCatching { store.importImage(uri) }.getOrNull() }
                if (path == null) failed++ else setPages(pages.value + path)
            }
            if (failed > 0) say("$failed image(s) could not be opened")
        }
    }

    fun move(path: String, by: Int) {
        val list = pages.value.toMutableList()
        val from = list.indexOf(path)
        val to = from + by
        if (from < 0 || to !in list.indices) return
        list.add(to, list.removeAt(from))
        setPages(list)
    }

    fun remove(path: String) {
        setPages(pages.value - path)
        viewModelScope.launch(Dispatchers.IO) { store.delete(path) }
    }

    fun clear() {
        val old = pages.value.toList()
        setPages(emptyList())
        viewModelScope.launch(Dispatchers.IO) { old.forEach(store::delete) }
    }

    fun save(name: String) = runTask("Could not save the PDF") {
        val pdf = withContext(Dispatchers.IO) { store.saveToDownloads(pages.value.toList(), name) }
        val size = Formatter.formatShortFileSize(getApplication(), pdf.bytes)
        say("Saved to Downloads: ${pdf.name} ($size)")
    }

    fun share(name: String) = runTask("Could not create the PDF") {
        val uri = withContext(Dispatchers.IO) { store.createShareable(pages.value.toList(), name) }
        _events.send(ScannerEvent.Share(uri))
    }

    fun showMessage(text: String) {
        viewModelScope.launch { say(text) }
    }

    private suspend fun say(text: String) = _events.send(ScannerEvent.Message(text))

    private fun setPages(list: List<String>) {
        saved[KEY_PAGES] = ArrayList(list)
    }

    /** Runs one job at a time, so a save never sees a half-finished import. */
    private fun runTask(failure: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            work.withLock {
                _busy.value = true
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    say("$failure: ${e.message ?: e.javaClass.simpleName}")
                } finally {
                    _busy.value = false
                }
            }
        }
    }

    private companion object {
        const val KEY_PAGES = "pages"
    }
}
