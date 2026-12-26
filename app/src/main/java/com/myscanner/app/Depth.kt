package com.myscanner.app

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The 3D look. Everything is drawn, so there are no pictures to load. Still parts are drawn once into a layer and
// reused, and moving parts only move their layer, so an animation frame draws nothing new.

private val Shade = Color(0xFF001828)

/** A ball lit from the top left, with a soft shadow below it. */
private fun DrawScope.ball(center: Offset, radius: Float, light: Color, base: Color, dark: Color, shadow: Float) {
    val ground = center + Offset(radius * 0.25f, radius * 1.12f)
    scale(1f, 0.28f, ground) {
        drawCircle(
            Brush.radialGradient(listOf(Shade.copy(alpha = shadow), Color.Transparent), ground, radius * 1.15f),
            radius * 1.15f, ground,
        )
    }
    drawCircle(
        Brush.radialGradient(
            0f to light, 0.45f to base, 1f to dark,
            center = center - Offset(radius * 0.38f, radius * 0.42f), radius = radius * 1.55f,
        ),
        radius, center,
    )
}

/** A thick rounded plate that lies at an angle. */
private fun DrawScope.plate(topLeft: Offset, size: Size, turn: Float, thickness: Float, face: Brush, side: Color, shadow: Float) {
    val corner = CornerRadius(size.minDimension * 0.22f)
    rotate(turn, topLeft + Offset(size.width / 2, size.height / 2)) {
        for (step in 4 downTo 1) {
            drawRoundRect(Shade.copy(alpha = shadow / 4), topLeft + Offset(step * 3f, thickness + step * 7f), size, corner)
        }
        var depth = thickness
        while (depth > 0f) {
            drawRoundRect(side, topLeft + Offset(depth * 0.35f, depth), size, corner)
            depth -= 1.5f
        }
        drawRoundRect(face, topLeft, size, corner)
    }
}

/** The quiet 3D scene behind every screen. It is drawn once and then reused. */
@Composable
fun DepthBackground(modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    Spacer(
        modifier.fillMaxSize().drawnOnce().drawWithCache {
            val unit = size.minDimension
            val sky = Brush.verticalGradient(
                if (dark) listOf(Color(0xFF13202A), Color(0xFF0C1216)) else listOf(Color(0xFFE6F1F9), Color(0xFFF7FAFC))
            )
            val plateFace = Brush.linearGradient(
                if (dark) listOf(Color(0xFF223744), Color(0xFF16242D)) else listOf(Color(0xFFFFFFFF), Color(0xFFD5E6F2))
            )
            val plateSide = if (dark) Color(0xFF0E1A22) else Color(0xFFB4CDDE)
            val shadow = if (dark) 0.35f else 0.12f
            onDrawBehind {
                drawRect(sky)
                plate(
                    Offset(size.width - unit * 0.34f, size.height * 0.46f), Size(unit * 0.5f, unit * 0.5f),
                    24f, unit * 0.045f, plateFace, plateSide, shadow,
                )
                plate(
                    Offset(-unit * 0.2f, size.height * 0.72f), Size(unit * 0.42f, unit * 0.42f),
                    -18f, unit * 0.04f, plateFace, plateSide, shadow,
                )
                if (dark) {
                    ball(Offset(size.width * 0.86f, size.height * 0.88f), unit * 0.11f, Color(0xFF4C88AD), Color(0xFF1F4A66), Color(0xFF0D2331), shadow)
                    ball(Offset(size.width * 0.07f, size.height * 0.56f), unit * 0.06f, Color(0xFFC79A45), Color(0xFF6E4E14), Color(0xFF33240A), shadow)
                } else {
                    ball(Offset(size.width * 0.86f, size.height * 0.88f), unit * 0.11f, Color(0xFFE4F4FF), Color(0xFF9CCBEA), Color(0xFF5B9AC4), shadow)
                    ball(Offset(size.width * 0.07f, size.height * 0.56f), unit * 0.06f, Color(0xFFFFF1CC), Color(0xFFFFD16B), Color(0xFFE0A02A), shadow)
                }
            }
        }
    )
}

/** Keeps the drawing in a layer, so it is not drawn again while something in front of it moves. */
private fun Modifier.drawnOnce() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }

