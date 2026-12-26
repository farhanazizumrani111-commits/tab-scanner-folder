package com.myscanner.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

/** Shown after every photo: the photo as it was taken, the looks to choose from, and another page or finished. */
@Composable
fun AddedScreen(viewModel: ScannerViewModel, actions: ScannerActions, snackbar: SnackbarHostState) {
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val open by viewModel.openPage.collectAsStateWithLifecycle()
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    val ready = busy == null
    val index = open.coerceIn(0, maxOf(0, pages.lastIndex))
    val path = pages.getOrNull(index)
    val another = if (viewModel.usesOwnCamera) ({ viewModel.openCamera() }) else actions.scan
    val again = if (viewModel.usesOwnCamera) ({ viewModel.openCamera(replaceLast = true) }) else actions.scanAgain

    if (fullScreen && path != null) {
        BackHandler { fullScreen = false }
        Box(Modifier.fillMaxSize().background(Color.Black).clickable { fullScreen = false }) {
            rememberPreview(File(path), 2000)?.let {
                Image(it, "Page ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
            OutlinedButton(
                onClick = { fullScreen = false },
                colors = whiteButton(),
                modifier = Modifier.safeDrawingPadding().padding(12.dp).heightIn(min = 52.dp),
            ) { Text("Close") }
        }
        return
    }

    ScreenFrame(
        title = if (pages.isEmpty()) "Scan paper" else "You have ${pageCount(pages.size)}",
        viewModel = viewModel,
        snackbar = snackbar,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (path != null) {
                            LookPicker(path, ready) { viewModel.setLook(listOf(path), it) }
                            if (pages.any { PageStore.lookOf(it) != PageStore.lookOf(path) }) {
                                TextButton(
                                    onClick = { viewModel.setLook(pages, PageStore.lookOf(path)) },
                                    enabled = ready,
                                    modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 44.dp),
                                ) { Text("Use this look on all pages") }
                            }
                        }
                        DepthButton(
                            text = if (pages.isEmpty()) "Take a photo" else "Add another page",
                            icon = R.drawable.ic_add_page,
                            onClick = another,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            enabled = ready,
                        )
                        if (path != null) {
                            Button(
                                onClick = { viewModel.go(Screen.SAVE) },
                                enabled = ready,
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 60.dp),
                            ) {
                                Icon(Icons.Filled.CheckCircle, null, Modifier.size(28.dp))
                                Spacer(Modifier.width(12.dp))
                                Text("I'm finished", style = MaterialTheme.typography.titleLarge)
                            }
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                                val part = Modifier.weight(1f).heightIn(min = 48.dp)
                                if (index == pages.lastIndex) TextButton(again, part, enabled = ready, contentPadding = PaddingValues(2.dp)) { SmallLabel("Retake") }
                                if (viewModel.usesOwnCamera) {
                                    TextButton({ viewModel.changeCut(path) }, part, enabled = ready, contentPadding = PaddingValues(2.dp)) {
                                        SmallLabel(if (PageStore.isCut(path)) "Whole photo" else "Cut out")
                                    }
                                }
                                TextButton({ viewModel.rotatePage(path) }, part, enabled = ready, contentPadding = PaddingValues(2.dp)) { SmallLabel("Turn") }
                                TextButton({ viewModel.removePage(index) }, part, enabled = ready, contentPadding = PaddingValues(2.dp)) { SmallLabel("Remove") }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (path == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                PaperScene(Modifier.size(260.dp, 220.dp))
            }
            return@ScreenFrame
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (pages.size > 1) {
                    FilledTonalIconButton({ viewModel.selectPage(index - 1) }, Modifier.size(52.dp), enabled = index > 0) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous page")
                    }
                }
                Text(
                    if (pages.size > 1) "Page ${index + 1} of ${pages.size}" else "Your photo. Tap it to see it large",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (pages.size > 1) {
                    FilledTonalIconButton(
                        { viewModel.selectPage(index + 1) }, Modifier.size(52.dp), enabled = index < pages.lastIndex,
                    ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next page") }
                }
            }
            Spacer(Modifier.size(8.dp))
            Box(
                Modifier.weight(1f).fillMaxWidth().clickable(onClickLabel = "See it large") { fullScreen = true },
                contentAlignment = Alignment.Center,
            ) {
                rememberPreview(File(path), 1200)?.let {
                    Image(it, "Page ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
        }
    }
}

@Composable
private fun SmallLabel(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
