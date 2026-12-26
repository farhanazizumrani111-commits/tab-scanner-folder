package com.myscanner.app

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

@Composable
fun SaveScreen(
    viewModel: ScannerViewModel,
    actions: ScannerActions,
    snackbar: SnackbarHostState,
    name: String,
    onName: (String) -> Unit,
    small: Boolean,
    onSmall: (Boolean) -> Unit,
    onFinish: () -> Unit,
) {
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val saved by viewModel.savedPdf.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val ready = busy == null && pages.isNotEmpty()

    if (choosing) {
        PlaceDialog(
            onDismiss = { choosing = false },
            onFolder = {
                choosing = false
                viewModel.saveToFolder(it, name, small)
            },
            onOther = {
                choosing = false
                actions.choosePlace(name, small)
            },
        )
    }
    if (leaving) {
        ConfirmDialog(
            title = "Leave without saving?",
            text = "This PDF is not saved to a folder yet. The open pages will be removed.",
            confirm = "Leave",
            onConfirm = onFinish,
            onDismiss = { leaving = false },
        )
    }

    ScreenFrame(
        title = "Save or send",
        viewModel = viewModel,
        snackbar = snackbar,
        bottomBar = {
            BackAndNext(
                onBack = viewModel::back,
                next = "All done",
                onNext = { if (saved != null || pages.isEmpty()) onFinish() else leaving = true },
                nextEnabled = busy == null,
            )
        },
    ) { padding ->
        CenteredColumn(padding) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(84.dp, 108.dp).clip(MaterialTheme.shapes.small).background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    pages.firstOrNull()?.let { first ->
                        rememberPreview(File(first), 300)?.let {
                            Image(it, "First page", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        }
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("One PDF", style = MaterialTheme.typography.titleLarge)
                    Text(pageCount(pages.size), style = MaterialTheme.typography.bodyLarge)
                    TextButton(
                        onClick = { viewModel.go(Screen.PAGES) },
                        enabled = busy == null,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("See or change the pages") }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = onName,
                label = { Text("Name of the PDF") },
                singleLine = true,
                enabled = busy == null,
                modifier = Modifier.fillMaxWidth(),
            )

            saved?.let { SavedCard(it) }

            Button(
                onClick = { choosing = true },
                enabled = ready,
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
            ) {
                PictureIcon(R.drawable.ic_download)
                Spacer(Modifier.width(10.dp))
                Text(if (saved == null) "Save on this device" else "Save another copy")
            }
            FilledTonalButton(
                onClick = { viewModel.send(name, small) },
                enabled = ready,
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
            ) {
                Icon(Icons.Filled.Share, null)
                Spacer(Modifier.width(10.dp))
                Text("Send to someone")
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = MaterialTheme.shapes.large,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(small, enabled = busy == null, role = Role.Switch, onValueChange = onSmall)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Smaller file", style = MaterialTheme.typography.titleMedium)
                        Text("Easier to upload, a little less sharp", style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(checked = small, onCheckedChange = null, enabled = busy == null)
                }
            }
        }
    }
}

@Composable
private fun SavedCard(saved: SavedPdf) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, null, Modifier.size(32.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Saved in ${saved.place}", style = MaterialTheme.typography.titleMedium)
                Text("${saved.name} · ${saved.size}", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PlaceDialog(onDismiss: () -> Unit, onFolder: (Folder) -> Unit, onOther: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Where should it be saved?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PlaceRow(R.drawable.ic_download, "Downloads", "Easy to find when uploading") { onFolder(Folder.DOWNLOADS) }
                PlaceRow(R.drawable.ic_document, "Documents", "Keep it with your papers") { onFolder(Folder.DOCUMENTS) }
                PlaceRow(R.drawable.ic_folder, "Choose a place", "Any folder, memory card or Drive", onOther)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PlaceRow(@DrawableRes icon: Int, title: String, text: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.heightIn(min = 68.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            PictureIcon(icon, Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