/** The blue scene behind the front page title. */
fun Modifier.heroBackground(): Modifier = drawnOnce().drawWithCache {
    val unit = size.minDimension
    val sky = Brush.linearGradient(
        listOf(Color(0xFF2F8FC9), Color(0xFF1B5E8C), Color(0xFF0A3350)), Offset.Zero, Offset(size.width, size.height)
    )
    val glow = Brush.radialGradient(
        listOf(Color(0x59FFFFFF), Color.Transparent), Offset(size.width * 0.78f, size.height * 0.3f), unit * 0.75f
    )
    onDrawBehind {
        drawRect(sky)
        drawRect(glow)
        ball(Offset(size.width * 0.97f, size.height * 0.12f), unit * 0.17f, Color(0xFF9ED6F7), Color(0xFF3E97CC), Color(0xFF14527C), 0.2f)
        ball(Offset(size.width * 0.52f, size.height * 0.1f), unit * 0.045f, Color(0xFFFFEFC2), Color(0xFFFFC24A), Color(0xFFC57B00), 0.2f)
        ball(Offset(size.width * 0.02f, size.height * 0.93f), unit * 0.2f, Color(0xFF6DB9E6), Color(0xFF216E9F), Color(0xFF0B3A5A), 0.25f)
    }
}

/** A sheet with a visible edge, drawn in the space left over by its own thickness. */
private fun DrawScope.sheet(face: Brush, sideNear: Color, sideFar: Color, depth: Float): Size {
    val sheet = Size(size.width - depth, size.height - depth)
    val corner = CornerRadius(sheet.width * 0.09f)
    var step = depth
    while (step > 0f) {
        drawRoundRect(lerp(sideNear, sideFar, step / depth), Offset(step, step), sheet, corner)
        step -= 1.5f
    }
    drawRoundRect(face, Offset.Zero, sheet, corner)
    return sheet
}

/** Paper going in and a PDF coming out: floating sheets with a scanning light that moves over the page. */
@Composable
fun PaperScene(modifier: Modifier = Modifier) {
    val motion = rememberInfiniteTransition(label = "scene")
    val float = motion.animateFloat(
        0f, 1f, infiniteRepeatable(tween(3600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "float"
    )
    val beam = motion.animateFloat(
        0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Reverse), label = "beam"
    )
    val measurer = rememberTextMeasurer()
    val pdf = remember(measurer) {
        measurer.measure("PDF", TextStyle(color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black))
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        // The shadow on the ground gets smaller as the sheets rise.
        Spacer(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    scaleX = 1f - float.value * 0.1f
                    transformOrigin = TransformOrigin(0.52f, 0.94f)
                }
                .drawBehind {
                    val ground = Offset(size.width * 0.52f, size.height * 0.94f)
                    scale(1f, 0.2f, ground) {
                        drawCircle(
                            Brush.radialGradient(listOf(Shade.copy(alpha = 0.5f), Color.Transparent), ground, size.width * 0.46f),
                            size.width * 0.46f, ground,
                        )
                    }
                }
        )
        Box(
            Modifier.fillMaxHeight(0.7f).aspectRatio(0.74f, matchHeightConstraintsFirst = true)
                .graphicsLayer {
                    translationX = size.width * 0.36f
                    translationY = -size.height * 0.05f - float.value * 10.dp.toPx()
                    rotationZ = 11f + float.value * 2f
                    rotationY = -24f
                    rotationX = 10f
                    cameraDistance = 9f * density
                }
                .drawBehind {
                    val area = sheet(
                        Brush.linearGradient(listOf(Color(0xFFFF8E78), Color(0xFFD8432B))),
                        Color(0xFFB23320), Color(0xFF7E1F12), size.width * 0.075f,
                    )
                    drawText(pdf, topLeft = Offset(area.width - pdf.size.width - area.width * 0.09f, area.height * 0.07f))
                }
        )
        Box(
            Modifier.fillMaxHeight(0.78f).aspectRatio(0.74f, matchHeightConstraintsFirst = true)
                .graphicsLayer {
                    translationX = -size.width * 0.14f
                    translationY = float.value * 7.dp.toPx()
                    rotationZ = -8f + float.value * 1.5f
                    rotationY = 20f - float.value * 5f
                    rotationX = 9f
                    cameraDistance = 9f * density
                }
                .drawBehind {
                    val area = sheet(
                        Brush.linearGradient(listOf(Color.White, Color(0xFFD9E8F2))),
                        Color(0xFFA9C6D9), Color(0xFF5F8AA6), size.width * 0.075f,
                    )
                    val ink = Color(0xFF86AAC1)
                    val left = area.width * 0.13f
                    val line = area.height * 0.032f
                    drawRoundRect(Color(0xFF2C7FB4), Offset(left, area.height * 0.1f), Size(area.width * 0.44f, line * 1.7f), CornerRadius(line))
                    listOf(0.74f, 0.66f, 0.72f, 0.5f).forEachIndexed { index, width ->
                        drawRoundRect(ink, Offset(left, area.height * (0.24f + index * 0.085f)), Size(area.width * width, line), CornerRadius(line))
                    }
                    drawRoundRect(Color(0xFFBBD5E6), Offset(left, area.height * 0.62f), Size(area.width * 0.74f, area.height * 0.27f), CornerRadius(line))
                }
        ) {
            // The scanning light. Only its layer moves.
            Spacer(
                Modifier.fillMaxSize()
                    .graphicsLayer { translationY = size.height * 0.68f * beam.value }
                    .drawBehind {
                        val width = size.width * 0.925f
                        val y = size.height * 0.1f
                        val reach = size.height * 0.12f
                        drawRect(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0x73FFB300), Color.Transparent), y - reach, y + reach),
                            Offset(0f, maxOf(0f, y - reach)), Size(width, reach + minOf(reach, y)),
                        )
                        val bar = Size(width * 1.16f, size.height * 0.047f)
                        val start = Offset(-width * 0.08f, y - bar.height / 2)
                        drawRoundRect(Shade.copy(alpha = 0.25f), start + Offset(2f, bar.height * 0.55f), bar, CornerRadius(bar.height))
                        drawRoundRect(
                            Brush.verticalGradient(listOf(Color(0xFFFFE9A8), Color(0xFFFFB300), Color(0xFFD07400)), start.y, start.y + bar.height),
                            start, bar, CornerRadius(bar.height),
                        )
                    }
            )
        }
    }
}

