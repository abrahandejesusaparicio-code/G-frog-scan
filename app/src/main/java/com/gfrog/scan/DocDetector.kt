package com.gfrog.scan

import androidx.camera.core.ImageProxy
import androidx.compose.ui.geometry.Offset
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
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

    /**
     * [gray] is the photo's brightness and [sat] its colorfulness (null if unknown), 8-bit, same size
     * (≈500px on the long side). [prior] is the page found just before (last live frame, or the outline
     * on screen when the shutter was pressed): candidates near it win ties.
     */
    fun detect(gray: Mat, sat: Mat?, prior: Quad? = null): Quad? {
        val w = gray.cols()
        val h = gray.rows()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
        val sup = Mat.zeros(h, w, CvType.CV_8U)
        val g = Mat()
        val e = Mat()
        val cleanGray = Mat()
        for (ch in listOfNotNull(gray, sat)) {
            Imgproc.GaussianBlur(ch, g, Size(5.0, 5.0), 0.0)
            // closing wipes out handwriting / grid lines so only big edges remain
            Imgproc.morphologyEx(g, g, Imgproc.MORPH_CLOSE, kernel, Point(-1.0, -1.0), 2)
            if (ch === gray) g.copyTo(cleanGray)
            Imgproc.Canny(g, e, 15.0, 45.0)
            Core.bitwise_or(sup, e, sup)
        }
        val notPaper = notPaperMask(cleanGray, sat, kernel)
        cleanGray.release()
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
        val mask = Mat.zeros(h, w, CvType.CV_8U)
        val poly = org.opencv.core.MatOfPoint()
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
            if (score <= bestScore) continue
            // A page is paper all the way through: an outline that also takes in desk, calculator
            // or jeans is too big. (Only checked for candidates that could still win.)
            mask.setTo(Scalar(0.0))
            poly.fromArray(*q.map { Point(it[0], it[1]) }.toTypedArray())
            Imgproc.fillConvexPoly(mask, poly, Scalar(255.0))
            val junk = Core.mean(notPaper, mask).`val`[0] / 255
            score *= (1 - junk).pow(2)
            if (score > bestScore) { bestScore = score; best = q }
        }
        listOf(mask, poly, notPaper).forEach { it.release() }
        val q = best ?: return null
        fun norm(p: DoubleArray) = Offset(
            (p[0].coerceIn(0.0, w - 1.0) / (w - 1)).toFloat(),
            (p[1].coerceIn(0.0, h - 1.0) / (h - 1)).toFloat(),
        )
        return Quad(norm(q[0]), norm(q[1]), norm(q[2]), norm(q[3]))
    }

    /**
     * 255 where the photo does NOT look like paper. "Paper" means: like the middle of the photo
     * (where the page almost always is), so white, cream or colored sheets all work.
     * [cleanGray] has the handwriting already wiped out.
     */
    private fun notPaperMask(cleanGray: Mat, sat: Mat?, kernel: Mat): Mat {
        val w = cleanGray.cols(); val h = cleanGray.rows()
        val center = org.opencv.core.Rect((w * 0.35).toInt(), (h * 0.35).toInt(), max(1, (w * 0.3).toInt()), max(1, (h * 0.3).toInt()))
        val paper = Mat()
        Imgproc.threshold(cleanGray, paper, median(cleanGray, center) * 0.6, 255.0, Imgproc.THRESH_BINARY)
        if (sat != null) {
            // ink is colorful too: opening removes thin bright strokes from the color channel
            val s = Mat()
            Imgproc.GaussianBlur(sat, s, Size(5.0, 5.0), 0.0)
            Imgproc.morphologyEx(s, s, Imgproc.MORPH_OPEN, kernel, Point(-1.0, -1.0), 2)
            val ref = median(s, center)
            val sameColor = Mat()
            Core.inRange(s, Scalar(ref - 44), Scalar(ref + 44), sameColor)
            Core.bitwise_and(paper, sameColor, paper)
            s.release(); sameColor.release()
        }
        Core.bitwise_not(paper, paper)
        return paper
    }

    /** Median value of an 8-bit single-channel mat inside [area]. */
    private fun median(m: Mat, area: org.opencv.core.Rect): Double {
        val sub = m.submat(area)
        val c = sub.clone()
        sub.release()
        val bytes = ByteArray(c.total().toInt())
        c.get(0, 0, bytes)
        c.release()
        val hist = IntArray(256)
        for (v in bytes) hist[v.toInt() and 0xFF]++
        var acc = 0
        for (i in 0 until 256) { acc += hist[i]; if (acc * 2 >= bytes.size) return i.toDouble() }
        return 255.0
    }

    /** Live preview: brightness (Y plane) plus colorfulness from the U/V planes of a camera frame. */
    fun detectFrame(image: ImageProxy, prior: Quad? = null): Quad? {
        val iw = image.width; val ih = image.height
        val plane = image.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val full = Mat(ih, iw, CvType.CV_8UC1)
        val row = ByteArray(iw)
        for (y in 0 until ih) {
            buf.position(y * rowStride)
            buf.get(row, 0, iw)
            full.put(y, 0, row)
        }
        // colorfulness at half resolution: how far U and V are from neutral gray
        val cw = iw / 2; val chh = ih / 2
        val u = image.planes[1]; val v = image.planes[2]
        val chroma = ByteArray(cw * chh)
        for (y in 0 until chh) for (x in 0 until cw) {
            val du = abs((u.buffer.get(y * u.rowStride + x * u.pixelStride).toInt() and 0xFF) - 128)
            val dv = abs((v.buffer.get(y * v.rowStride + x * v.pixelStride).toInt() and 0xFF) - 128)
            chroma[y * cw + x] = min(255, max(du, dv) * 3).toByte()
        }
        val chromaMat = Mat(chh, cw, CvType.CV_8UC1).apply { put(0, 0, chroma) }
        val scale = 360.0 / max(iw, ih)
        val size = Size(iw * scale, ih * scale)
        val small = Mat()
        val smallSat = Mat()
        Imgproc.resize(full, small, size, 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.resize(chromaMat, smallSat, size, 0.0, 0.0, Imgproc.INTER_AREA)
        full.release(); chromaMat.release()
        for (m in listOf(small, smallSat)) when (image.imageInfo.rotationDegrees) {
            90 -> Core.rotate(m, m, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(m, m, Core.ROTATE_180)
            270 -> Core.rotate(m, m, Core.ROTATE_90_COUNTERCLOCKWISE)
        }
        return detect(small, smallSat, prior).also { small.release(); smallSat.release() }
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
