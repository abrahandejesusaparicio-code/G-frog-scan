package com.gfrog.scan

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ScanDoc(
    val file: File,
    val pageCount: Int,
) {
    val name: String get() = file.nameWithoutExtension
    val modified: Long get() = file.lastModified()
    val sizeBytes: Long get() = file.length()
}

enum class ImageFormat(val ext: String, val mime: String) {
    JPG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
}

/**
 * Keeps every scan as a PDF in the app's private storage (filesDir/scans).
 * Nothing leaves the phone unless you share or export it.
 */
class ScanStore(private val context: Context) {

    private val scansDir = File(context.filesDir, "scans").apply { mkdirs() }
    private val thumbsDir = File(context.cacheDir, "thumbs").apply { mkdirs() }

    fun list(): List<ScanDoc> =
        scansDir.listFiles { f -> f.extension.equals("pdf", ignoreCase = true) }
            .orEmpty()
            .sortedByDescending { it.lastModified() }
            .map { ScanDoc(it, pageCount(it)) }

    /**
     * Builds one PDF from the pages, in order. Each page image is embedded as-is
     * (JPEG), so the file stays small. Returns the new file.
     */
    fun savePdf(pages: List<Page>, baseName: String, progress: (Int) -> Unit = {}): File {
        val target = uniqueFile(sanitize(baseName))
        writePdf(pages, target, progress)
        return target
    }

    /** Adds the pages to the end of an existing scan. */
    fun appendPages(doc: ScanDoc, pages: List<Page>, progress: (Int) -> Unit = {}) {
        val tmp = File(context.cacheDir, "append-${System.nanoTime()}.pdf")
        try {
            writePdf(pages, tmp, progress)
            PdfMerger.merge(listOf(doc.file, tmp), doc.file)
        } finally {
            tmp.delete()
        }
    }

    private fun writePdf(pages: List<Page>, target: File, progress: (Int) -> Unit) {
        val tmp = File(target.parentFile, target.name + ".part")
        PDDocument().use { pdf ->
            pages.forEachIndexed { i, page ->
                val jpeg = PageProcessor.renderJpeg(page)
                val image = JPEGFactory.createFromByteArray(pdf, jpeg)
                // A4 width; height follows the page's own proportions
                val w = PDRectangle.A4.width
                val h = w * image.height / image.width
                val pdPage = PDPage(PDRectangle(w, h))
                pdf.addPage(pdPage)
                PDPageContentStream(pdf, pdPage).use { it.drawImage(image, 0f, 0f, w, h) }
                progress(i + 1)
            }
            pdf.save(tmp)
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * Saves the pages as separate images in the phone's gallery, under
     * Pictures/G-frog Scan/<name>/, numbered in order. Returns the folder.
     */
    fun saveImages(pages: List<Page>, baseName: String, format: ImageFormat, progress: (Int) -> Unit = {}): String {
        val name = sanitize(baseName)
        val folder = "Pictures/G-frog Scan/$name"
        val resolver = context.contentResolver
        val digits = maxOf(2, pages.size.toString().length)
        pages.forEachIndexed { i, page ->
            val number = (i + 1).toString().padStart(digits, '0')
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "$name - $number.${format.ext}")
                put(MediaStore.Images.Media.MIME_TYPE, format.mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, folder)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val dest = requireNotNull(
                resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ) { "Could not create image in gallery" }
            try {
                resolver.openOutputStream(dest).use { out ->
                    requireNotNull(out)
                    when (format) {
                        ImageFormat.JPG -> out.write(PageProcessor.renderJpeg(page, quality = 92))
                        ImageFormat.PNG -> {
                            val bmp = PageProcessor.render(page, 3000)
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                            bmp.recycle()
                        }
                    }
                }
                resolver.update(dest, ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }, null, null)
            } catch (e: Exception) {
                resolver.delete(dest, null, null)
                throw e
            }
            progress(i + 1)
        }
        return folder
    }

    fun rename(doc: ScanDoc, newName: String): File {
        val clean = sanitize(newName)
        if (clean == doc.name) return doc.file
        val target = uniqueFile(clean)
        doc.file.renameTo(target)
        return target
    }

    fun delete(doc: ScanDoc) {
        doc.file.delete()
        thumbsDir.listFiles { f -> f.name.startsWith(doc.name + "@") }?.forEach { it.delete() }
    }

    /** Copies a scan to a location the user picked (Downloads, Drive, SD card...). */
    fun exportTo(doc: ScanDoc, dest: Uri) {
        context.contentResolver.openOutputStream(dest, "wt").use { out ->
            requireNotNull(out) { "Could not write to the chosen location" }
            doc.file.inputStream().use { it.copyTo(out) }
        }
    }

    /** First-page preview, cached on disk keyed by file name + modification time. */
    fun thumbnail(doc: ScanDoc, widthPx: Int = 360): Bitmap? {
        val cached = File(thumbsDir, "${doc.name}@${doc.modified}.jpg")
        if (cached.exists()) return BitmapFactory.decodeFile(cached.path)
        return runCatching {
            ParcelFileDescriptor.open(doc.file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    renderer.openPage(0).use { page ->
                        val h = (widthPx.toFloat() * page.height / page.width).toInt()
                        val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        thumbsDir.listFiles { f -> f.name.startsWith(doc.name + "@") }
                            ?.forEach { it.delete() }
                        cached.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                        bmp
                    }
                }
            }
        }.getOrNull()
    }

    private fun pageCount(file: File): Int = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { it.pageCount }
        }
    }.getOrDefault(0)

    private fun uniqueFile(base: String): File {
        var f = File(scansDir, "$base.pdf")
        var i = 2
        while (f.exists()) f = File(scansDir, "$base ($i).pdf").also { i++ }
        return f
    }

    private fun sanitize(name: String): String =
        name.trim().replace(Regex("[\\\\/:*?\"<>|@]"), "_").ifBlank { defaultName() }.take(80)

    companion object {
        fun defaultName(): String =
            "Scan " + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.getDefault()).format(Date())
    }
}