/** A solid button that sinks when it is pressed. */
@Composable
fun DepthButton(
    text: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    subtitle: String? = null,
    colors: DepthColors = AmberDepth,
    ink: Color = Color(0xFF3A2600),
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val sink by animateDpAsState(if (pressed) 5.dp else 0.dp, tween(80), label = "sink")
    val shape = RoundedCornerShape(20.dp)
    Box(modifier.alpha(if (enabled) 1f else 0.6f)) {
        Box(Modifier.matchParentSize().padding(top = 7.dp).shadow(10.dp, shape).background(colors.edge, shape))
        CompositionLocalProvider(LocalContentColor provides ink) {
            Row(
                modifier = Modifier
                    .padding(bottom = 7.dp)
                    .offset { androidx.compose.ui.unit.IntOffset(0, sink.roundToPx()) }
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Brush.verticalGradient(listOf(colors.light, colors.base)))
                    .clickable(touch, null, enabled, role = Role.Button, onClick = onClick)
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PictureIcon(icon, Modifier.size(30.dp))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(text, style = MaterialTheme.typography.titleLarge)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** Colours for one raised icon: the lit face and the edge below it. */
class DepthColors(val light: Color, val base: Color, val edge: Color)

val AmberDepth = DepthColors(Color(0xFFFFDD85), Color(0xFFFFB81F), Color(0xFFB06A00))
val WhiteDepth = DepthColors(Color.White, Color(0xFFDCEBF5), Color(0xFF7FA6BF))
val GreenDepth = DepthColors(Color(0xFF55D3A0), Color(0xFF17916A), Color(0xFF0B5C42))
val VioletDepth = DepthColors(Color(0xFFA598FF), Color(0xFF5A47D1), Color(0xFF35278A))
val CoralDepth = DepthColors(Color(0xFFFF9C80), Color(0xFFD9502F), Color(0xFF8F2C14))
val BlueDepth = DepthColors(Color(0xFF6CC3F5), Color(0xFF1F78B4), Color(0xFF0E4A73))

/** A raised, rounded icon tile. */
@Composable
fun DepthIcon(@DrawableRes icon: Int, colors: DepthColors, modifier: Modifier = Modifier) {
    Box(
        modifier.size(56.dp, 61.dp).drawBehind {
            val edge = 5.dp.toPx()
            val face = Size(size.width, size.height - edge)
            val corner = CornerRadius(16.dp.toPx())
            for (step in 3 downTo 1) {
                drawRoundRect(Shade.copy(alpha = 0.06f), Offset(0f, edge + step * 2.dp.toPx()), face, corner)
            }
            drawRoundRect(colors.edge, Offset(0f, edge), face, corner)
            drawRoundRect(Brush.linearGradient(listOf(colors.light, colors.base), Offset.Zero, Offset(face.width, face.height)), Offset.Zero, face, corner)
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color.Transparent), 0f, face.height * 0.5f),
                Offset(face.width * 0.08f, face.height * 0.05f), Size(face.width * 0.84f, face.height * 0.42f), corner,
            )
        }.padding(bottom = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) { PictureIcon(icon, Modifier.size(28.dp)) }
    }
}
