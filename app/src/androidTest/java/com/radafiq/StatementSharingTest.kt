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
import com.radafiq.data.backup.StatementImageViewport
import com.radafiq.data.backup.StatementStyle
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.CustomerSettlementEntry
import com.radafiq.data.models.CustomerSummary
import com.radafiq.data.models.CustomerTransaction
import com.radafiq.data.models.LedgerAction
import com.radafiq.data.models.LedgerActivity
import com.radafiq.data.models.LedgerChange
import com.radafiq.data.models.SavingsEntry
import com.radafiq.data.models.SavingsType
import com.radafiq.data.models.SettlementHistoryEntry
import com.radafiq.ui.statementShareIntent
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatementSharingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun activityLogExportsAllPagesAsOneShareablePdf() = runBlocking {
        val entries = (1..13).map {
            LedgerActivity(
                id = "$it", action = LedgerAction.TRANSACTION_EDITED, customerName = "Meera",
                transactionName = "Purchase $it", amount = 125.0, transactionCount = 1,
                occurredAt = Instant.parse("2026-12-24T06:31:15Z"),
                changes = listOf(LedgerChange("Amount", "₹125.00", "₹145.00"))
            )
        }
        val pages = generator(Color.BLACK, Color.WHITE).generateActivityLog(entries, ZoneOffset.UTC).getOrThrow()
        val uri = pages.single()
        try {
            val intent = statementShareIntent(StatementFormat.PDF, pages)
            assertEquals("application/pdf", intent.type)
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            val descriptor = requireNotNull(context.contentResolver.openFileDescriptor(uri, "r"))
            PdfRenderer(descriptor).use { assertEquals(2, it.pageCount) }
            saveFixture(uri, "activity-edit.pdf")
        } finally {
            deleteExport(uri)
        }
    }

    @Test
    fun activityLogExportsTransferDetailsInThePdf() = runBlocking {
        val entry = LedgerActivity(
            id = "transfer", action = LedgerAction.TRANSACTION_TRANSFERRED, customerName = "Ravi",
            transactionName = "Transfer fixture", amount = 2500.0, transactionCount = 2,
            occurredAt = Instant.parse("2026-12-24T06:31:15Z"),
            fromCustomerName = "Meera", toCustomerName = "Ravi"
        )
        val uri = generator(Color.BLACK, Color.WHITE).generateActivityLog(listOf(entry), ZoneOffset.UTC).getOrThrow().single()
        try {
            val descriptor = requireNotNull(context.contentResolver.openFileDescriptor(uri, "r"))
            PdfRenderer(descriptor).use { assertEquals(1, it.pageCount) }
            saveFixture(uri, "activity-transfer.pdf")
        } finally {
            deleteExport(uri)
        }
    }

    @Test
    fun sharesOneLosslessLightPageThroughTheAndroidSharesheet() {
        runBlocking {
            val pages = generator(Color.WHITE, Color.BLACK).generateStatement(
                customer = customer(),
                format = StatementFormat.PNG,
                includeSettled = false
            ).getOrThrow()

            try {
                val page = pages.single()
                val intent = statementShareIntent(StatementFormat.PNG, pages)
                assertEquals(Intent.ACTION_SEND, intent.action)
                assertEquals(page, IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                assertReadGrant(intent, pages)
                assertImage(page, Color.WHITE)
                saveFixture(page, "statement-light.png")
            } finally {
                pages.forEach(::deleteExport)
            }
        }
    }

    @Test
    fun sharesEveryDarkScreenInOrderIncludingLongEmiAndSavingsSections() {
        runBlocking {
            val generator = generator(Color.BLACK, Color.WHITE)
            val customer = customer(includeLongSections = true)
            val pdf = generator.generateStatement(customer).getOrThrow().single()
            try {
                val images = generator.generateStatement(customer, format = StatementFormat.PNG).getOrThrow()
                try {
                    assertTrue(images.size >= 4)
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
                        val number = (index + 1).toString().padStart(3, '0')
                        assertTrue(image.lastPathSegment.orEmpty().endsWith("_page-$number.png"))
                        assertEquals("image/png", context.contentResolver.getType(image))
                    }
                    assertImage(images.first(), Color.BLACK)
                    assertImage(images.last(), Color.BLACK)
                    saveFixture(images.first(), "statement-dark.png")
                } finally {
                    images.forEach(::deleteExport)
                }
            } finally {
                deleteExport(pdf)
            }
        }
    }

    @Test
    fun imageHeightGrowsWithTheNumberOfTransactions() = runBlocking {
        val customer = customer()
        val viewport = StatementImageViewport(width = 1080, height = 2400, density = 3f)
        for ((theme, background, foreground) in listOf(
            Triple("light", Color.WHITE, Color.BLACK),
            Triple("dark", Color.BLACK, Color.WHITE)
        )) {
            val generator = generator(background, foreground)
            val heights = (0..2).map { count ->
                val page = generator.generateStatement(
                    customer.copy(transactions = customer.transactions.take(count)),
                    format = StatementFormat.PNG,
                    imageViewport = viewport
                ).getOrThrow().single()
                try {
                    if (count == 1) saveFixture(page, "statement-single-$theme.png")
                    assertImage(page, background, viewport)
                } finally {
                    deleteExport(page)
                }
            }
            assertTrue("One transaction should be taller than an empty statement", heights[1] > heights[0])
            assertTrue("Two transactions should be taller than one", heights[2] > heights[1])
            assertTrue("A one-transaction statement should end well before the screen bottom", heights[1] < viewport.height / 2)
        }
    }

    @Test
    fun sharedStatementsHideSettlementDestinations() = runBlocking {
        val customer = customer()
        val purchase = customer.transactions.first()
        val legacyCardPurchase = customer.transactions.last().copy(
            name = "Private Card", accountName = "Private Card", partialPaidAmount = 500.0
        )
        val personPurchase = purchase.copy(
            id = "person-purchase", name = "private PERSON", accountId = "person",
            accountName = "Private Recipient", accountKind = AccountKind.PERSON, personName = "Private Person"
        )
        val emi = purchase.copy(
            id = "emi-purchase", name = "Private EMI Card — EMI 1/2",
            accountName = "Private EMI Card", emiGroupId = "emi", emiIndex = 1, emiTotal = 2
        )
        val savings = SavingsEntry(
            id = "deposit", customerId = customer.id, customerName = customer.name,
            amount = 100.0, type = SavingsType.DEPOSIT, date = "2026-01-10",
            bankAccountId = "savings-bank", bankAccountName = "Private Savings Bank"
        )
        val input = customer.copy(
            transactions = listOf(
                purchase.copy(accountId = "bank", accountName = "Private Bank", accountKind = AccountKind.BANK_ACCOUNT),
                legacyCardPurchase,
                personPurchase,
                emi
            ),
            savingsEntries = listOf(savings, savings.copy(id = "noted-deposit", note = "Travel fund"))
        )
        val history = CustomerSettlementEntry(
            SettlementHistoryEntry(
                id = "partial", transactionId = legacyCardPurchase.id, customerId = customer.id,
                type = "partial", amount = 500.0, previousPartialPaid = 0.0, newPartialPaid = 500.0,
                previousIsSettled = false, newIsSettled = false, date = "2026-01-11"
            ),
            transactionName = legacyCardPurchase.name
        )
        val expectedNames = listOf(purchase.name, "Transaction", "Transaction", "Installment")
        val withoutDestinations = input.copy(
            transactions = input.transactions.zip(expectedNames) { transaction, name ->
                transaction.copy(
                    name = name, accountId = "", accountName = "", accountKind = AccountKind.BANK_ACCOUNT, personName = ""
                )
            },
            savingsEntries = input.savingsEntries.map { it.copy(bankAccountId = "", bankAccountName = "") }
        )
        for ((variant, colors) in listOf("light" to (Color.WHITE to Color.BLACK), "dark" to (Color.BLACK to Color.WHITE))) {
            val generator = generator(colors.first, colors.second)
            val images = generator.generateStatement(
                input, format = StatementFormat.PNG, settlementHistory = listOf(history)
            ).getOrThrow()
            try {
                val expected = generator.generateStatement(
                    withoutDestinations, format = StatementFormat.PNG,
                    settlementHistory = listOf(history.copy(transactionName = "Transaction"))
                ).getOrThrow()
                try {
                    assertEquals(expected.size, images.size)
                    images.zip(expected).forEach { (actualPage, expectedPage) ->
                        val resolver = context.contentResolver
                        val actualBitmap = resolver.openInputStream(actualPage).use { BitmapFactory.decodeStream(it) }
                        val expectedBitmap = resolver.openInputStream(expectedPage).use { BitmapFactory.decodeStream(it) }
                        try {
                            assertTrue("$variant export exposes the settlement destination", actualBitmap.sameAs(expectedBitmap))
                        } finally {
                            actualBitmap.recycle()
                            expectedBitmap.recycle()
                        }
                    }
                } finally {
                    expected.forEach(::deleteExport)
                }
            } finally {
                images.forEach(::deleteExport)
            }
            val pdf = generator.generateStatement(input, settlementHistory = listOf(history)).getOrThrow().single()
            try {
                context.contentResolver.openFileDescriptor(pdf, "r")!!.use { descriptor ->
                    PdfRenderer(descriptor).use { assertTrue(it.pageCount > 0) }
                }
                saveFixture(pdf, "statement-private-$variant.pdf")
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

    private fun assertImage(
        uri: Uri,
        background: Int,
        viewport: StatementImageViewport = StatementImageViewport.from(context)
    ): Int {
        assertEquals("image/png", context.contentResolver.getType(uri))
        val image = requireNotNull(context.contentResolver.openInputStream(uri)).use {
            requireNotNull(BitmapFactory.decodeStream(it))
        }
        try {
            assertEquals(viewport.width, image.width)
            assertTrue(image.height in 1..viewport.height)
            assertEquals(background, image.getPixel(15, 15))
            val hasContent = (16 until image.height - 16 step 6).any { y ->
                (16 until image.width - 16 step 6).any { x -> image.getPixel(x, y) != background }
            }
            assertTrue(hasContent)
            return image.height
        } finally {
            image.recycle()
        }
    }

    private fun deleteExport(uri: Uri) {
        context.contentResolver.delete(uri, null, null)
    }

    private fun saveFixture(uri: Uri, name: String) {
        if (InstrumentationRegistry.getArguments().getString("saveStatementFixtures") != "true") return
        val file = java.io.File(context.cacheDir, name)
        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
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
        } else listOf(7000.0, 2000.0).mapIndexed { index, amount ->
            CustomerTransaction(
                id = "purchase-$index",
                customerId = "fixture",
                name = if (index == 0) "Office supplies" else "Delivery charge",
                accountId = "card",
                accountName = "Credit card",
                accountKind = AccountKind.CREDIT_CARD,
                amount = amount,
                _transactionDate = if (index == 0) "2026-01-10" else "2026-01-11"
            )
        }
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
