package com.example.pdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.domain.DateUtils
import java.io.File
import java.io.FileOutputStream

object ReportPdfGenerator {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 32f
    private const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN
    private const val MAX_BODY_Y = PAGE_HEIGHT - 44f
    private const val FOOTER_Y = PAGE_HEIGHT - 24f

    data class ReportPdfSpec(
        val title: String,
        val subtitle: String,
        val summaryPairs: List<Pair<String, String>>,
        val columns: List<String>,
        val rows: List<List<String>>
    )

    private data class MeasuredGenericRow(
        val layouts: List<StaticLayout>,
        val height: Float
    )

    fun generateReportPdf(context: Context, spec: ReportPdfSpec): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(exportDir, "Medico_Report_${System.currentTimeMillis()}.pdf")

        val colCount = spec.columns.size.coerceAtLeast(1)
        val colWidth = CONTENT_WIDTH / colCount
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.6f
        }

        val measuredRows = spec.rows.map { row ->
            val layouts = (0 until colCount).map { idx ->
                val cellText = row.getOrElse(idx) { "" }
                val align = if (cellText.startsWith("₹") || cellText.startsWith("-₹")) {
                    Layout.Alignment.ALIGN_OPPOSITE
                } else {
                    Layout.Alignment.ALIGN_NORMAL
                }
                StaticLayout.Builder.obtain(
                    cellText,
                    0,
                    cellText.length,
                    bodyPaint,
                    (colWidth - 8f).toInt().coerceAtLeast(24)
                )
                    .setAlignment(align)
                    .setLineSpacing(0f, 1.15f)
                    .setIncludePad(false)
                    .build()
            }
            val h = (layouts.maxOfOrNull { it.height.toFloat() } ?: 14f) + 10f
            MeasuredGenericRow(layouts, h)
        }

        val page1Start = if (spec.summaryPairs.isNotEmpty()) 176f else 120f
        val nextStart = 112f
        val headerH = 24f
        val pages = mutableListOf<List<MeasuredGenericRow>>()
        var curr = mutableListOf<MeasuredGenericRow>()
        var y = page1Start + headerH

        measuredRows.forEach { m ->
            if (y + m.height > MAX_BODY_Y && curr.isNotEmpty()) {
                pages.add(curr)
                curr = mutableListOf()
                y = nextStart + headerH
            }
            curr.add(m)
            y += m.height
        }
        if (curr.isNotEmpty() || pages.isEmpty()) pages.add(curr)

        val totalPages = pages.size
        val pdfDocument = PdfDocument()
        try {
            pages.forEachIndexed { idx, pRows ->
                val pageNo = idx + 1
                val page = pdfDocument.startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNo).create()
                )
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                drawHeader(canvas, spec, pageNo == 1)
                var rowY = if (pageNo == 1) page1Start else nextStart
                drawTableHeader(canvas, spec.columns, colWidth, rowY)
                rowY += headerH

                pRows.forEachIndexed { rIdx, mRow ->
                    if (rIdx % 2 == 1) {
                        val zebra = Paint().apply { color = Color.parseColor("#F8FAFC") }
                        canvas.drawRect(MARGIN, rowY, PAGE_WIDTH - MARGIN, rowY + mRow.height, zebra)
                    }
                    var x = MARGIN
                    mRow.layouts.forEach { layout ->
                        canvas.save()
                        canvas.translate(x + 4f, rowY + 5f)
                        layout.draw(canvas)
                        canvas.restore()
                        x += colWidth
                    }
                    val line = Paint().apply {
                        color = Color.parseColor("#CBD5E1")
                        strokeWidth = 0.6f
                    }
                    canvas.drawLine(MARGIN, rowY + mRow.height, PAGE_WIDTH - MARGIN, rowY + mRow.height, line)
                    rowY += mRow.height
                }

                val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#64748B")
                    textSize = 8.2f
                }
                canvas.drawText("Medico Ultrasound — Generated ${DateUtils.formatDisplayDate(DateUtils.todayIso())}", MARGIN, FOOTER_Y, footerPaint)
                footerPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText("Page $pageNo of $totalPages", PAGE_WIDTH - MARGIN, FOOTER_Y, footerPaint)
                pdfDocument.finishPage(page)
            }
            FileOutputStream(file).use { pdfDocument.writeTo(it) }
        } finally {
            pdfDocument.close()
        }
        return file
    }

    private fun drawHeader(canvas: Canvas, spec: ReportPdfSpec, isFirstPage: Boolean) {
        val bannerPaint = Paint().apply { color = Color.parseColor("#0B4F6C") }
        canvas.drawRect(MARGIN, 24f, PAGE_WIDTH - MARGIN, 68f, bannerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 14.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D2F1FC")
            textSize = 9.5f
        }
        canvas.drawText("MEDICO ULTRASOUND — ${spec.title}", MARGIN + 12f, 44f, titlePaint)
        canvas.drawText(spec.subtitle, MARGIN + 12f, 59f, subPaint)

        if (isFirstPage && spec.summaryPairs.isNotEmpty()) {
            val count = spec.summaryPairs.size.coerceAtMost(4)
            val gap = 8f
            val boxW = (CONTENT_WIDTH - gap * (count - 1)) / count
            val boxBg = Paint().apply { color = Color.parseColor("#F1F5F9") }
            val boxBorder = Paint().apply {
                color = Color.parseColor("#CBD5E1")
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }
            val kPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                textSize = 8f
            }
            val vPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 10.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            spec.summaryPairs.take(4).forEachIndexed { idx, (k, v) ->
                val x = MARGIN + idx * (boxW + gap)
                canvas.drawRoundRect(x, 84f, x + boxW, 134f, 6f, 6f, boxBg)
                canvas.drawRoundRect(x, 84f, x + boxW, 134f, 6f, 6f, boxBorder)
                canvas.drawText(k, x + 8f, 101f, kPaint)
                canvas.drawText(v, x + 8f, 121f, vPaint)
            }
        }
    }

    private fun drawTableHeader(canvas: Canvas, cols: List<String>, colWidth: Float, y: Float) {
        val bg = Paint().apply { color = Color.parseColor("#E2E8F0") }
        val border = Paint().apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 24f, bg)
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 24f, border)
        var x = MARGIN
        cols.forEach { col ->
            canvas.drawText(col, x + 4f, y + 15f, textPaint)
            x += colWidth
        }
    }
}
