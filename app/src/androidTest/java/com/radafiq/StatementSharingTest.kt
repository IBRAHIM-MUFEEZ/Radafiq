package com.radafiq

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.radafiq.data.backup.StatementFormat
import com.radafiq.data.backup.StatementGenerator
import com.radafiq.data.backup.StatementStyle
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.CustomerSummary
import com.radafiq.data.models.CustomerTransaction
import com.radafiq.data.models.SavingsEntry
import com.radafiq.data.models.SavingsType
import com.radafiq.ui.statementShareIntent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatementSharingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun sharesOneLosslessLightPageThroughTheAndroidSharesheet() {
        runBlocking {
            val pages = generator(Color.WHITE, Color.BLACK).generateStatement(
                customer = customer(),
                format = StatementFormat.PNG
            ).getOrThrow()

            try {
                val page = pages.single()
                val intent = statementShareIntent(StatementFormat.PNG, pages)
                assertEquals(Intent.ACTION_SEND, intent.action)
                assertEquals(page, IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                assertReadGrant(intent, pages)
                assertImage(page, Color.WHITE)
            } finally {
                pages.forEach(::deleteExport)
            }
        }
    }

    @Test
    fun sharesEveryDarkPageInPdfOrderIncludingLongEmiAndSavingsSections() {
        runBlocking {
            val generator = generator(Color.BLACK, Color.WHITE)
            val customer = customer(includeLongSections = true)
            val pdf = generator.generateStatement(customer).getOrThrow().single()
            try {
                val images = generator.generateStatement(customer, format = StatementFormat.PNG).getOrThrow()
                try {
                    val descriptor = requireNotNull(context.contentResolver.openFileDescriptor(pdf, "r"))
                    PdfRenderer(descriptor).use { renderer ->
                        assertTrue(renderer.pageCount >= 4)
                        assertEquals(renderer.pageCount, images.size)
                    }
                    assertEquals("application/pdf", context.contentResolver.getType(pdf))
                    assertEquals(
                        Intent.ACTION_SEND,
                        statementShareIntent(StatementFormat.PDF, listOf(pdf)).action
                    )
                    val intent = statementShareIntent(StatementFormat.PNG, images)
                    assertEquals(Intent.ACTION_SEND_MULTIPLE, intent.action)
                    assertEquals(
                        images,
                        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    )
                    assertReadGrant(intent, images)
                    images.forEachIndexed { index, image ->
                        val number = (index + 1).toString().padStart(images.size.toString().length, '0')
                        assertTrue(image.lastPathSegment.orEmpty().endsWith("_page-$number.png"))
                        assertEquals("image/png", context.contentResolver.getType(image))
                    }
                    assertImage(images.first(), Color.BLACK)
                    assertImage(images.last(), Color.BLACK)
                } finally {
                    images.forEach(::deleteExport)
                }
            } finally {
                deleteExport(pdf)
            }
        }
    }

    private fun assertReadGrant(intent: Intent, pages: List<Uri>) {
        assertEquals("image/png", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val clip = requireNotNull(intent.clipData)
        assertEquals(pages, List(clip.itemCount) { clip.getItemAt(it).uri })
    }

    private fun assertImage(uri: Uri, background: Int) {
        assertEquals("image/png", context.contentResolver.getType(uri))
        val image = requireNotNull(context.contentResolver.openInputStream(uri)).use {
            requireNotNull(BitmapFactory.decodeStream(it))
        }
        try {
            assertEquals(1785, image.width)
            assertEquals(2526, image.height)
            assertEquals(background, image.getPixel(15, 15))
            val hasContent = (120 until image.height - 120 step 12).any { y ->
                (360 until image.width - 120 step 12).any { x -> image.getPixel(x, y) != background }
            }
            assertTrue(hasContent)
        } finally {
            image.recycle()
        }
    }

    private fun deleteExport(uri: Uri) {
        context.contentResolver.delete(uri, null, null)
    }

    private fun generator(background: Int, foreground: Int) = StatementGenerator(
        context,
        StatementStyle(
            background = background,
            surface = background,
            raisedSurface = background,
            text = foreground,
            mutedText = foreground,
            outline = foreground,
            primary = foreground,
            secondary = foreground,
            warning = foreground,
            error = foreground,
            body = Typeface.DEFAULT,
            emphasis = Typeface.DEFAULT_BOLD,
            headline = Typeface.DEFAULT
        )
    )

    private fun customer(includeLongSections: Boolean = false): CustomerSummary {
        val installments = if (includeLongSections) {
            (0 until 26).map { index ->
                CustomerTransaction(
                    id = "installment-$index",
                    customerId = "fixture",
                    name = "Sample installment",
                    accountId = "card",
                    accountName = "Card",
                    accountKind = AccountKind.CREDIT_CARD,
                    amount = 100.0,
                    _transactionDate = "2026-01-10",
                    emiGroupId = "fixture-installments",
                    emiIndex = index,
                    emiTotal = 26
                )
            }
        } else emptyList()
        val savings = if (includeLongSections) {
            (1..30).map { index ->
                SavingsEntry(
                    id = "saving-$index",
                    customerId = "fixture",
                    customerName = "Statement Fixture",
                    amount = 10.0,
                    type = SavingsType.DEPOSIT,
                    date = "2026-01-10"
                )
            }
        } else emptyList()
        return CustomerSummary(
            id = "fixture",
            name = "Statement Fixture",
            totalAmount = installments.sumOf { it.amount },
            creditDueAmount = 0.0,
            manualPaidAmount = 0.0,
            settledTransactionAmount = 0.0,
            partialPaidAmount = 0.0,
            balance = installments.sumOf { it.amount },
            transactions = installments,
            savingsEntries = savings
        )
    }
}
