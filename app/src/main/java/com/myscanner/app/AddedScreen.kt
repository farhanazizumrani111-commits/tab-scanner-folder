package com.myscanner.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

/** Shown after every photo. It asks one question: another page, or finished? */
@Composable
fun AddedScreen(viewModel: ScannerViewModel, actions: ScannerActions, snackbar: SnackbarHostState) {
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val ready = busy == null
    val last = pages.lastOrNull()

    ScreenFrame(
        title = if (pages.isEmpty()) "Scan paper" else "You have ${pageCount(pages.size)}",
        viewModel = viewModel,
        snackbar = snackbar,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        DepthButton(
                            text = if (pages.isEmpty()) "Take a photo" else "Take another page",
                            icon = R.drawable.ic_add_page,
                            onClick = actions.scan,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = ready,
                        )
                        if (last != null) {
                            Button(
                                onClick = { viewModel.go(Screen.SAVE) },
                                enabled = ready,
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                            ) {
                                Icon(Icons.Filled.CheckCircle, null, Modifier.size(28.dp))
                                Spacer(Modifier.width(12.dp))
                                Text("I'm finished", style = MaterialTheme.typography.titleLarge)
                            }
                            Row(Modifier.fillMaxWidth()) {
                                val half = Modifier.weight(1f).heightIn(min = 52.dp)
                                TextButton(onClick = actions.scanAgain, enabled = ready, modifier = half) {
                                    Text("Take it again")
                                }
                                TextButton(onClick = { viewModel.showPage(pages.lastIndex) }, enabled = ready, modifier = half) {
                                    Text("Change it")
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (last != null) {
                Text("Page ${pages.size} is ready", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.size(12.dp))
                Box(
                    Modifier.weight(1f).fillMaxWidth().clickable(enabled = ready) { viewModel.showPage(pages.lastIndex) },
                    contentAlignment = Alignment.Center,
                ) {
                    rememberPreview(File(last), 1400)?.let {
                        Image(it, "Page ${pages.size}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                }
            }
        }
    }
}
