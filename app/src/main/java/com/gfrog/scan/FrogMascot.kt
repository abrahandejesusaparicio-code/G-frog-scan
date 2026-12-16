package com.gfrog.scan

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** What the frog is up to. Each mood has its own loop. */
enum class FrogMood {
    /** Blinks now and then, glances around, hops. */
    IDLE,
    /** Reads the page while a scan line sweeps down it. */
    SCANNING,
    /** Shuffles papers. */
    PROCESSING,
    /** Sends a little PDF up to a cloud. */
    UPLOADING,
    /** Happy eyes, big hop, sparkles. */
    SUCCESS,
    /** Head tilt, one squinting eye, a broken sparking cable and a question mark. */
    ERROR,
}

private val Skin = Color(0xFFA5D6A7)
private val SkinEdge = Color(0xFF81C784)
private val Belly = Color(0xFFC8E6C9)
private val Ink = Color(0xFF1B1B1B)
private val Beam = Color(0xFF69F0AE)
private val PdfRed = Color(0xFFE53935)
private val Gold = Color(0xFFFFC107)
private val Blush = Color(0xFFFF8A80)

/**
 * The G-frog mascot: the app icon's frog peeking over a sheet of paper, drawn live so it
 * can blink and act. [props] = false hides the things it draws outside its badge (cloud,
 * sparkles, question mark), for tight spots.
 */
@Composable
fun Frog(mood: FrogMood, size: Dp, modifier: Modifier = Modifier, hop: Boolean = true, props: Boolean = true) {
    var ms by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { ms = it - start }
    }
    Canvas(modifier.size(size)) {
        val t = ms // read here so only drawing repeats each frame, not composition
        val s = this.size.minDimension / 100f
        var dy = 0f
        var squash = 1f
        var tilt = 0f
        when (mood) {
            FrogMood.IDLE -> if (hop) hopCurve(phase(t, 2200)).let { dy = it.first; squash = it.second }
            FrogMood.UPLOADING -> hopCurve(phase(t, 1300)).let { dy = it.first * 0.4f; squash = 1f + (it.second - 1f) * 0.5f }
            FrogMood.SUCCESS -> bigHop(phase(t, 1100)).let { dy = it.first; squash = it.second }
            FrogMood.ERROR -> tilt = 8f * sin(t / 650f)
            FrogMood.PROCESSING -> dy = -0.015f * abs(sin(t * PI.toFloat() / 450f))
            FrogMood.SCANNING -> {}
        }
        withTransform({
            translate(0f, dy * 100f * s)
            rotate(tilt, Offset(50f * s, 92f * s))
            scale(2f - squash, squash, Offset(50f * s, 100f * s))
            scale(s, s, Offset.Zero)
        }) { drawFrog(mood, t, props) }
    }
}

private fun phase(t: Long, period: Int) = (t % period).toFloat() / period

/** Linear interpolation through (time, value) keys, smoothed. */
private fun keys(x: Float, vararg k: Pair<Float, Float>): Float {
    for (i in 0 until k.size - 1) {
        val (x0, y0) = k[i]
        val (x1, y1) = k[i + 1]
        if (x <= x1) {
            val f = ((x - x0) / (x1 - x0)).coerceIn(0f, 1f)
            val e = f * f * (3 - 2 * f)
            return y0 + (y1 - y0) * e
        }
    }
    return k.last().second
}

/** The original HoppingFrog hop: rest, squash, jump, land, small bounce. (lift as a fraction of size, vertical squash) */
private fun hopCurve(p: Float) = Pair(
    keys(p, 0f to 0f, 0.59f to 0f, 0.70f to -0.22f, 0.82f to 0f, 0.87f to -0.06f, 0.93f to 0f, 1f to 0f),
    keys(p, 0f to 1f, 0.545f to 1f, 0.59f to 0.85f, 0.70f to 1.08f, 0.82f to 0.9f, 0.886f to 1f, 1f to 1f),
)

private fun bigHop(p: Float) = Pair(
    keys(p, 0f to 0f, 0.15f to 0f, 0.45f to -0.32f, 0.72f to 0f, 0.8f to -0.05f, 0.88f to 0f, 1f to 0f),
    keys(p, 0f to 1f, 0.12f to 0.8f, 0.3f to 1.12f, 0.72f to 0.86f, 0.85f to 1f, 1f to 1f),
)

