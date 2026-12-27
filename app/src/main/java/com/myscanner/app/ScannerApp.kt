package com.myscanner.app

import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Things that need another app or an Android screen. */
class ScannerActions(
    val scan: () -> Unit,
    val scanAgain: () -> Unit,
    val addPhotos: () -> Unit,
    val addPdf: () -> Unit,
    val choosePlace: (name: String, small: Boolean) -> Unit,
    val share: (Uri) -> Unit,
    val readPdf: () -> Unit,
    val allowUpdates: () -> Unit,
)

@Composable
fun ScannerApp(viewModel: ScannerViewModel, actions: ScannerActions) {
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("Scan ${LocalDate.now()}") }
    var small by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                // Shown on the side, so a message never holds up sharing.
                is ScannerEvent.Message -> scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        message = event.text,
                        actionLabel = if (event.canUndo) "Undo" else null,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.undoRemove()
                }
                is ScannerEvent.Share -> actions.share(event.pdf)
            }
        }
    }
    // White clock and battery signs where the top of the screen is dark.
    val window = LocalActivity.current?.window
    val view = LocalView.current
    val darkTop = isSystemInDarkTheme() || screen == Screen.HOME || screen == Screen.CAMERA
    LaunchedEffect(window, darkTop) {
        window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !darkTop }
    }
    BackHandler(enabled = screen != Screen.HOME) { viewModel.back() }

    Box(Modifier.fillMaxSize()) {
        DepthBackground()
        // Forward slides in from the right, back from the left. Short, so it never feels slow.
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val side = if (targetState.depth >= initialState.depth) 1 else -1
                (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { side * it / 10 }) togetherWith fadeOut(tween(110))
            },
            label = "screen",
        ) { shown ->
            when (shown) {
                Screen.HOME -> HomeScreen(viewModel, actions, snackbar, onStartNew = {
                    viewModel.startNew()
                    name = "Scan ${LocalDate.now()}"
                })
                Screen.CAMERA -> CameraScreen(viewModel, actions, snackbar)
                Screen.ADDED -> AddedScreen(viewModel, actions, snackbar)
                Screen.CORNERS -> CornersScreen(viewModel, snackbar)
                Screen.PAGES -> PagesScreen(viewModel, actions, snackbar)
                Screen.PAGE -> PageScreen(viewModel, snackbar)
                Screen.SAVE -> SaveScreen(
                    viewModel = viewModel,
                    actions = actions,
                    snackbar = snackbar,
                    name = name,
                    onName = {
                        name = it
                        viewModel.optionsChanged()
                    },
                    small = small,
                    onSmall = {
                        small = it
                        viewModel.optionsChanged()
                    },
                    onFinish = {
                        viewModel.startNew()
                        name = "Scan ${LocalDate.now()}"
                        viewModel.go(Screen.HOME)
                    },
                )
                Screen.PAST -> PastScansScreen(viewModel, snackbar)
                Screen.READ -> ReaderScreen(viewModel, snackbar)
            }
        }
        PleaseWait(busy)
    }
}

/** The frame every screen shares: title, back arrow, progress, messages and bottom buttons. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenFrame(
    title: String,
    viewModel: ScannerViewModel,
    snackbar: SnackbarHostState,
    showTopBar: Boolean = true,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            if (showTopBar) TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = viewModel::back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            content(padding)
        }
    }
}

/** A large "Please wait" over the whole screen. Very short jobs finish before it appears, so it never flashes. */
@Composable
private fun PleaseWait(doing: String?) {
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(doing) {
        if (doing != null && shown == null) delay(400)
        shown = doing
    }
    val text = shown ?: return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))
            // Taps do nothing until the work is done.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge, shadowElevation = 12.dp, modifier = Modifier.padding(32.dp)) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp).padding(horizontal = 32.dp, vertical = 36.dp)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                CircularProgressIndicator(Modifier.size(72.dp), strokeWidth = 7.dp)
                Text("Please wait", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(if (text.endsWith(".")) text else "$text…", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
        }
    }
}

/** A scrolling column that stays a comfortable width on a tablet. */
@Composable
fun CenteredColumn(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

/** Back on the left, the next step on the right, always in the same place. */
@Composable
fun BackAndNext(onBack: () -> Unit, next: String, onNext: () -> Unit, nextEnabled: Boolean = true) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
            Row(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Back")
                }
                Button(onClick = onNext, enabled = nextEnabled, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                    Text(next)
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null)
                }
            }
        }
    }
}

@Composable
fun PictureIcon(@DrawableRes id: Int, modifier: Modifier = Modifier) {
    Icon(painterResource(id), contentDescription = null, modifier = modifier.size(24.dp))
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Pictures already shown stay in memory, up to 48 MB, so going back to a screen is instant. */
private val previews = object : LruCache<String, ImageBitmap>(48 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
}

/** Loads a small picture of a page or PDF without blocking the screen. */
@Composable
fun rememberPreview(file: File, longestEdge: Int): ImageBitmap? {
    val key = remember(file, longestEdge) { "${file.path}:${file.lastModified()}:$longestEdge" }
    return rememberPicture(key) { PageStore.preview(file, longestEdge) }
}

/** The page as it would be in another look. */
@Composable
fun rememberLookPreview(path: String, look: PageLook): ImageBitmap? {
    val page = path.substringAfterLast('/').substringBefore('.')
    return rememberPicture("$page:${look.name}") { PageStore.lookPreview(path, look, 220) }
}

@Composable
private fun rememberPicture(key: String, load: () -> Bitmap?): ImageBitmap? {
    // Remembered per picture, so another page or look never keeps showing the previous one.
    var image by remember(key) { mutableStateOf(previews[key]) }
    LaunchedEffect(key) {
        if (image == null) {
            image = withContext(Dispatchers.IO) { load()?.asImageBitmap() }
                ?.also { previews.put(key, it) }
        }
    }
    return image
}
