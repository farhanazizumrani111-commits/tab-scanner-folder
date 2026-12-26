package com.myscanner.app

import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

fun pageCount(count: Int) = if (count == 1) "1 page" else "$count pages"

private class Tile(
    @param:DrawableRes val icon: Int,
    val colors: DepthColors,
    val title: String,
    val text: String,
    val enabled: Boolean,
    val onClick: () -> Unit,
)

@Composable
fun HomeScreen(
    viewModel: ScannerViewModel,
    actions: ScannerActions,
    snackbar: SnackbarHostState,
    onStartNew: () -> Unit,
) {
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val pastScans by viewModel.pastScans.collectAsStateWithLifecycle()
    val newVersion by viewModel.newVersion.collectAsStateWithLifecycle()
    val updatesAlone by viewModel.updatesAlone.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val ready = busy == null
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }

    LightStatusIcons()

    // With pages already open, ask whether to add to them or start again.
    fun begin(action: () -> Unit) = if (pages.isEmpty()) action() else waiting = action

    waiting?.let { action ->
        AlertDialog(
            onDismissRequest = { waiting = null },
            title = { Text("You have an open scan") },
            text = { Text("It has ${pageCount(pages.size)}. Add to it, or start a new one? Starting new removes the open pages.") },
            confirmButton = {
                TextButton(onClick = {
                    waiting = null
                    action()
                }) { Text("Add to it") }
            },
            dismissButton = {
                TextButton(onClick = {
                    waiting = null
                    onStartNew()
                    action()
                }) { Text("Start new") }
            },
        )
    }

    val tiles = listOf(
        Tile(R.drawable.ic_image, GreenDepth, "Photos", "Add pictures or screenshots", ready) { begin(actions.addPhotos) },
        Tile(R.drawable.ic_read, VioletDepth, "Read a PDF", "Open any PDF on this device", ready, actions.readPdf),
        Tile(R.drawable.ic_document, CoralDepth, "Join PDFs", "Put several into one", ready) { begin(actions.addPdf) },
        Tile(
            R.drawable.ic_history, BlueDepth, "Past scans",
            when (pastScans.size) {
                0 -> "Find your PDFs again"
                1 -> "1 PDF saved here"
                else -> "${pastScans.size} PDFs saved here"
            },
            true,
        ) { viewModel.go(Screen.PAST) },
    )

    ScreenFrame(stringResource(R.string.app_name), viewModel, snackbar, showTopBar = false) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Hero(ready) { begin(actions.scan) }
            Column(
                modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (newVersion != null) UpdateCard(ready, viewModel::installUpdate)
                if (pages.isNotEmpty()) ContinueCard(pages.size) { viewModel.go(Screen.PAGES) }
                TileGrid(tiles)
                HowItWorks()
                UpdateFooter(
                    version = viewModel.currentVersion,
                    updatesAlone = updatesAlone,
                    canEverUpdateAlone = viewModel.canEverUpdateAlone,
                    enabled = ready,
                    onAllow = actions.allowUpdates,
                    onCheck = viewModel::checkForUpdate,
                )
            }
        }
    }
}

/** White clock and battery signs over the dark blue title. */
@Composable
private fun LightStatusIcons() {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    val dark = isSystemInDarkTheme()
    DisposableEffect(window, dark) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = !dark }
    }
}

/** Says what the app is, shows it, and offers the main action. */
@Composable
private fun Hero(ready: Boolean, onScan: () -> Unit) {
    val shape = RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp)
    Box(
        modifier = Modifier.fillMaxWidth().shadow(14.dp, shape).clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        Spacer(Modifier.matchParentSize().heroBackground())
        Column(
            Modifier.statusBarsPadding().widthIn(max = 840.dp).fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1.08f)) {
                    Text(stringResource(R.string.app_name), color = Color.White, style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Turn paper, photos and screenshots into one neat PDF.",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                PaperScene(Modifier.weight(1f).height(208.dp))
            }
            DepthButton("Scan paper", R.drawable.ic_camera, onScan, Modifier.fillMaxWidth(), enabled = ready)
            Text(
                "Free. No account needed.",
                color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun TileGrid(tiles: List<Tile>) {
    BoxWithConstraints {
        val perRow = if (maxWidth >= 600.dp) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            tiles.chunked(perRow).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { TileCard(it, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

@Composable
private fun TileCard(tile: Tile, modifier: Modifier) {
    Card(
        onClick = tile.onClick,
        enabled = tile.enabled,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp, pressedElevation = 1.dp),
        shape = RoundedCornerShape(24.dp),
        modifier = modifier,
    ) {
        Column(Modifier.padding(16.dp)) {
            DepthIcon(tile.icon, tile.colors)
            Spacer(Modifier.height(12.dp))
            Text(tile.title, style = MaterialTheme.typography.titleMedium)
            Text(
                tile.text,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HowItWorks() {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("How it works", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Scan or add pages", "Put them in order", "Save or send the PDF").forEachIndexed { index, step ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(36.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${index + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(step, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(count: Int, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.heightIn(min = 76.dp).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Continue your scan", style = MaterialTheme.typography.titleMedium)
                Text("${pageCount(count)} waiting", style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun UpdateCard(enabled: Boolean, onUpdate: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("New version ready", style = MaterialTheme.typography.titleMedium)
                Text("The app closes while it updates. Your pages are kept.", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.width(12.dp))
            Button(onClick = onUpdate, enabled = enabled, modifier = Modifier.heightIn(min = 52.dp)) { Text("Update") }
        }
    }
}

@Composable
private fun UpdateFooter(
    version: Long,
    updatesAlone: Boolean,
    canEverUpdateAlone: Boolean,
    enabled: Boolean,
    onAllow: () -> Unit,
    onCheck: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (canEverUpdateAlone && !updatesAlone) {
            Text(
                "Let the app update itself: tap the button, then switch on the permission.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            FilledTonalButton(onClick = onAllow, modifier = Modifier.heightIn(min = 52.dp)) {
                PictureIcon(R.drawable.ic_download)
                Spacer(Modifier.width(8.dp))
                Text("Turn on automatic updates")
            }
        }
        TextButton(onClick = onCheck, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Check for updates")
        }
        Text(
            if (updatesAlone) "Version $version · Automatic updates are on" else "Version $version",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (updatesAlone) {
            Text(
                "Google may check a new version first. Tap Scan app, then Install.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
