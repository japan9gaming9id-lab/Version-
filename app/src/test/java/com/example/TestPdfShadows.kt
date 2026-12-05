package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import java.io.FileInputStream
import java.io.OutputStream

@Implements(PdfDocument::class)
class ShadowPdfDocumentCompat {
    private val finishedPages = mutableListOf<PdfDocument.PageInfo>()
    private var currentPage: PdfDocument.Page? = null
    private var closed = false

    @Implementation
    protected fun __constructor__() {
        closed = false
    }

    @Implementation
    protected fun startPage(pageInfo: PdfDocument.PageInfo?): PdfDocument.Page {
        check(!closed) { "document is closed!" }
        check(currentPage == null) { "current page not finished" }
        requireNotNull(pageInfo) { "page cannot be null" }
        val bitmap = Bitmap.createBitmap(
            pageInfo.pageWidth.coerceAtLeast(1),
            pageInfo.pageHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        val page = ReflectionHelpers.callConstructor(
            PdfDocument.Page::class.java,
            ReflectionHelpers.ClassParameter.from(Canvas::class.java, canvas),
            ReflectionHelpers.ClassParameter.from(PdfDocument.PageInfo::class.java, pageInfo)
        )
        currentPage = page
        return page
    }

    @Implementation
    protected fun finishPage(page: PdfDocument.Page?) {
        check(!closed) { "document is closed!" }
        requireNotNull(page) { "page cannot be null" }
        check(currentPage === page) { "invalid page" }
        finishedPages.add(page.info)
        currentPage = null
    }

    @Implementation
    protected fun getPages(): List<PdfDocument.PageInfo> = finishedPages.toList()

    @Implementation
    protected fun writeTo(out: OutputStream) {
        check(!closed) { "document is closed!" }
        check(currentPage == null) { "current page not finished" }
        val body = buildString {
            append("%PDF-1.4\n")
            append("%PAGES=${finishedPages.size}\n")
            finishedPages.forEachIndexed { idx, info ->
                append("${idx + 1} 0 obj << /Type /Page /MediaBox [0 0 ${info.pageWidth} ${info.pageHeight}] >> endobj\n")
            }
            append("%%EOF\n")
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        if (bytes.size < 128) {
            out.write(bytes)
            out.write(("%".repeat(128 - bytes.size) + "\n").toByteArray(Charsets.UTF_8))
        } else {
            out.write(bytes)
        }
    }

    @Implementation
    protected fun close() {
        closed = true
    }
}

@Implements(PdfRenderer::class)
class ShadowPdfRendererCompat {
    private var count: Int = 1

    @Implementation
    protected fun __constructor__(input: ParcelFileDescriptor) {
        val text = input.dup().use { dup ->
            FileInputStream(dup.fileDescriptor).bufferedReader().readText()
        }
        val match = Regex("""%PAGES=(\d+)""").find(text)
        count = match?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Regex("""/Type /Page\b""").findAll(text).count().coerceAtLeast(1)
    }

    @Implementation
    protected fun getPageCount(): Int = count

    @Implementation
    protected fun close() {}
}
