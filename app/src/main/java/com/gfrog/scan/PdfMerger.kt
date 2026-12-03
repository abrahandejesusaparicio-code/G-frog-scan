package com.gfrog.scan

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import java.io.File

/** Joins PDFs without re-compressing the page images. */
object PdfMerger {
    fun merge(inputs: List<File>, output: File) {
        val tmp = File(output.parentFile, output.name + ".tmp")
        PDFMergerUtility().apply {
            inputs.forEach { addSource(it) }
            destinationFileName = tmp.path
        }.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
        if (!tmp.renameTo(output)) {
            tmp.copyTo(output, overwrite = true)
            tmp.delete()
        }
    }
}
