package com.myscanner.app

import android.text.format.DateUtils
import android.text.format.Formatter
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun PastScansScreen(viewModel: ScannerViewModel, snackbar: SnackbarHostState) {
    val scans by viewModel.pastScans.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<PastScan?>(null) }

    deleting?.let { scan ->
        ConfirmDialog(
            title = "Delete this PDF?",
            text = "\"${scan.name}\" is removed from Past scans. Copies you saved in a folder or sent stay where they are.",
            confirm = "Delete",
            onConfirm = { viewModel.deleteScan(scan) },
            onDismiss = { deleting = null },
        )
    }

    ScreenFrame("Past scans", viewModel, snackbar) { padding ->
        if (scans.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PaperScene(Modifier.size(260.dp, 220.dp))
                    Text("Nothing here yet", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Every PDF you save or send is kept in this list.",
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(320.dp),
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(scans, key = { it.file.path }) { scan ->
                    ScanCard(
                        scan = scan,
                        onOpen = { viewModel.openScan(scan) },
                        onSend = { viewModel.sendScan(scan) },
                        onDelete = { deleting = scan },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ScanCard(
    scan: PastScan,
    onOpen: () -> Unit,
    onSend: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val date = DateUtils.formatDateTime(
        context, scan.modified, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH
    )
    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = MaterialTheme.shapes.large,
        modifier = modifier,
    ) {
        Row(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(56.dp, 72.dp).clip(MaterialTheme.shapes.small).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                rememberPreview(scan.file, 220)?.let {
                    Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(scan.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "$date · ${Formatter.formatShortFileSize(context, scan.bytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            val tall = Modifier.heightIn(min = 48.dp)
            TextButton(onOpen, tall) {
                PictureIcon(R.drawable.ic_read)
                Spacer(Modifier.width(6.dp))
                Text("Open")
            }
            TextButton(onSend, tall) {
                Icon(Icons.Filled.Share, null)
                Spacer(Modifier.width(6.dp))
                Text("Send")
            }
            TextButton(onDelete, tall) {
                Icon(Icons.Filled.Delete, null)
                Spacer(Modifier.width(6.dp))
                Text("Delete")
            }
        }
    }
}