/** A quick blink near the end of every [period] ms (0 = open, 1 = shut). */
private fun blinkAt(t: Long, period: Int): Float {
    val p = (t % period).toFloat()
    val start = period - 260f
    if (p < start) return 0f
    val f = (p - start) / 260f
    return 1f - abs(f * 2 - 1)
}

private fun DrawScope.drawFrog(mood: FrogMood, t: Long, props: Boolean) {
    drawCircle(FrogGreen, 50f, Offset(50f, 50f))

    var look = Offset.Zero
    var blink = 0f
    var happy = false
    var lidRight = 0f
    when (mood) {
        FrogMood.IDLE -> {
            blink = blinkAt(t, 3700)
            look = when ((t / 2600) % 4) { 1L -> Offset(-1.8f, 0.3f); 3L -> Offset(1.8f, -0.4f); else -> Offset.Zero }
        }
        FrogMood.SCANNING -> {
            val p = phase(t, 1500)
            val line = ((t / 1500) % 3).toFloat()
            look = Offset(-2.4f + 4.8f * (p / 0.85f).coerceAtMost(1f), 1.6f + line * 0.6f)
            blink = blinkAt(t, 4500)
        }
        FrogMood.PROCESSING -> {
            look = Offset(2.2f * sin(t * 2 * PI.toFloat() / 900f), 1.6f)
            blink = blinkAt(t, 3100)
        }
        FrogMood.UPLOADING -> look = Offset(2f, -2.2f)
        FrogMood.SUCCESS -> happy = true
        FrogMood.ERROR -> { look = Offset(-1.2f, -2.4f); lidRight = 0.5f }
    }

    val circle = Path().apply { addOval(Rect(0f, 0f, 100f, 100f)) }
    clipPath(circle) {
        eye(Offset(37f, 34f), look, blink, happy, 0f)
        eye(Offset(63f, 34f), if (mood == FrogMood.ERROR) Offset(1.2f, 1f) else look, blink, happy, lidRight)
        drawPath(
            Path().apply { moveTo(22f, 56f); quadraticTo(22f, 42f, 50f, 42f); quadraticTo(78f, 42f, 78f, 56f); lineTo(78f, 64f); lineTo(22f, 64f); close() },
            Skin,
        )
        when (mood) {
            FrogMood.SUCCESS -> {
                drawArc(Ink, 20f, 140f, false, Offset(44.5f, 45f), Size(11f, 6.5f), style = Stroke(1.8f, cap = StrokeCap.Round))
                drawCircle(Blush.copy(alpha = 0.6f), 3.2f, Offset(29f, 50f))
                drawCircle(Blush.copy(alpha = 0.6f), 3.2f, Offset(71f, 50f))
            }
            FrogMood.ERROR -> {
                val w = Path().apply { moveTo(44f, 50f); quadraticTo(46.5f, 47.5f, 49f, 50f); quadraticTo(51.5f, 52.5f, 54f, 50f); quadraticTo(55.5f, 48.5f, 57f, 50f) }
                drawPath(w, Ink, style = Stroke(1.6f, cap = StrokeCap.Round))
            }
            else -> {}
        }

        when (mood) {
            FrogMood.ERROR -> brokenCable(t)
            FrogMood.PROCESSING -> {
                val w = t * 2 * PI.toFloat() / 900f
                paper(57f, dx = 11f * sin(w), rot = -7f + 4f * sin(w), shade = true)
                paper(57f, dx = -11f * sin(w), rot = 7f - 4f * sin(w), shade = true)
                val y = 58f - 1.5f * abs(sin(w))
                paper(y)
                hands(y)
            }
            FrogMood.SCANNING -> {
                paper(52f)
                val by = 55f + 34f * phase(t, 1600)
                drawRect(Beam.copy(alpha = 0.22f), Offset(25f, by - 4f), Size(50f, 8f))
                drawRect(Beam.copy(alpha = 0.85f), Offset(25f, by - 0.8f), Size(50f, 1.6f))
                hands(52f)
            }
            FrogMood.UPLOADING -> { paper(56f, pdf = true); hands(56f) }
            else -> { paper(55f); hands(55f) }
        }
    }

    if (!props) return
    when (mood) {
        FrogMood.UPLOADING -> {
            val cx = 84f; val cy = 12f
            drawCircle(Color(0xFFE3F2FD), 7f, Offset(cx - 6f, cy + 3f))
            drawCircle(Color(0xFFE3F2FD), 9f, Offset(cx + 2f, cy - 1f))
            drawCircle(Color(0xFFE3F2FD), 6f, Offset(cx + 10f, cy + 4f))
            drawRoundRect(Color(0xFFE3F2FD), Offset(cx - 12f, cy + 2f), Size(27f, 8f), androidx.compose.ui.geometry.CornerRadius(4f))
            val p = phase(t, 1300)
            // quadratic arc from the paper up into the cloud
            val a = Offset(50f, 60f); val c = Offset(56f, 4f); val b = Offset(cx, cy + 2f)
            val u = 1 - p
            val pos = a * (u * u) + c * (2 * u * p) + b * (p * p)
            val k = 1f - 0.55f * p
            val alpha = if (p > 0.8f) (1f - p) / 0.2f else 1f
            withTransform({ rotate(-20f * p, pos); scale(k, k, pos) }) {
                drawRect(Color.White.copy(alpha = alpha), pos - Offset(5f, 6.5f), Size(10f, 13f))
                drawRect(PdfRed.copy(alpha = alpha), pos + Offset(-1f, 2.5f), Size(6f, 3.5f))
            }
        }
        FrogMood.SUCCESS -> {
            val p = phase(t, 1100)
            if (p in 0.35f..1f) {
                val q = (p - 0.35f) / 0.65f
                for (i in 0 until 6) {
                    val ang = (i * 60f + 15f) * PI.toFloat() / 180f
                    val r = 46f + 16f * q
                    star(Offset(50f + r * cos(ang), 46f + r * sin(ang) * 0.9f), 4.5f * (1f - q * 0.5f), Gold.copy(alpha = 1f - q))
                }
            }
        }
        FrogMood.ERROR -> {
            val bob = 1.8f * sin(t / 300f)
            val c = Offset(86f, 10f + bob)
            drawArc(Gold, 180f, 270f, false, c - Offset(5f, 5f), Size(10f, 10f), style = Stroke(2.8f, cap = StrokeCap.Round))
            drawLine(Gold, c + Offset(0f, 5f), c + Offset(0f, 9f), 2.8f, StrokeCap.Round)
            drawCircle(Gold, 1.8f, c + Offset(0f, 13.5f))
        }
        else -> {}
    }
}

