package com.gfrog.scan

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/** Fix one page: drag the corners, pick a filter, rotate, move it, or delete it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditPageScreen(
    session: ScanSession,
    pageId: Long,
    onClose: () -> Unit,
) {
    val page = session.pages.firstOrNull { it.id == pageId } ?: run { onClose(); return }
    val index = session.pages.indexOf(page)
    var cropMode by remember(pageId) { mutableStateOf(!page.detected) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onClose)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Rounded.Check, "Done") } },
                title = { Text("Page ${index + 1} of ${session.pages.size}", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { session.move(page, -1) }, enabled = index > 0) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Move earlier")
                    }
                    IconButton(onClick = { session.move(page, 1) }, enabled = index < session.pages.size - 1) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Move later")
                    }
                    IconButton(onClick = { session.remove(page); onClose() }) { Icon(Icons.Outlined.Delete, "Delete page") }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = !cropMode, onClick = { cropMode = false },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                            icon = { Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(18.dp)) },
                        ) { Text("Look") }
                        SegmentedButton(
                            selected = cropMode, onClick = { cropMode = true },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                            icon = { Icon(Icons.Rounded.Crop, null, Modifier.size(18.dp)) },
                        ) { Text("Corners") }
                    }
                    Spacer(Modifier.height(10.dp))
                    AnimatedContent(cropMode, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "tools") { crop ->
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (crop) {
                                AssistChip(
                                    onClick = { scope.launch { session.update(session.redetect(page)) } },
                                    label = { Text("Auto detect") },
                                    leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(18.dp)) },
                                )
                                AssistChip(
                                    onClick = { session.update(page.copy(quad = Quad.FULL)) },
                                    label = { Text("Whole photo") },
                                    leadingIcon = { Icon(Icons.Rounded.Fullscreen, null, Modifier.size(18.dp)) },
                                )
                            } else {
                                IconButton(onClick = { session.update(page.copy(rotation = page.rotation + 90)) }) {
                                    Icon(Icons.Rounded.RotateRight, "Rotate")
                                }
                                PageFilter.entries.forEach { f ->
                                    FilterChip(
                                        selected = page.filter == f,
                                        onClick = { session.update(page.copy(filter = f)) },
                                        label = { Text(f.label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier.padding(padding).fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)).padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(cropMode, label = "mode") { crop ->
                if (crop) CropEditor(session, page) else ResultPreview(session, page)
            }
        }
    }
}

@Composable
private fun ResultPreview(session: ScanSession, page: Page) {
    val bmp by produceState<Bitmap?>(null, page) { value = session.preview(page, 1400) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Crossfade(bmp, animationSpec = tween(250), label = "result") { b ->
            if (b == null) HoppingFrog(56.dp)
            else Image(
                b.asImageBitmap(), "Cleaned page",
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
private fun CropEditor(session: ScanSession, page: Page) {
    val bmp by produceState<Bitmap?>(null, page.src) { value = session.original(page, 1600) }
    val image = remember(bmp) { bmp?.asImageBitmap() }
    val haptic = LocalHapticFeedback.current
    if (image == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { HoppingFrog(56.dp) }
        return
    }
    var quad by remember(page.id) { mutableStateOf(page.quad) }
    var dragging by remember { mutableIntStateOf(-1) }
    var touch by remember { mutableStateOf(Offset.Zero) }
    val handleScale by animateFloatAsState(if (dragging >= 0) 1.4f else 1f, spring(dampingRatio = 0.5f), label = "handle")

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val scale = min(boxW / image.width, boxH / image.height)
        val rect = Rect(
            Offset((boxW - image.width * scale) / 2, (boxH - image.height * scale) / 2),
            Size(image.width * scale, image.height * scale),
        )
        fun toScreen(p: Offset) = Offset(rect.left + p.x * rect.width, rect.top + p.y * rect.height)
        fun toNorm(s: Offset) = Offset(
            ((s.x - rect.left) / rect.width).coerceIn(0f, 1f),
            ((s.y - rect.top) / rect.height).coerceIn(0f, 1f),
        )

        // corners near the screen edge would otherwise trigger Android's "back" swipe
        val handleZone = with(LocalDensity.current) { 40.dp.toPx() }
        val exclusions = quad.points.map(::toScreen).fold(Modifier as Modifier) { m, p ->
            m.systemGestureExclusion { Rect(p, handleZone) }
        }
        Canvas(
            Modifier.fillMaxSize().then(exclusions).pointerInput(page.id, rect) {
                detectDragGestures(
                    onDragStart = { start ->
                        val pts = quad.points.map(::toScreen)
                        val nearest = pts.indices.minBy { (pts[it] - start).getDistance() }
                        if ((pts[nearest] - start).getDistance() < 64.dp.toPx()) {
                            dragging = nearest; touch = pts[nearest]
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    },
                    onDrag = { change, amount ->
                        if (dragging >= 0) {
                            change.consume()
                            touch += amount
                            quad = quad.with(dragging, toNorm(touch))
                        }
                    },
                    onDragEnd = {
                        if (dragging >= 0) session.update(page.copy(quad = quad, detected = true))
                        dragging = -1
                    },
                    onDragCancel = { dragging = -1 },
                )
            },
        ) {
            drawImage(
                image,
                dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                dstSize = IntSize(rect.width.roundToInt(), rect.height.roundToInt()),
            )
            val pts = quad.points.map(::toScreen)
            val outline = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
            // dim everything outside the page
            val dim = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(rect); addPath(outline)
            }
            drawPath(dim, Color.Black.copy(alpha = 0.45f))
            drawPath(outline, Color(0xFF69F0AE), style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
            pts.forEachIndexed { i, p ->
                val r = 12.dp.toPx() * (if (i == dragging) handleScale else 1f)
                drawCircle(Color.White, r, p)
                drawCircle(FrogGreen, r * 0.55f, p)
            }
            // magnifier so you can place the corner exactly
            if (dragging >= 0) drawLoupe(image, rect, pts[dragging], boxW)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLoupe(image: ImageBitmap, rect: Rect, at: Offset, boxW: Float) {
    val radius = 56.dp.toPx()
    val zoom = 2.5f
    // keep the loupe away from the finger
    val center = Offset(
        if (at.x < boxW / 2) at.x + radius * 1.6f else at.x - radius * 1.6f,
        (at.y - radius * 1.6f).coerceAtLeast(radius),
    )
    val scale = rect.width / image.width
    val srcX = (at.x - rect.left) / scale
    val srcY = (at.y - rect.top) / scale
    val srcSize = (radius * 2 / (scale * zoom)).roundToInt().coerceIn(1, min(image.width, image.height))
    // keep the sampled area inside the photo (drawImage rejects out-of-bounds sources)
    val sx = (srcX - srcSize / 2f).roundToInt().coerceIn(0, image.width - srcSize)
    val sy = (srcY - srcSize / 2f).roundToInt().coerceIn(0, image.height - srcSize)
    val circle = Path().apply { addOval(Rect(center, radius)) }
    clipPath(circle) {
        drawRect(Color.Black, Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2))
        drawImage(
            image,
            srcOffset = IntOffset(sx, sy),
            srcSize = IntSize(srcSize, srcSize),
            dstOffset = IntOffset((center.x - radius).roundToInt(), (center.y - radius).roundToInt()),
            dstSize = IntSize((radius * 2).roundToInt(), (radius * 2).roundToInt()),
        )
    }
    drawCircle(Color.White, radius, center, style = Stroke(3.dp.toPx()))
    drawLine(Color(0xFF69F0AE), center - Offset(10.dp.toPx(), 0f), center + Offset(10.dp.toPx(), 0f), 2.dp.toPx())
    drawLine(Color(0xFF69F0AE), center - Offset(0f, 10.dp.toPx()), center + Offset(0f, 10.dp.toPx()), 2.dp.toPx())
}
