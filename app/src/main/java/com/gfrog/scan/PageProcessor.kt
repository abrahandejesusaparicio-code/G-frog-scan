package com.gfrog.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.ByteArrayOutputStream
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class PageFilter(val label: String) {
    ENHANCED("Magic"),
    ORIGINAL("Original"),
    GRAY("Gray"),
    BW("B&W"),
}

/** Turns a raw photo + corners + filter into a clean, flat page. */
object PageProcessor {

    /** Decodes a photo upright (EXIF rotation applied), long side at most ~[maxSide]. */
    fun loadUpright(path: String, maxSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        var bmp = requireNotNull(
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        ) { "Could not read photo" }
        val longSide = max(bmp.width, bmp.height)
        if (longSide > maxSide) {
            val s = maxSide.toFloat() / longSide
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true)
        }
        val degrees = when (
            runCatching { ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees != 0f) {
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
        }
        return bmp
    }

    /**
     * Finds the page in a photo file. Null when nothing page-like is found.
     * [hint] is the outline that was on screen when the photo was taken, if any.
     */
    fun detect(path: String, hint: Quad? = null): Quad? {
        val bmp = loadUpright(path, 500)
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        val rgb = Mat(); Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        val gray = Mat(); Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        val hsv = Mat(); Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV)
        val sat = Mat(); Core.extractChannel(hsv, sat, 1)
        return try {
            DocDetector.detect(gray, sat, hint)
        } finally {
            listOf(rgba, rgb, gray, hsv, sat).forEach { it.release() }
        }
    }

    fun render(page: Page, maxSide: Int): Bitmap {
        val src = loadUpright(page.src, maxSide)
        val rgba = Mat()
        Utils.bitmapToMat(src, rgba)
        val rgb = Mat(); Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        rgba.release()

        // 1. straighten
        val w = rgb.cols().toDouble(); val h = rgb.rows().toDouble()
        val p = page.quad.points.map { Point(it.x * w, it.y * h) }
        var outW = max(hypot(p[1].x - p[0].x, p[1].y - p[0].y), hypot(p[2].x - p[3].x, p[2].y - p[3].y))
        var outH = max(hypot(p[3].x - p[0].x, p[3].y - p[0].y), hypot(p[2].x - p[1].x, p[2].y - p[1].y))
        val cap = maxSide / max(outW, outH)
        if (cap < 1) { outW *= cap; outH *= cap }
        outW = max(outW, 8.0); outH = max(outH, 8.0)
        val from = MatOfPoint2f(*p.toTypedArray())
        val to = MatOfPoint2f(Point(0.0, 0.0), Point(outW, 0.0), Point(outW, outH), Point(0.0, outH))
        val m = Imgproc.getPerspectiveTransform(from, to)
        var img = Mat()
        Imgproc.warpPerspective(rgb, img, m, Size(outW, outH), Imgproc.INTER_CUBIC)
        listOf(rgb, from, to, m).forEach { it.release() }

        // 2. clean up
        img = when (page.filter) {
            PageFilter.ORIGINAL -> img
            PageFilter.ENHANCED -> scanLook(img).also { img.release() }
            PageFilter.GRAY -> {
                val gray = Mat(); Imgproc.cvtColor(img, gray, Imgproc.COLOR_RGB2GRAY)
                img.release()
                val out = scanLook(gray); gray.release()
                val color = Mat(); Imgproc.cvtColor(out, color, Imgproc.COLOR_GRAY2RGB)
                out.release(); color
            }
            PageFilter.BW -> {
                val gray = Mat(); Imgproc.cvtColor(img, gray, Imgproc.COLOR_RGB2GRAY)
                img.release()
                val flat = flatten(gray); gray.release()
                val out = Mat()
                // removes graph-paper grid lines, keeps handwriting
                Imgproc.GaussianBlur(flat, flat, Size(3.0, 3.0), 0.0)
                Imgproc.adaptiveThreshold(flat, out, 255.0, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY, 41, 25.0)
                flat.release()
                val color = Mat(); Imgproc.cvtColor(out, color, Imgproc.COLOR_GRAY2RGB)
                out.release(); color
            }
        }

        // 3. rotate
        when ((page.rotation % 360 + 360) % 360) {
            90 -> Core.rotate(img, img, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(img, img, Core.ROTATE_180)
            270 -> Core.rotate(img, img, Core.ROTATE_90_COUNTERCLOCKWISE)
        }

        val outRgba = Mat(); Imgproc.cvtColor(img, outRgba, Imgproc.COLOR_RGB2RGBA)
        img.release()
        val bmp = Bitmap.createBitmap(outRgba.cols(), outRgba.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(outRgba, bmp)
        outRgba.release()
        return bmp
    }

    fun renderJpeg(page: Page, maxSide: Int = 3000, quality: Int = 90): ByteArray {
        val bmp = render(page, maxSide)
        return ByteArrayOutputStream().use {
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, it)
            bmp.recycle()
            it.toByteArray()
        }
    }

    /**
     * The "Magic" look, tuned against CamScanner scans of real homework: lighting and shadows
     * divided out so the paper is pure white, then a tone curve that keeps grid lines light while
     * pushing pencil and pen to dark, crisp strokes. Works on color (ink keeps its color) or gray.
     */
    private fun scanLook(src: Mat): Mat {
        val flat = flatten(src)
        val gray = if (flat.channels() == 1) flat else Mat().also { Imgproc.cvtColor(flat, it, Imgproc.COLOR_RGB2GRAY) }
        // the darkest ink sets the black point, so faint pencil gets as dark as pen
        val black = percentile(gray, 0.005).coerceIn(60.0, 140.0)
        if (gray !== flat) gray.release()
        val white = 245.0
        val lut = Mat(1, 256, CvType.CV_8U)
        lut.put(0, 0, ByteArray(256) { i ->
            val t = ((i - black) / (white - black)).coerceIn(0.0, 1.0).pow(1.6)
            (t * 255).roundToInt().toByte()
        })
        val out = Mat()
        Core.LUT(flat, lut, out)
        if (flat.channels() == 3) {
            // The curve is steep, so the photo's faint color noise would turn gray grid lines into
            // pink/cyan specks: anything that's nearly colorless becomes plain gray. Colored ink stays.
            val ch = ArrayList<Mat>()
            Core.split(flat, ch)
            val hi = Mat(); val lo = Mat()
            Core.max(ch[0], ch[1], hi); Core.max(hi, ch[2], hi)
            Core.min(ch[0], ch[1], lo); Core.min(lo, ch[2], lo)
            Core.subtract(hi, lo, hi)
            Imgproc.GaussianBlur(hi, hi, Size(0.0, 0.0), 1.5)
            Imgproc.threshold(hi, hi, 27.0, 255.0, Imgproc.THRESH_BINARY_INV)
            val g = Mat()
            Imgproc.cvtColor(flat, g, Imgproc.COLOR_RGB2GRAY)
            Core.LUT(g, lut, g)
            Imgproc.cvtColor(g, lo, Imgproc.COLOR_GRAY2RGB)
            lo.copyTo(out, hi)
            (ch + listOf(hi, lo, g)).forEach { it.release() }
        }
        flat.release(); lut.release()
        // light sharpening
        val blur = Mat()
        Imgproc.GaussianBlur(out, blur, Size(0.0, 0.0), 1.2)
        Core.addWeighted(out, 1.5, blur, -0.5, 0.0, out)
        blur.release()
        return out
    }

    private fun percentile(gray: Mat, p: Double): Double {
        val hist = Mat()
        Imgproc.calcHist(listOf(gray), MatOfInt(0), Mat(), hist, MatOfInt(256), MatOfFloat(0f, 256f))
        val counts = FloatArray(256).also { hist.get(0, 0, it) }
        hist.release()
        val target = gray.total() * p
        var acc = 0.0
        for (i in 0 until 256) { acc += counts[i]; if (acc >= target) return i.toDouble() }
        return 255.0
    }

    /**
     * Divides out the lighting (shadows, uneven light) so paper becomes evenly white.
     * The paper's brightness is estimated on a small copy with the handwriting removed, then
     * scaled back up: fast even for 12 MP photos, and thick strokes don't fade.
     */
    private fun flatten(ch: Mat): Mat {
        val s = 640.0 / max(ch.cols(), ch.rows())
        val bg = Mat()
        if (s < 1) Imgproc.resize(ch, bg, Size(ch.cols() * s, ch.rows() * s), 0.0, 0.0, Imgproc.INTER_AREA) else ch.copyTo(bg)
        Imgproc.dilate(bg, bg, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)))
        Imgproc.medianBlur(bg, bg, 21)
        Imgproc.GaussianBlur(bg, bg, Size(0.0, 0.0), 3.0)
        Imgproc.resize(bg, bg, ch.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        val out = Mat()
        Core.divide(ch, bg, out, 255.0)
        bg.release()
        return out
    }
}
