package com.myscanner.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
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
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Our own camera. It takes the photo at once, and the app makes a scan of it. */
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
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    var taking by remember { mutableStateOf(false) }
    // One photo each time the camera opens. The next screen asks whether there is another page.
    var taken by remember { mutableStateOf(false) }
    var light by rememberSaveable { mutableStateOf(false) }
    val flash = remember { Animatable(0f) }
    val automatic by viewModel.automatic.collectAsStateWithLifecycle()
    var seen by remember { mutableStateOf<Seen?>(null) }
    var hold by remember { mutableFloatStateOf(0f) }
    var nothingFound by remember { mutableStateOf(false) }

    val controller = remember {
        LifecycleCameraController(context).apply {
            val shape = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            previewResolutionSelector = ResolutionSelector.Builder().setAspectRatioStrategy(shape).build()
            imageAnalysisResolutionSelector = ResolutionSelector.Builder().setAspectRatioStrategy(shape)
                .setResolutionStrategy(
                    ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                ).build()
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            // Sharp enough for small print, and much quicker than the largest size a camera offers.
            imageCaptureResolutionSelector = ResolutionSelector.Builder().setAspectRatioStrategy(shape)
                .setResolutionStrategy(
                    ResolutionStrategy(Size(2592, 1944), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                ).build()
        }
    }
    DisposableEffect(owner) {
        controller.bindToLifecycle(owner)
        onDispose { controller.unbind() }
    }
    LaunchedEffect(light) { controller.enableTorch(light) }
    // If the photo could not be added, this screen stays, and another one can be taken.
    LaunchedEffect(busy) { if (busy == null && taken) { delay(600); taken = false } }

    fun take() {
        if (taking || taken || busy != null) return
        val corners = seen?.corners.takeIf { automatic }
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
                    taken = true
                    viewModel.addPhoto(file, corners)
                }

                override fun onError(problem: ImageCaptureException) {
                    taking = false
                    file.delete()
                    viewModel.showMessage("The photo could not be taken. Please try again.")
                }
            },
        )
    }

    // Automatic follows the paper in small pictures and takes the photo as soon as the hand is calm.
    val takeNow by rememberUpdatedState(::take)
    DisposableEffect(automatic) {
        seen = null
        hold = 0f
        nothingFound = false
        if (!automatic) {
            controller.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            return@DisposableEffect onDispose { }
        }
        val opened = SystemClock.elapsedRealtime()
        val watch = SteadyWatch(opened, viewModel.lastTaken)
        val hand = HandSteadiness(context).apply { start() }
        val worker = Executors.newSingleThreadExecutor()
        var lastFound = opened
        controller.setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
        controller.setImageAnalysisAnalyzer(worker) { frame ->
            val found = frame.use { lookForPaper(it, seen?.corners) }
            view.post {
                val now = SystemClock.elapsedRealtime()
                hold = watch.update(found.corners, now, hand.turning)
                seen = Seen(watch.sheet, found.shape)
                if (found.corners != null) lastFound = now
                nothingFound = now - lastFound > 3_000
                if (hold >= 1f) takeNow()
            }
        }
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            hand.stop()
            worker.shutdown()
        }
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
            Box(
                Modifier.fillMaxSize().drawBehind {
                    seen?.let { drawPaper(it, hold) }
                    drawRect(Color.White.copy(alpha = flash.value))
                }
            )
            if (automatic && nothingFound && seen?.corners == null) {
                Button(
                    onClick = actions.scan,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Black.copy(alpha = 0.65f), contentColor = Color.White),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).heightIn(min = 48.dp),
                ) { Text("Try Google's scanner") }
            }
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
            "Page ${pages.size + 1}",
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
                    Hint(automatic, seen?.corners, nothingFound)
                    ModeSwitch(automatic, viewModel::setAutomatic, stacked = true)
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween) {
                    back()
                    lamp()
                }
                picture(Modifier.weight(1f).fillMaxWidth())
                Hint(automatic, seen?.corners, nothingFound)
                ModeSwitch(automatic, viewModel::setAutomatic, stacked = false)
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

/** One look through the camera: the paper, if there is any, and the shape of the picture. */
private class Seen(val corners: Corners?, val shape: Float)

