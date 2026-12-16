package com.gfrog.scan

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.view.OrientationEventListener
import android.view.Surface
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Flash(val mode: Int) { OFF(ImageCapture.FLASH_MODE_OFF), AUTO(ImageCapture.FLASH_MODE_AUTO), ON(ImageCapture.FLASH_MODE_ON) }

/**
 * Manual-shutter camera. Shows the page outline live; every tap of the shutter adds a
 * page. "Done" goes to the review screen — nothing is lost, you can come back and keep going.
 */
@Composable
fun CameraScreen(
    session: ScanSession,
    onDone: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
    LaunchedEffect(Unit) { if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA) }

    var importing by remember { mutableStateOf(false) }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            importing = true
            session.importFromGallery(uris)
            importing = false
            onDone()
        }
    }

    val ratio = remember {
        ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
    }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(ratio)
            .setJpegQuality(95)
            .build()
    }
    var liveQuad by remember { mutableStateOf<Quad?>(null) }
    val tracker = remember { QuadTracker() }
    val analysis = remember {
        ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(android.util.Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    ).build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var flash by remember { mutableStateOf(Flash.OFF) }

    LaunchedEffect(hasPermission) {
        if (!hasPermission) return@LaunchedEffect
        analysis.setAnalyzer(analysisExecutor) { frame ->
            val q = runCatching { DocDetector.detectFrame(frame, tracker.shown) }
                .onFailure { android.util.Log.w("GFrog", "live page detection failed", it) }.getOrNull()
            frame.close()
            liveQuad = tracker.update(q, System.currentTimeMillis())
        }
        val provider = withContext(Dispatchers.IO) { ProcessCameraProvider.getInstance(context).get() }
        val preview = Preview.Builder().setResolutionSelector(ratio).build()
        preview.setSurfaceProvider(previewView.surfaceProvider)
        provider.unbindAll()
        camera = runCatching {
            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, analysis)
        }.onFailure { Toast.makeText(context, "Camera unavailable: ${it.message}", Toast.LENGTH_LONG).show() }.getOrNull()
    }
    DisposableEffect(Unit) {
        // Keep photos upright even though the screen is locked to portrait.
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                imageCapture.targetRotation = when (o) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
            }
        }
        listener.enable()
        onDispose {
            listener.disable()
            analysis.clearAnalyzer()
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            analysisExecutor.shutdown()
        }
    }
    LaunchedEffect(flash) { imageCapture.flashMode = flash.mode }

    var capturing by remember { mutableIntStateOf(0) }
    val flashOverlay = remember { Animatable(0f) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusKey by remember { mutableIntStateOf(0) }

    fun shoot() {
        if (capturing > 2) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch { flashOverlay.snapTo(0.85f); flashOverlay.animateTo(0f, tween(320)) }
        val file = session.newPhotoFile()
        // The live outline is measured on the upright portrait frame; it only matches the saved
        // photo when the phone is held upright too.
        val shown = liveQuad.takeIf { imageCapture.targetRotation == Surface.ROTATION_0 }
        capturing++
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    scope.launch { session.addPhoto(file, shown); capturing-- }
                }
                override fun onError(e: ImageCaptureException) {
                    capturing--
                    Toast.makeText(context, "Couldn't take photo: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            AndroidView({ previewView }, Modifier.fillMaxSize())
            QuadOverlay(
                quad = liveQuad,
                modifier = Modifier.fillMaxSize().pointerInput(camera) {
                    detectTapGestures { pos ->
                        val cam = camera ?: return@detectTapGestures
                        val point = previewView.meteringPointFactory.createPoint(pos.x, pos.y)
                        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                        focusPoint = pos; focusKey++
                    }
                },
            )
            focusPoint?.let { FocusRing(it, focusKey) }
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HoppingFrog(72.dp)
                Spacer(Modifier.height(16.dp))
                Text("G-frog needs the camera to scan", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
            }
        }

        // white flash when a photo is taken
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = flashOverlay.value }.background(Color.White))

        // top bar
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIcon(onClick = onClose) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            RoundIcon(onClick = { flash = Flash.entries[(flash.ordinal + 1) % Flash.entries.size] }) {
                AnimatedContent(flash, transitionSpec = { (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut()) }, label = "flash") {
                    Icon(
                        when (it) { Flash.OFF -> Icons.Rounded.FlashOff; Flash.AUTO -> Icons.Rounded.FlashAuto; Flash.ON -> Icons.Rounded.FlashOn },
                        "Flash", tint = if (it == Flash.OFF) Color.White else Color(0xFFFFD54F),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            RoundIcon(onClick = {
                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Icon(Icons.Outlined.PhotoLibrary, "Import from gallery", tint = Color.White) }
        }

        // hint
        val hint = when {
            importing -> "Importing…"
            liveQuad != null -> "Page found — tap the shutter"
            session.pages.isEmpty() -> "Point at a page"
            else -> "Next page"
        }
        AnimatedContent(
            hint,
            transitionSpec = { (slideInVertically { -it } + fadeIn()) togetherWith fadeOut() },
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp),
            label = "hint",
        ) {
            val found = it.startsWith("Page found")
            Surface(shape = RoundedCornerShape(50), color = if (found) FrogGreen else Color.Black.copy(alpha = 0.55f)) {
                Row(Modifier.padding(start = 6.dp, end = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Frog(
                        when { it == "Importing…" -> FrogMood.PROCESSING; found -> FrogMood.IDLE; else -> FrogMood.SCANNING },
                        26.dp, hop = false, props = false,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(it, color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // bottom controls
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.35f))
                .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                PageStack(session, onClick = { if (session.pages.isNotEmpty()) onDone() })
            }
            Shutter(enabled = hasPermission && camera != null, busy = capturing > 0, onClick = ::shoot)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                DoneButton(visible = session.pages.isNotEmpty(), onClick = onDone)
            }
        }
    }
}

@Composable
private fun DoneButton(visible: Boolean, onClick: () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = scaleIn(spring(dampingRatio = 0.5f)) + fadeIn(),
        exit = scaleOut() + fadeOut(),
    ) {
        Button(
            onClick = onClick,
            colors = ButtonDefaults.buttonColors(containerColor = FrogGreen, contentColor = Color.White),
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        ) {
            Text("Done", fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun RoundIcon(onClick: () -> Unit, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        interactionSource = interaction,
        modifier = Modifier.bouncy(interaction).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)),
    ) { content() }
}

@Composable
private fun Shutter(enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val inner by animateFloatAsState(if (busy) 0.7f else 1f, spring(dampingRatio = 0.4f), label = "inner")
    Box(
        Modifier
            .size(78.dp)
            .bouncy(interaction)
            .border(4.dp, Color.White, CircleShape)
            .padding(7.dp)
            .clip(CircleShape)
            .clickable(interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = inner; scaleY = inner }.clip(CircleShape).background(if (enabled) Color.White else Color.Gray))
    }
}

