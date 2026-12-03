package com.gfrog.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.ByteArrayOutputStream
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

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

    /** Finds the page in a photo file. Null when nothing page-like is found. */
    fun detect(path: String): Quad? {
        val bmp = loadUpright(path, 500)
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        val rgb = Mat(); Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        val gray = Mat(); Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        val hsv = Mat(); Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV)
        val sat = Mat(); Core.extractChannel(hsv, sat, 1)
        return try {
            DocDetector.detect(listOf(gray, sat))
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
            PageFilter.ENHANCED -> {
                val chans = ArrayList<Mat>()
                Core.split(img, chans)
                val flat = chans.map { flatten(it).also { _ -> it.release() } }
                val out = Mat(); Core.merge(flat, out)
                flat.forEach { it.release() }
                out.convertTo(out, -1, 1.25, -60.0) // whiter paper, darker ink
                img.release(); out
            }
            PageFilter.GRAY, PageFilter.BW -> {
                val gray = Mat(); Imgproc.cvtColor(img, gray, Imgproc.COLOR_RGB2GRAY)
                img.release()
                val flat = flatten(gray); gray.release()
                val out = Mat()
                if (page.filter == PageFilter.GRAY) {
                    flat.convertTo(out, -1, 1.25, -60.0)
                } else {
                    // removes graph-paper grid lines, keeps handwriting
                    Imgproc.GaussianBlur(flat, flat, Size(3.0, 3.0), 0.0)
                    Imgproc.adaptiveThreshold(flat, out, 255.0, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY, 41, 25.0)
                }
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

    /** Divides out the lighting (shadows, uneven light) so paper becomes evenly white. */
    private fun flatten(ch: Mat): Mat {
        var k = max(15, min(ch.cols(), ch.rows()) / 40)
        if (k % 2 == 0) k++
        val bg = Mat()
        Imgproc.dilate(ch, bg, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(7.0, 7.0)))
        Imgproc.medianBlur(bg, bg, k)
        val out = Mat()
        Core.divide(ch, bg, out, 255.0)
        bg.release()
        return out
    }
}
