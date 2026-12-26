package com.myscanner.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_ZOOM = 4f
private const val MAX_RENDER_WIDTH = 2200

/** Reads a PDF inside the app: past scans and any PDF on the device. */
@Composable
fun ReaderScreen(viewModel: ScannerViewModel, snackbar: SnackbarHostState) {
    val reading by viewModel.reading.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val pdf = reading
    val pages = remember(pdf) { pdf?.let { runCatching { PdfPages(it.file) }.getOrNull() } }
    DisposableEffect(pages) { onDispose { pages?.close() } }

    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var zoom by rememberSaveable(pdf?.file?.path) { mutableFloatStateOf(1f) }
    val count = pages?.count ?: 0
    // At the very end the last page counts as the current one, even when it is short.
    val current by remember(count) {
        derivedStateOf {
            if (!list.canScrollForward && list.canScrollBackward) count - 1 else list.firstVisibleItemIndex
        }
    }

    ScreenFrame(
        title = pdf?.title ?: "PDF",
        viewModel = viewModel,
        snackbar = snackbar,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(Modifier.fillMaxWidth()) {
                            Tool(painterResource(R.drawable.ic_zoom_out), "Smaller", zoom > 1f) {
                                zoom = (zoom / 1.4f).coerceAtLeast(1f)
                            }
                            Tool(painterResource(R.drawable.ic_zoom_in), "Larger", zoom < MAX_ZOOM) {
                                zoom = (zoom * 1.4f).coerceAtMost(MAX_ZOOM)
                            }
                            Tool(vector(Icons.Filled.Share), "Send", pages != null) { viewModel.sendReading() }
                            Tool(vector(Icons.Filled.Add), "Add to scan", pages != null && busy == null) {
                                viewModel.addReadingToScan()
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = { scope.launch { list.animateScrollToItem(maxOf(0, current - 1)) } },
                                enabled = list.canScrollBackward,
                                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous page")
                            }
                            Text(
                                when {
                                    count == 0 -> ""
                                    // Everything fits on the screen, so there is no page to turn to.
                                    !list.canScrollForward && !list.canScrollBackward -> pageCount(count)
                                    else -> "${current + 1} of $count"
                                },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            OutlinedButton(
                                onClick = { scope.launch { list.animateScrollToItem(minOf(count - 1, current + 1)) } },
                                enabled = list.canScrollForward,
                                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next page")
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (pages == null) {
            if (busy == null) {
                Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("This PDF could not be opened.", style = MaterialTheme.typography.bodyLarge)
                }
            }
            return@ScreenFrame
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .pointerInput(Unit) {
                    // Two fingers zoom. One finger is left alone, so it scrolls as usual.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                zoom = (zoom * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            val pageWidth = minOf(maxWidth, 900.dp) * zoom
            // Sharpness follows the zoom in steps, so pinching does not redraw all the time.
            val sharpness = if (zoom <= 1f) 1f else if (zoom <= 2f) 2f else 3f
            val renderWidth = with(LocalDensity.current) { (minOf(maxWidth, 900.dp) * sharpness).toPx() }
                .roundToInt().coerceAtMost(MAX_RENDER_WIDTH)
            Box(Modifier.fillMaxHeight().horizontalScroll(rememberScrollState())) {
                LazyColumn(
                    state = list,
                    modifier = Modifier.width(pageWidth).fillMaxHeight(),
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(count) { index -> ReaderPage(pages, index, renderWidth) }
                }
            }
        }
    }
}

@Composable
private fun ReaderPage(pages: PdfPages, index: Int, renderWidth: Int) {
    val image by produceState<ImageBitmap?>(null, pages, index, renderWidth) {
        value = withContext(Dispatchers.IO) { pages.render(index, renderWidth) }?.asImageBitmap() ?: value
    }
    val shape = image?.let { it.width.toFloat() / it.height } ?: pages.firstPageShape
    Box(Modifier.fillMaxWidth().aspectRatio(shape).background(Color.White)) {
        image?.let { Image(it, "Page ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}