private fun DrawScope.eye(c: Offset, look: Offset, blink: Float, happy: Boolean, lid: Float) {
    drawCircle(Skin, 11f, c)
    if (happy) {
        drawArc(Ink, 200f, 140f, false, c - Offset(5.5f, 2.5f), Size(11f, 10f), style = Stroke(2.4f, cap = StrokeCap.Round))
        return
    }
    val open = 1f - blink
    if (open > 0.08f) {
        withTransform({ scale(1f, open, c) }) {
            drawCircle(Color.White, 6.5f, c)
            drawCircle(Ink, 3.2f, c + look)
            drawCircle(Color.White, 1f, c + look + Offset(-1.1f, -1.2f))
        }
    } else {
        drawLine(Ink, c - Offset(5f, 0f), c + Offset(5f, 0f), 1.8f, StrokeCap.Round)
    }
    if (lid > 0f) {
        clipPath(Path().apply { addOval(Rect(c, 6.6f)) }) {
            drawRect(Skin, Offset(c.x - 7f, c.y - 7f), Size(14f, 14f * lid))
        }
        drawLine(SkinEdge, Offset(c.x - 6.2f, c.y - 7f + 14f * lid), Offset(c.x + 6.2f, c.y - 7f + 14f * lid), 1.6f, StrokeCap.Round)
    }
}

/** The sheet the frog holds. */
private fun DrawScope.paper(y: Float, dx: Float = 0f, rot: Float = 0f, shade: Boolean = false, pdf: Boolean = false) {
    rotate(rot, Offset(50f + dx, y + 20f)) {
        drawRoundRect(if (shade) Color(0xFFEDEFEA) else Color.White, Offset(25f + dx, y), Size(50f, 42f), androidx.compose.ui.geometry.CornerRadius(2f))
        val line = if (shade) FrogGreen.copy(alpha = 0.35f) else FrogGreen
        drawRect(line, Offset(31f + dx, y + 8f), Size(38f, 2.6f))
        drawRect(line, Offset(31f + dx, y + 15f), Size(38f, 2.6f))
        drawRect(line, Offset(31f + dx, y + 22f), Size(26f, 2.6f))
        if (pdf) drawRoundRect(PdfRed, Offset(58f + dx, y + 27f), Size(14f, 8f), androidx.compose.ui.geometry.CornerRadius(1.5f))
    }
}

