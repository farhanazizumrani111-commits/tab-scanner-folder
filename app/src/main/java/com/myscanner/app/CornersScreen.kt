package com.myscanner.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.min
import kotlin.math.roundToInt

private val Marker = Color(0xFFFFB81F)

/** The whole photo with a dot on each corner of the paper. A finger moves the dots when the app put one wrong. */
@Composable
fun CornersScreen(viewModel: ScannerViewModel, snackbar: SnackbarHostState) {
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val open by viewModel.openPage.collectAsStateWithLifecycle()
    val path = pages.getOrNull(open.coerceIn(0, maxOf(0, pages.lastIndex)))
    var corners by remember(path) { mutableStateOf<Corners?>(null) }
    LaunchedEffect(path) { if (path != null) corners = viewModel.cornersOf(path) }
    val ready = busy == null && corners != null

    ScreenFrame(
        title = "Edges of the paper",
        viewModel = viewModel,
        snackbar = snackbar,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                    Row(
                        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { path?.let(viewModel::useWholePhoto) },
                            enabled = ready,
                            modifier = Modifier.weight(1f).heightIn(min = 60.dp),
                        ) { Text("Whole photo", textAlign = TextAlign.Center) }
                        Button(
                            onClick = { corners?.let { viewModel.setCorners(path!!, it) } },
                            enabled = ready,
                            modifier = Modifier.weight(1f).heightIn(min = 60.dp),
                        ) {
                            Icon(Icons.Filled.CheckCircle, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Done")
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Pull the yellow dots to the corners of your paper.",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(8.dp))
            val photo = path?.let { rememberPreview(viewModel.wholePhoto(it), 1600) }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                corners?.let { now -> if (photo != null) CornerPicker(photo, now) { corners = it } }
            }
        }
    }
}

@Composable
private fun CornerPicker(photo: ImageBitmap, corners: Corners, onChange: (Corners) -> Unit) {
    var held by remember { mutableIntStateOf(-1) }
    val now = remember { mutableStateOf(corners) }
    now.value = corners
    Canvas(
        Modifier.fillMaxSize()
            .semantics { contentDescription = "Your photo with four dots to move" }
            .pointerInput(photo) {
                val room = 26.dp.toPx()
                detectDragGestures(
                    onDragStart = { finger ->
                        val frame = frameOf(photo, size.width.toFloat(), size.height.toFloat(), room)
                        held = now.value.points.indices.minBy { (now.value.points[it].inside(frame) - finger).getDistance() }
                        // Too far from every dot to mean one of them.
                        if ((now.value.points[held].inside(frame) - finger).getDistance() > 80.dp.toPx()) held = -1
                    },
                    onDragEnd = { held = -1 },
                    onDragCancel = { held = -1 },
                ) { change, moved ->
                    if (held < 0) return@detectDragGestures
                    change.consume()
                    val frame = frameOf(photo, size.width.toFloat(), size.height.toFloat(), room)
                    val from = now.value.points[held]
                    now.value.withCorner(held, Spot(from.x + moved.x / frame.width, from.y + moved.y / frame.height))?.let {
                        now.value = it
                        onChange(it)
                    }
                }
            }
    ) {
        val frame = frameOf(photo, size.width, size.height, 26.dp.toPx())
        drawImage(
            photo,
            dstOffset = IntOffset(frame.left.roundToInt(), frame.top.roundToInt()),
            dstSize = IntSize(frame.width.roundToInt(), frame.height.roundToInt()),
        )
        val spots = corners.points.map { it.inside(frame) }
        val outline = Path().apply {
            spots.forEachIndexed { i, spot -> if (i == 0) moveTo(spot.x, spot.y) else lineTo(spot.x, spot.y) }
            close()
        }
        // What will be cut away is darker.
        clipPath(outline, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.5f), frame.topLeft, frame.size) }
        drawPath(outline, Marker, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
        spots.forEachIndexed { i, spot ->
            drawCircle(Marker.copy(alpha = 0.35f), if (i == held) 26.dp.toPx() else 20.dp.toPx(), spot)
            drawCircle(Color.White, 11.dp.toPx(), spot)
            drawCircle(Marker, 8.dp.toPx(), spot)
        }
        if (held >= 0) drawMagnifier(photo, corners.points[held], spots[held])
    }
}

/** The finger hides the corner, so it is shown larger at the top, on the side away from the finger. */
private fun DrawScope.drawMagnifier(photo: ImageBitmap, corner: Spot, finger: Offset) {
    val radius = 62.dp.toPx()
    val inset = radius + 8.dp.toPx()
    val middle = Offset(if (finger.x < size.width / 2) size.width - inset else inset, inset)
    val part = min(photo.width, photo.height) * 0.09f
    val scale = radius / part
    val circle = Path().apply { addOval(Rect(middle, radius)) }
    drawCircle(Color.Black, radius, middle)
    clipPath(circle) {
        drawImage(
            photo,
            dstOffset = IntOffset(
                (middle.x - corner.x * photo.width * scale).roundToInt(),
                (middle.y - corner.y * photo.height * scale).roundToInt(),
            ),
            dstSize = IntSize((photo.width * scale).roundToInt(), (photo.height * scale).roundToInt()),
        )
        drawLine(Marker, middle - Offset(radius, 0f), middle + Offset(radius, 0f), 1.5.dp.toPx())
        drawLine(Marker, middle - Offset(0f, radius), middle + Offset(0f, radius), 1.5.dp.toPx())
    }
    drawCircle(Color.White, radius, middle, style = Stroke(3.dp.toPx()))
}

private fun Spot.inside(frame: Rect) = Offset(frame.left + x * frame.width, frame.top + y * frame.height)

/** Where the photo is drawn, with some [room] around it so that a dot at its very edge can be held. */
private fun frameOf(photo: ImageBitmap, width: Float, height: Float, room: Float): Rect {
    val scale = min((width - 2 * room) / photo.width, (height - 2 * room) / photo.height).coerceAtLeast(0.01f)
    val shown = Size(photo.width * scale, photo.height * scale)
    return Rect(Offset((width - shown.width) / 2, (height - shown.height) / 2), shown)
}
