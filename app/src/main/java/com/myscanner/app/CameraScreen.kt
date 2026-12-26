package com.myscanner.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Size
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.launch

/** Our own camera. It takes the photo at once and keeps all of it. */
@Composable
fun CameraScreen(viewModel: ScannerViewModel, actions: ScannerActions, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        asked = true
    }
    LaunchedEffect(Unit) { if (!allowed && !asked) ask.launch(Manifest.permission.CAMERA) }
    // The permission may have been given in Settings meanwhile.
    LifecycleResumeEffect(Unit) {
        allowed = granted()
        onPauseOrDispose { }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (allowed) {
            Camera(viewModel, actions)
        } else if (asked) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(32.dp).widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    "The app needs your permission to use the camera.",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = {
                        // Android stops asking after two refusals. Then only its own settings page helps.
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                ) { Text("Open settings to allow it") }
                TextButton(onClick = viewModel::back, modifier = Modifier.heightIn(min = 52.dp)) {
                    Text("Go back", color = Color.White)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.Center))
    }
}

@Composable
private fun Camera(viewModel: ScannerViewModel, actions: ScannerActions) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    var taking by remember { mutableStateOf(false) }
    var light by rememberSaveable { mutableStateOf(false) }
    val flash = remember { Animatable(0f) }

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            // Sharp enough for small print, and much quicker than the largest size a camera offers.
            imageCaptureResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(Size(3264, 2448), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                ).build()
        }
    }
    DisposableEffect(owner) {
        controller.bindToLifecycle(owner)
        onDispose { controller.unbind() }
    }
    LaunchedEffect(light) { controller.enableTorch(light) }

    fun take() {
        if (taking) return
        taking = true
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        scope.launch {
            flash.snapTo(0.9f)
            flash.animateTo(0f, tween(220))
        }
        val file = File.createTempFile("photo", ".jpg", context.cacheDir)
        controller.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                    taking = false
                    viewModel.addPhoto(file)
                }

                override fun onError(problem: ImageCaptureException) {
                    taking = false
                    file.delete()
                    viewModel.showMessage("The photo could not be taken. Please try again.")
                }
            },
        )
    }

    val picture: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            AndroidView(
                factory = {
                    PreviewView(it).apply {
                        // Shows exactly what the photo will contain, so nothing is cut off by surprise.
                        scaleType = PreviewView.ScaleType.FIT_CENTER
                        this.controller = controller
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.White.copy(alpha = flash.value)) })
        }
    }
    val back: @Composable () -> Unit = {
        OutlinedButton(viewModel::back, Modifier.heightIn(min = 52.dp), colors = whiteButton()) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
            Text("  Back")
        }
    }
    val lamp: @Composable () -> Unit = {
        OutlinedButton({ light = !light }, Modifier.heightIn(min = 52.dp), colors = whiteButton()) {
            Text(if (light) "Light is on" else "Light is off")
        }
    }
    val counter: @Composable () -> Unit = {
        Text(
            if (pages.isEmpty()) "Tap the big button" else "Page ${pages.size + 1}",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
    val shutter: @Composable () -> Unit = {
        Box(
            Modifier.size(92.dp).alpha(if (taking) 0.5f else 1f).border(5.dp, Color.White, CircleShape).padding(10.dp)
                .clip(CircleShape).background(Color.White)
                .semantics { contentDescription = "Take a photo" }
                .clickable(role = Role.Button, onClick = ::take)
        )
    }
    val lastPhoto: @Composable () -> Unit = {
        pages.lastOrNull()?.let { last ->
            rememberPreview(File(last), 300)?.let {
                Image(
                    it, "Last photo", contentScale = ContentScale.Crop,
                    modifier = Modifier.size(68.dp).clip(MaterialTheme.shapes.medium)
                        .border(2.dp, Color.White, MaterialTheme.shapes.medium),
                )
            }
        }
    }
    // The buttons are always beside the picture and never on top of it.
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val tall = maxHeight > 560.dp
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                picture(Modifier.weight(1f).fillMaxHeight())
                Column(
                    modifier = Modifier.width(190.dp).fillMaxHeight().padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    back()
                    if (tall) {
                        lamp()
                        lastPhoto()
                    }
                    counter()
                    shutter()
                    ModeSwitch(actions.scan, stacked = true)
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween) {
                    back()
                    lamp()
                }
                picture(Modifier.weight(1f).fillMaxWidth())
                Box(Modifier.padding(top = 12.dp)) { ModeSwitch(actions.scan, stacked = false) }
                Row(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { lastPhoto() }
                    shutter()
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { counter() }
                }
            }
        }
    }
}

/** Manual keeps the whole photo. Automatic opens Google's scanner, which finds the paper and cuts it out. */
@Composable
private fun ModeSwitch(onAutomatic: () -> Unit, stacked: Boolean) {
    val shape = MaterialTheme.shapes.large
    val manual: @Composable (Modifier) -> Unit = { modifier ->
        ModeLabel("Manual", "whole photo", modifier.background(Color.White, shape), Color(0xFF0A2F49))
    }
    val automatic: @Composable (Modifier) -> Unit = { modifier ->
        ModeLabel("Automatic", "cuts out paper", modifier.clip(shape).clickable(role = Role.Button, onClick = onAutomatic), Color.White)
    }
    val frame = Modifier.border(1.dp, Color.White.copy(alpha = 0.6f), shape).padding(4.dp)
    if (stacked) {
        Column(frame) {
            manual(Modifier.fillMaxWidth())
            automatic(Modifier.fillMaxWidth())
        }
    } else {
        Row(frame.widthIn(max = 380.dp)) {
            manual(Modifier.weight(1f))
            automatic(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ModeLabel(title: String, text: String, modifier: Modifier, ink: Color) {
    Column(modifier.heightIn(min = 52.dp).padding(6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(title, color = ink, style = MaterialTheme.typography.labelLarge)
        Text(text, color = ink, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun whiteButton() = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