/** Last page taken, with a counter that pops every time a page is added. */
@Composable
private fun PageStack(session: ScanSession, onClick: () -> Unit) {
    val count = session.pages.size
    val last = session.pages.lastOrNull()
    val pop = remember { Animatable(1f) }
    LaunchedEffect(count) {
        if (count > 0) { pop.snapTo(1.35f); pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMedium)) }
    }
    if (last == null) return
    val thumb by produceState<Bitmap?>(null, last) { value = session.preview(last, 300) }
    Box(Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onClick)) {
        Box(
            Modifier.size(width = 54.dp, height = 70.dp)
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value; rotationZ = (pop.value - 1f) * -20f }
                .clip(RoundedCornerShape(8.dp)).background(Color.White).border(2.dp, Color.White, RoundedCornerShape(8.dp)),
        ) {
            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Box(
            Modifier.align(Alignment.TopEnd).offset(10.dp, (-10).dp).size(26.dp)
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                .clip(CircleShape).background(FrogGreen),
            contentAlignment = Alignment.Center,
        ) {
            Text("$count", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/** The detected page outline, drawn where the photo sits inside the (letterboxed) preview. */
@Composable
private fun QuadOverlay(quad: Quad?, modifier: Modifier) {
    val alpha by animateFloatAsState(if (quad != null) 1f else 0f, tween(250), label = "qa")
    val q = quad ?: remember { Quad.FULL }
    val anim = q.points.map { animateOffsetAsState(it, spring(stiffness = Spring.StiffnessMediumLow), label = "corner").value }
    Canvas(modifier) {
        // photo is 3:4 (portrait) and fit-centered
        val photoW = min(size.width, size.height * 3f / 4f)
        val photoH = photoW * 4f / 3f
        val rect = Rect(Offset((size.width - photoW) / 2, (size.height - photoH) / 2), Size(photoW, photoH))
        if (alpha <= 0.01f) return@Canvas
        val pts = anim.map { Offset(rect.left + it.x * rect.width, rect.top + it.y * rect.height) }
        val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
        drawPath(path, FrogGreen.copy(alpha = 0.22f * alpha))
        drawPath(path, Color(0xFF69F0AE).copy(alpha = alpha), style = Stroke(width = 3.dp.toPx(), join = StrokeJoin.Round))
        pts.forEach { drawCircle(Color.White.copy(alpha = alpha), 6.dp.toPx(), it) }
    }
}

@Composable
private fun FocusRing(at: Offset, key: Int) {
    val anim = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { anim.animateTo(1f, tween(700)) }
    val density = LocalDensity.current
    val sizePx = with(density) { 72.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .offset { IntOffset((at.x - sizePx / 2).roundToInt(), (at.y - sizePx / 2).roundToInt()) }
                .size(72.dp)
                .graphicsLayer {
                    val s = 1.4f - 0.4f * min(1f, anim.value * 2)
                    scaleX = s; scaleY = s
                    alpha = if (anim.value < 0.7f) 1f else (1f - anim.value) / 0.3f
                }
                .border(2.dp, Color.White, CircleShape)
        )
    }
}