/** Finds the paper in a camera frame, turned the way the screen shows it. */
private fun lookForPaper(frame: ImageProxy, last: Corners?): Seen {
    val plane = frame.planes[0]
    val bytes = plane.buffer
    val step = max(1, max(frame.width, frame.height) / 320)
    val w = frame.width / step
    val h = frame.height / step
    val turn = frame.imageInfo.rotationDegrees
    val sideways = turn % 180 != 0
    val outW = if (sideways) h else w
    val outH = if (sideways) w else h
    val light = IntArray(w * h)
    val colour = IntArray(w * h)
    val u = frame.planes[1]
    val v = frame.planes[2]
    for (y in 0 until h) for (x in 0 until w) {
        val value = bytes.get(y * step * plane.rowStride + x * step * plane.pixelStride).toInt() and 255
        val at = when (turn) {
            90 -> x * outW + (h - 1 - y)
            180 -> (h - 1 - y) * outW + (w - 1 - x)
            270 -> (w - 1 - x) * outW + y
            else -> y * outW + x
        }
        light[at] = value
        // The colour planes are half as wide and high. 128 means no colour.
        val half = (y * step / 2) * u.rowStride + (x * step / 2) * u.pixelStride
        val other = (y * step / 2) * v.rowStride + (x * step / 2) * v.pixelStride
        colour[at] = abs((u.buffer.get(half).toInt() and 255) - 128) + abs((v.buffer.get(other).toInt() and 255) - 128)
    }
    return Seen(PaperFinder.find(light, outW, outH, colour, last, PaperFinder.QUICK), outW.toFloat() / outH)
}

/** Draws the outline on the paper. It fills up while the paper is held still. */
private fun DrawScope.drawPaper(seen: Seen, hold: Float) {
    val corners = seen.corners ?: return
    val shown = if (size.width / size.height > seen.shape) {
        androidx.compose.ui.geometry.Size(size.height * seen.shape, size.height)
    } else {
        androidx.compose.ui.geometry.Size(size.width, size.width / seen.shape)
    }
    val left = (size.width - shown.width) / 2
    val top = (size.height - shown.height) / 2
    val outline = Path().apply {
        corners.points.forEachIndexed { i, spot ->
            val x = left + spot.x * shown.width
            val y = top + spot.y * shown.height
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    drawPath(outline, Color(0xFFFFB81F).copy(alpha = 0.15f + 0.3f * hold))
    drawPath(outline, Color(0xFFFFB81F), style = Stroke(4.dp.toPx(), join = StrokeJoin.Round))
}

/** One short line, so the picture never jumps when the words change. */
@Composable
private fun Hint(automatic: Boolean, paper: Corners?, nothingFound: Boolean) {
    Text(
        when {
            !automatic -> "Tap the big button"
            paper != null -> if (paper.complete) "Paper found" else "Move back a little"
            nothingFound -> "Tap the big button"
            else -> "Point at your paper"
        },
        color = Color.White,
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(10.dp),
    )
}

/** In Manual a person takes the photo. Automatic takes it by itself. The scan made from it is the same. */
@Composable
private fun ModeSwitch(automatic: Boolean, onChange: (Boolean) -> Unit, stacked: Boolean) {
    val shape = MaterialTheme.shapes.large
    val part: @Composable (Boolean, Modifier) -> Unit = { auto, modifier ->
        val chosen = auto == automatic
        ModeLabel(
            title = if (auto) "Automatic" else "Manual",
            text = if (auto) "takes it for you" else "you tap",
            modifier = modifier.clip(shape).background(if (chosen) Color.White else Color.Transparent)
                .selectable(chosen, role = Role.RadioButton) { onChange(auto) },
            ink = if (chosen) Color(0xFF0A2F49) else Color.White,
        )
    }
    val frame = Modifier.border(1.dp, Color.White.copy(alpha = 0.6f), shape).padding(4.dp)
    if (stacked) {
        Column(frame) {
            part(false, Modifier.fillMaxWidth())
            part(true, Modifier.fillMaxWidth())
        }
    } else {
        Row(frame.widthIn(max = 380.dp)) {
            part(false, Modifier.weight(1f))
            part(true, Modifier.weight(1f))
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
