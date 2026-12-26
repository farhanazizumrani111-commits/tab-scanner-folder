package com.myscanner.app

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

fun pageCount(count: Int) = if (count == 1) "1 page" else "$count pages"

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
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }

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

    ScreenFrame(stringResource(R.string.app_name), viewModel, snackbar, canGoBack = false) { padding ->
        CenteredColumn(padding) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppLogo()
                Spacer(Modifier.width(16.dp))
                Text("What would you like to do?", style = MaterialTheme.typography.headlineSmall)
            }

            if (newVersion != null) UpdateCard(busy == null, viewModel::installUpdate)

            if (pages.isNotEmpty()) {
                HomeCard(
                    icon = R.drawable.ic_document,
                    title = "Continue your scan",
                    text = "${pageCount(pages.size)} waiting",
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = { viewModel.go(Screen.PAGES) },
                )
            }
            HomeCard(
                icon = R.drawable.ic_camera,
                title = "Scan paper",
                text = "Use the camera",
                container = MaterialTheme.colorScheme.primary,
                content = MaterialTheme.colorScheme.onPrimary,
                enabled = busy == null,
                onClick = { begin(actions.scan) },
            )
            HomeCard(
                icon = R.drawable.ic_image,
                title = "Add photos or screenshots",
                text = "Pick pictures from this device",
                enabled = busy == null,
                onClick = { begin(actions.addPhotos) },
            )
            HomeCard(
                icon = R.drawable.ic_read,
                title = "Read a PDF",
                text = "Open any PDF on this device",
                enabled = busy == null,
                onClick = actions.readPdf,
            )
            HomeCard(
                icon = R.drawable.ic_document,
                title = "Join PDFs",
                text = "Put several into one, or add pages",
                enabled = busy == null,
                onClick = { begin(actions.addPdf) },
            )
            HomeCard(
                icon = R.drawable.ic_history,
                title = "Past scans",
                text = when (pastScans.size) {
                    0 -> "Your finished PDFs appear here"
                    1 -> "1 PDF to open or send"
                    else -> "${pastScans.size} PDFs to open or send"
                },
                onClick = { viewModel.go(Screen.PAST) },
            )

            UpdateFooter(
                version = viewModel.currentVersion,
                updatesAlone = updatesAlone,
                canEverUpdateAlone = viewModel.canEverUpdateAlone,
                enabled = busy == null,
                onAllow = actions.allowUpdates,
                onCheck = viewModel::checkForUpdate,
            )
        }
    }
}

@Composable
private fun AppLogo() {
    val shape = MaterialTheme.shapes.large
    Box(Modifier.size(68.dp).shadow(8.dp, shape).clip(shape)) {
        // Launcher icons keep a wide margin, so the picture is enlarged to fill the tile.
        Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().scale(1.4f))
    }
}

@Composable
private fun HomeCard(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: Color = MaterialTheme.colorScheme.onSurface,
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        colors = CardDefaults.cardColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container.copy(alpha = 0.6f),
            disabledContentColor = content.copy(alpha = 0.6f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 88.dp).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(52.dp).background(content.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { PictureIcon(icon, Modifier.size(28.dp)) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodyMedium)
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
        shape = MaterialTheme.shapes.large,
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
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (canEverUpdateAlone && !updatesAlone) {
            Text(
                "Let the app update itself: tap the button, then switch on the permission.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
