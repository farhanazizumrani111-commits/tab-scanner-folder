package com.myscanner.app

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

@Composable
fun PagesScreen(viewModel: ScannerViewModel, actions: ScannerActions, snackbar: SnackbarHostState) {
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()

    ScreenFrame(
        title = if (pages.isEmpty()) "Pages" else pageCount(pages.size),
        viewModel = viewModel,
        snackbar = snackbar,
        bottomBar = {
            BackAndNext(
                onBack = viewModel::back,
                next = "Next",
                onNext = { viewModel.go(Screen.SAVE) },
                nextEnabled = pages.isNotEmpty() && busy == null,
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (pages.isEmpty()) "No pages yet. Start here." else "Tap a page to change it.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    DepthButton(
                        text = if (pages.isEmpty()) "Take a photo" else "Add another page",
                        icon = R.drawable.ic_add_page,
                        onClick = if (viewModel.usesOwnCamera) ({ viewModel.openCamera() }) else actions.scan,
                        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                        enabled = busy == null,
                    )
                    Row(
                        modifier = Modifier.widthIn(max = 640.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AddButton(R.drawable.ic_image, "Add photos", busy == null, actions.addPhotos)
                        AddButton(R.drawable.ic_document, "Add a PDF", busy == null, actions.addPdf)
                    }
                }
            }
            if (pages.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { PaperScene(Modifier.fillMaxWidth().height(240.dp)) }
            }
            itemsIndexed(pages, key = { _, path -> path }) { index, path ->
                PageCard(path, index + 1, Modifier.animateItem()) { viewModel.showPage(index) }
            }
        }
    }
}

@Composable
private fun RowScope.AddButton(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp),
        modifier = Modifier.weight(1f).heightIn(min = 68.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PictureIcon(icon)
            Text(label, maxLines = 1)
        }
    }
}

@Composable
private fun PageCard(path: String, number: Int, modifier: Modifier, onClick: () -> Unit) {
    val image = rememberPreview(File(path), 500)
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = modifier,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.78f).background(Color.White), contentAlignment = Alignment.Center) {
            if (image != null) {
                Image(image, "Page $number", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        Text(
            "Page $number",
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(10.dp),
        )
    }
}

/** One page, large, with Previous and Next and the tools to change it. */
@Composable
fun PageScreen(viewModel: ScannerViewModel, snackbar: SnackbarHostState) {
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val open by viewModel.openPage.collectAsStateWithLifecycle()
    val index = open.coerceIn(0, maxOf(0, pages.lastIndex))
    val path = pages.getOrNull(index)
    val ready = busy == null && path != null

    ScreenFrame(
        title = "Page ${index + 1} of ${pages.size}",
        viewModel = viewModel,
        snackbar = snackbar,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        path?.let { LookPicker(it, ready) { look -> viewModel.setLook(listOf(it), look) } }
                        if (pages.size > 1) {
                            TextButton(
                                onClick = { path?.let { viewModel.setLook(pages, PageStore.lookOf(it)) } },
                                enabled = ready && pages.any { PageStore.lookOf(it) != PageStore.lookOf(path) },
                                modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
                            ) { Text("Use this look on all pages") }
                        }
                        Row(Modifier.fillMaxWidth()) {
                            Tool(painterResource(R.drawable.ic_rotate), "Turn", ready) {
                                path?.let(viewModel::rotatePage)
                            }
                            Tool(painterResource(R.drawable.ic_edges), "Edges", ready) { viewModel.go(Screen.CORNERS) }
                            // With one page there is nothing to move or turn to, so those buttons stay away.
                            if (pages.size > 1) {
                                Tool(vector(Icons.AutoMirrored.Filled.ArrowBack), "Earlier", ready && index > 0) {
                                    viewModel.movePage(index, -1)
                                }
                                Tool(vector(Icons.AutoMirrored.Filled.ArrowForward), "Later", ready && index < pages.lastIndex) {
                                    viewModel.movePage(index, 1)
                                }
                            }
                            Tool(vector(Icons.Filled.Delete), "Remove", ready) { viewModel.removePage(index) }
                        }
                        if (pages.size > 1) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.showPage(index - 1) },
                                enabled = index > 0,
                                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null)
                                Text("Previous")
                            }
                            OutlinedButton(
                                onClick = { viewModel.showPage(index + 1) },
                                enabled = index < pages.lastIndex,
                                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                            ) {
                                Text("Next")
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(16.dp), contentAlignment = Alignment.Center) {
            if (path != null) {
                rememberPreview(File(path), 1200)?.let {
                    Image(it, "Page ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
        }
    }
}

/** Every look as a small picture of this very page, so nobody has to guess what a name means. */
@Composable
fun LookPicker(path: String, enabled: Boolean, onPick: (PageLook) -> Unit) {
    val current = PageStore.lookOf(path)
    // The first three are next to "Original", which should always be easy to find.
    val strip = rememberLazyListState(initialFirstVisibleItemIndex = if (current.forPhotos) current.ordinal - 1 else 0)
    LazyRow(
        state = strip,
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
    ) {
        items(PageLook.entries, key = { it.name }) { look ->
            val chosen = look == current
            val frame = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Column(
                modifier = Modifier.width(98.dp).clip(MaterialTheme.shapes.medium)
                    .selectable(selected = chosen, enabled = enabled, role = Role.RadioButton) { onPick(look) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier.size(76.dp, 88.dp).shadow(if (chosen) 6.dp else 2.dp, MaterialTheme.shapes.small)
                        .background(Color.White)
                        .border(if (chosen) 4.dp else 1.dp, frame, MaterialTheme.shapes.small)
                ) {
                    rememberLookPreview(path, look)?.let {
                        Image(
                            it, null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().padding(if (chosen) 4.dp else 1.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                    }
                }
                Text(
                    look.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (chosen) FontWeight.Bold else null,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun vector(image: ImageVector): Painter = rememberVectorPainter(image)

@Composable
fun RowScope.Tool(icon: Painter, label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp),
        modifier = Modifier.weight(1f).heightIn(min = 64.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}
