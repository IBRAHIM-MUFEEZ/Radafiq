package com.radafiq.data.backup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.WindowManager
import androidx.core.content.FileProvider
import com.radafiq.data.models.CustomerSettlementEntry
import com.radafiq.data.models.CustomerSummary
import com.radafiq.data.models.CustomerTransaction
import com.radafiq.data.models.SavingsEntry
import com.radafiq.data.models.SavingsType
import com.radafiq.ui.formatDisplayDate
import com.radafiq.ui.formatMoney
import java.io.File
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil

internal data class StatementImageViewport(val width: Int, val height: Int, val density: Float) {
    companion object {
        fun from(context: Context): StatementImageViewport {
            val metrics = context.resources.displayMetrics
            val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.bounds
            } else null
            return StatementImageViewport(bounds?.width() ?: metrics.widthPixels, bounds?.height() ?: metrics.heightPixels, metrics.density)
        }
    }
}

internal class StatementImageRenderer(
    private val context: Context,
    private val style: StatementStyle,
    private val viewport: StatementImageViewport
) {
    private val scale = minOf(viewport.density, viewport.width / 280f, viewport.height / 310f)
    private val width = viewport.width / scale
    private val height = viewport.height / scale
    private val edge = 16f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    suspend fun render(
        customer: CustomerSummary,
        rows: List<StatementRow>,
        includeSettled: Boolean,
        installments: List<CustomerTransaction>,
        history: List<CustomerSettlementEntry>,
        savings: List<SavingsEntry>
    ): List<Uri> {
        val folder = File(context.cacheDir, "statements")
        check(folder.isDirectory || folder.mkdirs() || folder.isDirectory)
        val firstFile = File.createTempFile("statement_", ".png", folder)
        val files = mutableListOf<File>()
        var bitmap: Bitmap? = null
        lateinit var canvas: Canvas
        var y = 0f
        var section = ""
        val transactionHeading = if (includeSettled) "All transactions" else "Unsettled transactions"

        fun newPage(): Canvas {
            val page = Bitmap.createBitmap(viewport.width, viewport.height, Bitmap.Config.ARGB_8888)
            bitmap = page
            page.eraseColor(style.background)
            return Canvas(page).apply {
                scale(scale, scale)
                text(this, customer.name, edge, 14f, width - edge * 2, 22f, style.text, style.headline)
                text(this, "Balance ${formatMoney(rows.lastOrNull()?.runningBalance ?: 0.0)}",
                    edge, 43f, width - edge * 2, 13f, style.mutedText, style.body)
                line(this, 68f)
                y = 80f
            }
        }
        fun savePage() {
            val page = checkNotNull(bitmap)
            val pageNumber = files.size + 1
            val footerHeight = 22f
            val footerTop = minOf(y, height - footerHeight)
            val imageHeight = ceil((footerTop + footerHeight) * scale).toInt().coerceAtMost(page.height)
            text(canvas, pageNumber.toString(), edge, footerTop, width - edge * 2,
                11f, style.mutedText, style.body, alignRight = true)
            val file = File(folder, "${firstFile.nameWithoutExtension}_page-${pageNumber.toString().padStart(3, '0')}.png")
            files.add(file)
            val image = if (imageHeight == page.height) page else Bitmap.createBitmap(page, 0, 0, page.width, imageHeight)
            try {
                file.outputStream().use { stream ->
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Could not save statement image." }
                }
            } finally {
                if (image !== page) image.recycle()
            }
            page.recycle()
            bitmap = null
        }
        fun heading() {
            text(canvas, section, edge, y, width - edge * 2, 14f, style.text, style.emphasis)
            y += 27f
        }
        fun beginSection(label: String) {
            if (y + 118f > height - 26f) {
                savePage()
                canvas = newPage()
            }
            section = label
            heading()
        }
        fun entry(name: String, detail: String, amount: String, status: String, accent: Int, date: String = "") {
            if (y + 76f > height - 26f) {
                savePage()
                canvas = newPage()
                if (section != transactionHeading) heading()
            }
            val valueWidth = (width - 2 * edge) * 0.44f
            val labelWidth = width - 2 * edge - valueWidth - 16f
            val left = edge + 10f
            val right = width - edge - valueWidth
            paint.color = accent
            canvas.drawRoundRect(edge, y + 3f, edge + 4f, y + 50f, 2f, 2f, paint)
            text(canvas, name, left, y, labelWidth, 14f, style.text, style.emphasis, lines = 2)
            text(canvas, detail, left, y + 36f, labelWidth, 11f, style.mutedText, style.body, lines = 2)
            text(canvas, amount, right, y, valueWidth, 14f, accent, style.emphasis, alignRight = true)
            text(canvas, status, right, y + 24f, valueWidth, 11f, style.mutedText, style.body, lines = 2, alignRight = true)
            if (date.isNotBlank()) {
                text(canvas, formatDisplayDate(date), right, y + 50f, valueWidth, 11f, style.mutedText, style.body, alignRight = true)
            }
            y += 70f
            line(canvas, y)
            y += 6f
        }

        try {
            canvas = newPage()
            val total = rows.sumOf { it.amount }
            val due = rows.lastOrNull()?.runningBalance ?: 0.0
            val metrics = listOf("Used" to total, "Paid" to (total - due), "Due" to due)
            val metricWidth = (width - 2 * edge - 16f) / 3
            metrics.forEachIndexed { index, (label, amount) ->
                val x = edge + (metricWidth + 8f) * index
                paint.color = style.raisedSurface
                canvas.drawRoundRect(x, y, x + metricWidth, y + 58f, 8f, 8f, paint)
                text(canvas, label, x + 6f, y + 8f, metricWidth - 12f, 11f, style.mutedText, style.body)
                text(canvas, formatMoney(amount), x + 6f, y + 26f, metricWidth - 12f, 13f, style.text, style.emphasis, lines = 2)
            }
            y += 72f
            if (rows.isNotEmpty()) beginSection(transactionHeading)
            for (row in rows) {
                coroutineContext.ensureActive()
                val transaction = row.transactions.first()
                val settled = row.transactions.all { it.isSettled }
                val payment = when {
                    settled -> "Paid and cleared"
                    row.transactions.any { it.isSettled || it.partialPaidAmount > 0.0 } -> "Partially paid"
                    else -> "Pending collection"
                }
                val details = if (row.transactions.size > 1) "${row.transactions.size} split entries · $payment" else payment
                entry(transaction.name, details, formatMoney(row.amount),
                    "Bal. ${formatMoney(row.runningBalance)}", style.primary, transaction.transactionDate)
            }
            if (rows.isEmpty()) beginSection("No transactions")
            if (installments.isNotEmpty()) {
                beginSection("EMI schedule")
                for (installment in installments) {
                    coroutineContext.ensureActive()
                    entry(installment.name, "", formatMoney(installment.amount),
                        installment.dueDate.takeIf { it.isNotBlank() }?.let { "Due ${formatDisplayDate(it)}" }.orEmpty(),
                        style.primary)
                }
            }
            if (history.isNotEmpty()) {
                beginSection("Settlement history")
                for (event in history) {
                    coroutineContext.ensureActive()
                    entry(event.transactionName, event.label, formatMoney(event.amount), formatDisplayDate(event.date), style.secondary)
                }
            }
            if (savings.isNotEmpty()) {
                beginSection("Savings")
                for (saving in savings) {
                    coroutineContext.ensureActive()
                    val deposit = saving.type == SavingsType.DEPOSIT
                    entry(if (deposit) "Deposit" else "Withdrawal", saving.note,
                        formatMoney(saving.amount), formatDisplayDate(saving.date), if (deposit) style.primary else style.warning)
                }
            }
            savePage()
            return files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) }
        } catch (failure: Throwable) {
            files.forEach { it.delete() }
            throw failure
        } finally {
            bitmap?.recycle()
            firstFile.delete()
        }
    }

    private fun text(
        canvas: Canvas, value: String, x: Float, y: Float, width: Float, size: Float,
        color: Int, font: Typeface, lines: Int = 1, alignRight: Boolean = false
    ) {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = font
            this.color = color
        }
        val layout = StaticLayout.Builder.obtain(value, 0, value.length, textPaint, width.toInt().coerceAtLeast(1))
            .setIncludePad(false)
            .setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setAlignment(if (alignRight) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun line(canvas: Canvas, y: Float) {
        paint.color = style.outline
        canvas.drawLine(edge, y, width - edge, y, paint)
    }
}
