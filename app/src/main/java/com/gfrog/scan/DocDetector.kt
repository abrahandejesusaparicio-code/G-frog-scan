package com.gfrog.scan

import androidx.camera.core.ImageProxy
import androidx.compose.ui.geometry.Offset
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Page corners, normalized 0..1 relative to the (upright) photo. */
data class Quad(val tl: Offset, val tr: Offset, val br: Offset, val bl: Offset) {
    val points get() = listOf(tl, tr, br, bl)

    fun with(index: Int, p: Offset) = when (index) {
        0 -> copy(tl = p); 1 -> copy(tr = p); 2 -> copy(br = p); else -> copy(bl = p)
    }

    companion object {
        val FULL = Quad(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f), Offset(0f, 1f))
    }
}

/**
 * Finds the page in a photo.
 *
 * Looks for straight edges (Hough lines on a text-free version of the image), then tries
 * every top/right/bottom/left combination and keeps the one whose sides best follow real
 * edges while still looking like a sheet of paper (corners ~90°, opposite sides ~parallel).
 * A side may run along the photo border when the page is cut off.
 */
object DocDetector {

    private data class Line(val a: Double, val b: Double, val c: Double)
    private data class Seg(val len: Double, val line: Line, val mx: Double, val my: Double)

    /** [channels] are 8-bit single-channel mats of the same size (≈500px on the long side). */
    /** [prior] is the page found in the last frame: candidates near it win ties, so the live outline doesn't flip. */
    fun detect(channels: List<Mat>, prior: Quad? = null): Quad? {
        val w = channels[0].cols()
        val h = channels[0].rows()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
        val sup = Mat.zeros(h, w, CvType.CV_8U)
        val g = Mat()
        val e = Mat()
        for (ch in channels) {
            Imgproc.GaussianBlur(ch, g, Size(5.0, 5.0), 0.0)
            // closing wipes out handwriting / grid lines so only big edges remain
            Imgproc.morphologyEx(g, g, Imgproc.MORPH_CLOSE, kernel, Point(-1.0, -1.0), 2)
            Imgproc.Canny(g, e, 15.0, 45.0)
            Core.bitwise_or(sup, e, sup)
        }
        val lines = Mat()
        Imgproc.HoughLinesP(sup, lines, 1.0, Math.PI / 180, 40, min(w, h) * 0.2, 15.0)
        Imgproc.dilate(sup, sup, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)))
        val support = ByteArray(w * h).also { sup.get(0, 0, it) }

        val hor = ArrayList<Seg>()
        val ver = ArrayList<Seg>()
        for (i in 0 until lines.rows()) {
            val s = lines.get(i, 0) ?: continue
            val (x1, y1, x2, y2) = listOf(s[0], s[1], s[2], s[3])
            val len = hypot(x2 - x1, y2 - y1)
            val ang = (Math.toDegrees(atan2(y2 - y1, x2 - x1)) + 180) % 180
            var a = y2 - y1
            var b = x1 - x2
            val n = hypot(a, b)
            a /= n; b /= n
            val horizontal = ang < 35 || ang > 145
            val vertical = ang in 55.0..125.0
            if (!horizontal && !vertical) continue
            // consistent sign so near-identical lines compare equal
            if ((horizontal && b < 0) || (vertical && a < 0)) { a = -a; b = -b }
            val seg = Seg(len, Line(a, b, a * x1 + b * y1), (x1 + x2) / 2, (y1 + y2) / 2)
            if (horizontal) hor += seg else ver += seg
        }
        listOf(kernel, sup, g, e, lines).forEach { it.release() }

        fun pick(list: List<Seg>, keep: (Seg) -> Boolean, border: Line): List<Line> {
            val out = ArrayList<Line>()
            for (s in list.filter(keep).sortedByDescending { it.len }) {
                if (out.all { abs(it.c - s.line.c) > 6 || abs(it.a - s.line.a) > 0.05 }) out += s.line
                if (out.size == 10) break
            }
            return out + border
        }
        val tops = pick(hor, { it.my < h / 2.0 }, Line(0.0, 1.0, 0.0))
        val bottoms = pick(hor, { it.my >= h / 2.0 }, Line(0.0, 1.0, h - 1.0))
        val lefts = pick(ver, { it.mx < w / 2.0 }, Line(1.0, 0.0, 0.0))
        val rights = pick(ver, { it.mx >= w / 2.0 }, Line(1.0, 0.0, w - 1.0))

        var best: Array<DoubleArray>? = null
        var bestScore = -1.0
        val area = w.toDouble() * h
        for (t in tops) for (r in rights) for (b in bottoms) for (l in lefts) {
            val q = arrayOf(
                intersect(t, l) ?: continue, intersect(t, r) ?: continue,
                intersect(b, r) ?: continue, intersect(b, l) ?: continue,
            )
            if (q.any { it[0] < -w * 0.05 || it[0] > w * 1.05 || it[1] < -h * 0.05 || it[1] > h * 1.05 }) continue
            if (!convex(q)) continue
            val a = polyArea(q) / area
            if (a < 0.15) continue
            if (!paperShaped(q)) continue
            var sum = 0.0
            var worst = 1.0
            for (i in 0 until 4) {
                val f = sideSupport(support, w, h, q[i], q[(i + 1) % 4])
                sum += f; worst = min(worst, f)
            }
            if (worst < 0.2) continue
            var score = (sum / 4).pow(2) * a.pow(0.3)
            if (prior != null) {
                var d = 0.0
                for (i in 0 until 4) d = max(d, hypot(q[i][0] / (w - 1) - prior.points[i].x, q[i][1] / (h - 1) - prior.points[i].y))
                if (d < 0.05) score *= 1.3
            }
            if (score > bestScore) { bestScore = score; best = q }
        }
        val q = best ?: return null
        fun norm(p: DoubleArray) = Offset(
            (p[0].coerceIn(0.0, w - 1.0) / (w - 1)).toFloat(),
            (p[1].coerceIn(0.0, h - 1.0) / (h - 1)).toFloat(),
        )
        return Quad(norm(q[0]), norm(q[1]), norm(q[2]), norm(q[3]))
    }

    /** Live preview: uses only the Y (brightness) plane of a camera frame. */
    fun detectFrame(image: ImageProxy, prior: Quad? = null): Quad? {
        val plane = image.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val full = Mat(image.height, image.width, CvType.CV_8UC1)
        val row = ByteArray(image.width)
        for (y in 0 until image.height) {
            buf.position(y * rowStride)
            buf.get(row, 0, image.width)
            full.put(y, 0, row)
        }
        val scale = 360.0 / max(image.width, image.height)
        val small = Mat()
        Imgproc.resize(full, small, Size(image.width * scale, image.height * scale), 0.0, 0.0, Imgproc.INTER_AREA)
        full.release()
        when (image.imageInfo.rotationDegrees) {
            90 -> Core.rotate(small, small, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(small, small, Core.ROTATE_180)
            270 -> Core.rotate(small, small, Core.ROTATE_90_COUNTERCLOCKWISE)
        }
        return detect(listOf(small), prior).also { small.release() }
    }

    private fun intersect(l1: Line, l2: Line): DoubleArray? {
        val d = l1.a * l2.b - l2.a * l1.b
        if (abs(d) < 1e-6) return null
        return doubleArrayOf((l1.c * l2.b - l2.c * l1.b) / d, (l1.a * l2.c - l2.a * l1.c) / d)
    }

    private fun convex(q: Array<DoubleArray>): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val a = q[i]; val b = q[(i + 1) % 4]; val c = q[(i + 2) % 4]
            val cross = (b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0])
            val s = if (cross > 0) 1 else if (cross < 0) -1 else 0
            if (s == 0) return false
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    private fun polyArea(q: Array<DoubleArray>): Double {
        var s = 0.0
        for (i in 0 until 4) {
            val a = q[i]; val b = q[(i + 1) % 4]
            s += a[0] * b[1] - b[0] * a[1]
        }
        return abs(s) / 2
    }

    private fun paperShaped(q: Array<DoubleArray>): Boolean {
        for (i in 0 until 4) {
            val p = q[i]; val prev = q[(i + 3) % 4]; val next = q[(i + 1) % 4]
            val v1x = prev[0] - p[0]; val v1y = prev[1] - p[1]
            val v2x = next[0] - p[0]; val v2y = next[1] - p[1]
            val cos = (v1x * v2x + v1y * v2y) / (hypot(v1x, v1y) * hypot(v2x, v2y) + 1e-6)
            if (abs(cos) > 0.42) return false // corner outside 65°..115°
        }
        fun ang(a: DoubleArray, b: DoubleArray) = Math.toDegrees(atan2(b[1] - a[1], b[0] - a[0]))
        fun diff(x: Double, y: Double) = abs(((x - y + 90) % 180 + 180) % 180 - 90)
        return diff(ang(q[0], q[1]), ang(q[3], q[2])) <= 20 && diff(ang(q[0], q[3]), ang(q[1], q[2])) <= 20
    }

    /** Fraction of a side that lies on an edge. Along the photo border it gets partial credit. */
    private fun sideSupport(sup: ByteArray, w: Int, h: Int, p: DoubleArray, q: DoubleArray): Double {
        val n = max(abs(q[0] - p[0]), abs(q[1] - p[1])).roundToInt() + 1
        var inside = 0
        var credit = 0.0
        for (i in 0 until n) {
            val t = if (n == 1) 0.0 else i.toDouble() / (n - 1)
            val x = p[0] + (q[0] - p[0]) * t
            val y = p[1] + (q[1] - p[1]) * t
            if (x < 0 || x >= w || y < 0 || y >= h) continue
            inside++
            credit += if (x < 3 || x > w - 4 || y < 3 || y > h - 4) 0.35
            else if (sup[y.toInt() * w + x.toInt()].toInt() != 0) 1.0 else 0.0
        }
        if (inside < n * 0.5) return 0.0
        return credit / inside
    }
}

