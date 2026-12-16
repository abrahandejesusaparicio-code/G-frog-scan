package com.gfrog.scan

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File

data class Page(
    val id: Long,
    val src: String,
    val quad: Quad,
    val filter: PageFilter = PageFilter.ENHANCED,
    val rotation: Int = 0,
    /** false when no page edges were found and the whole photo is used. */
    val detected: Boolean = true,
)

/**
 * The pages being scanned right now, in the order they were taken.
 * Lives until you save or discard; going camera → review → camera keeps everything.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanSession(app: Application) : AndroidViewModel(app) {

    val pages = mutableStateListOf<Page>()

    /** Set when adding pages to an existing PDF (its file path). */
    var appendTo by mutableStateOf<String?>(null)

    private val dir = File(app.cacheDir, "session").apply { mkdirs() }
    private var nextId = System.currentTimeMillis()
    private val previews = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Processing runs at most two pages at a time to keep memory in check. */
    private val worker = Dispatchers.Default.limitedParallelism(2)

    val isEmpty get() = pages.isEmpty()

    fun newPhotoFile(): File = File(dir, "p${nextId++}.jpg")

    /**
     * [shownOutline] is the page outline that was on screen when the shutter was pressed. It steers
     * detection on the full photo, and is used as-is if the photo itself gives nothing better.
     */
    suspend fun addPhoto(file: File, shownOutline: Quad? = null) {
        val quad = withContext(worker) {
            runCatching { PageProcessor.detect(file.path, shownOutline) }
                .onFailure { android.util.Log.w("GFrog", "page detection failed", it) }.getOrNull()
        }
            ?: shownOutline
        pages += Page(id = nextId++, src = file.path, quad = quad ?: Quad.FULL, detected = quad != null)
    }

    suspend fun importFromGallery(uris: List<Uri>) {
        val resolver = getApplication<Application>().contentResolver
        for (uri in uris) {
            val file = newPhotoFile()
            withContext(Dispatchers.IO) {
                resolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
            }
            if (file.length() > 0) addPhoto(file)
        }
    }

    fun update(page: Page) {
        val i = pages.indexOfFirst { it.id == page.id }
        if (i >= 0) pages[i] = page
    }

    fun remove(page: Page) {
        pages.removeAll { it.id == page.id }
        File(page.src).delete()
    }

    fun move(page: Page, by: Int) {
        val i = pages.indexOfFirst { it.id == page.id }
        val j = i + by
        if (i < 0 || j !in pages.indices) return
        pages.removeAt(i)
        pages.add(j, page)
    }

    suspend fun redetect(page: Page): Page {
        val quad = withContext(worker) { runCatching { PageProcessor.detect(page.src) }.getOrNull() }
        return page.copy(quad = quad ?: Quad.FULL, detected = quad != null)
    }

    /** Cleaned-up preview of a page, cached. */
    suspend fun preview(page: Page, maxSide: Int): Bitmap? {
        val key = "${page.id}|${page.quad}|${page.filter}|${page.rotation}|$maxSide"
        previews.get(key)?.let { return it }
        return withContext(worker) {
            runCatching { PageProcessor.render(page, maxSide) }.getOrNull()?.also { previews.put(key, it) }
        }
    }

    /** The untouched photo, upright, for the crop editor. */
    suspend fun original(page: Page, maxSide: Int): Bitmap? {
        val key = "orig|${page.src}|$maxSide"
        previews.get(key)?.let { return it }
        return withContext(worker) {
            runCatching { PageProcessor.loadUpright(page.src, maxSide) }.getOrNull()?.also { previews.put(key, it) }
        }
    }

    fun clear() {
        pages.clear()
        appendTo = null
        previews.evictAll()
        dir.listFiles()?.forEach { it.delete() }
    }
}