private fun DrawScope.hands(y: Float) {
    for (x in listOf(26f, 74f)) {
        drawCircle(Skin, 4.6f, Offset(x, y + 2.5f))
        drawCircle(SkinEdge, 4.6f, Offset(x, y + 2.5f), style = Stroke(0.9f))
    }
}

private fun DrawScope.brokenCable(t: Long) {
    drawOval(Skin, Offset(22f, 52f), Size(56f, 56f))
    drawOval(Belly, Offset(33f, 64f), Size(34f, 40f))
    val cable = Color(0xFF37474F)
    drawPath(Path().apply { moveTo(-4f, 98f); quadraticTo(22f, 100f, 35f, 76f) }, cable, style = Stroke(3.6f, cap = StrokeCap.Round))
    drawPath(Path().apply { moveTo(104f, 98f); quadraticTo(78f, 100f, 65f, 76f) }, cable, style = Stroke(3.6f, cap = StrokeCap.Round))
    // plug on the left
    drawRoundRect(Color(0xFF546E7A), Offset(32f, 66f), Size(7f, 10f), androidx.compose.ui.geometry.CornerRadius(1.5f))
    drawLine(Color(0xFFB0BEC5), Offset(34f, 66f), Offset(34f, 61f), 1.4f)
    drawLine(Color(0xFFB0BEC5), Offset(37f, 66f), Offset(37f, 61f), 1.4f)
    // frayed wires on the right
    val copper = Color(0xFFFF8A65)
    drawLine(copper, Offset(65f, 72f), Offset(61f, 66f), 1.3f, StrokeCap.Round)
    drawLine(copper, Offset(65f, 72f), Offset(65f, 65f), 1.3f, StrokeCap.Round)
    drawLine(copper, Offset(65f, 72f), Offset(69f, 66f), 1.3f, StrokeCap.Round)
    // hands holding the ends
    for (x in listOf(36f, 65f)) {
        drawCircle(Skin, 4.6f, Offset(x, 77f))
        drawCircle(SkinEdge, 4.6f, Offset(x, 77f), style = Stroke(0.9f))
    }
    // a flickering spark between them
    if ((t / 110) % 4 != 0L) {
        val j = ((t / 110) % 3).toFloat()
        val z = Path().apply { moveTo(41f, 63f); lineTo(46f, 60f + j); lineTo(50f, 64f - j); lineTo(54f, 59f + j); lineTo(59f, 63f) }
        drawPath(z, Gold, style = Stroke(1.6f, cap = StrokeCap.Round))
    }
}

private fun DrawScope.star(c: Offset, r: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y - r)
        quadraticTo(c.x, c.y, c.x + r, c.y)
        quadraticTo(c.x, c.y, c.x, c.y + r)
        quadraticTo(c.x, c.y, c.x - r, c.y)
        quadraticTo(c.x, c.y, c.x, c.y - r)
        close()
    }
    drawPath(p, color)
}

/** The frog with a speech bubble. The bubble's text crossfades when it changes. */
@Composable
fun FrogBuddy(mood: FrogMood, message: String, modifier: Modifier = Modifier, size: Dp = 76.dp) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Frog(mood, size, Modifier.padding(top = 18.dp, end = 4.dp))
        Spacer(Modifier.width(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 4.dp),
            modifier = Modifier.padding(bottom = 10.dp),
        ) {
            AnimatedContent(message, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "say") {
                Text(it, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Upload progress: the frog hops along a track toward a cloud, carrying the PDF. */
@Composable
fun FrogProgress(progress: Float, modifier: Modifier = Modifier) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessLow), label = "fp")
    BoxWithConstraints(modifier.fillMaxWidth().height(72.dp)) {
        val frog = 48.dp
        val cloud = 34.dp
        val track = maxWidth - frog - cloud
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val y = size.height - 6.dp.toPx()
            val x0 = frog.toPx() / 2
            val x1 = size.width - cloud.toPx() / 2
            drawLine(FrogGreen.copy(alpha = 0.2f), Offset(x0, y), Offset(x1, y), 6.dp.toPx(), StrokeCap.Round)
            drawLine(FrogGreen, Offset(x0, y), Offset(x0 + (x1 - x0) * p, y), 6.dp.toPx(), StrokeCap.Round)
        }
        Icon(
            Icons.Rounded.Cloud, null,
            tint = Color(0xFF90CAF9),
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 12.dp).size(cloud),
        )
        Box(Modifier.align(Alignment.BottomStart).offset(x = track * p, y = (-12).dp)) {
            Frog(FrogMood.UPLOADING, frog, props = false)
        }
    }
}