/**
 * Steadies the live outline. Each corner follows the median of the last few detections
 * (so one bad frame can't yank it), wobbles under ~1% are ignored, a detection far from
 * the current outline must repeat for a few frames before the outline jumps to it, and a
 * page that drops out for a moment stays on screen.
 */
class QuadTracker {
    var shown: Quad? = null
        private set
    private val recent = ArrayDeque<Quad>()
    private var candidate: Quad? = null
    private var hits = 0
    private var lastSeen = 0L

    fun update(q: Quad?, now: Long): Quad? {
        if (q == null) {
            if (now - lastSeen > 700) reset()
            return shown
        }
        val s = shown
        if (s != null && dist(s, q) < 0.07) {
            lastSeen = now
            candidate = null; hits = 0
            recent.addLast(q)
            while (recent.size > 5) recent.removeFirst()
            shown = follow(s, median(recent))
            return shown
        }
        // a new or different page: wait until it shows up consistently
        val c = candidate
        if (c != null && dist(c, q) < 0.05) { hits++; candidate = q } else { candidate = q; hits = 1 }
        if (hits >= if (s == null) 2 else 3) {
            shown = q; recent.clear(); recent.addLast(q)
            candidate = null; hits = 0; lastSeen = now
        } else if (s != null && now - lastSeen > 700) {
            reset()
        }
        return shown
    }

    private fun reset() { shown = null; candidate = null; hits = 0; recent.clear() }

    private fun dist(a: Quad, b: Quad) = a.points.zip(b.points).maxOf { (p, r) -> (p - r).getDistance() }

    private fun median(list: Collection<Quad>): Quad {
        fun med(v: List<Float>) = v.sorted()[v.size / 2]
        val pts = (0 until 4).map { i ->
            Offset(med(list.map { it.points[i].x }), med(list.map { it.points[i].y }))
        }
        return Quad(pts[0], pts[1], pts[2], pts[3])
    }

    /** Each corner moves part of the way; jitter under 1% is ignored. */
    private fun follow(from: Quad, to: Quad): Quad {
        val pts = from.points.zip(to.points).map { (p, r) ->
            val d = (r - p).getDistance()
            when {
                d < 0.01f -> p
                d < 0.03f -> p + (r - p) * 0.35f
                else -> p + (r - p) * 0.65f
            }
        }
        return Quad(pts[0], pts[1], pts[2], pts[3])
    }
}
