package com.radafiq

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.radafiq.data.backup.BackupJsonSerializer
import com.radafiq.data.models.BackupRecord
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.FirestoreBackupPayload
import com.radafiq.data.models.LedgerAction
import com.radafiq.data.repository.FirebaseRepository
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirebaseLedgerRegressionTest {
    private lateinit var app: FirebaseApp
    private lateinit var db: FirebaseFirestore
    private lateinit var repository: FirebaseRepository
    private lateinit var owner: String

    @Before
    fun connectToLocalEmulator() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val port = InstrumentationRegistry.getArguments().getString("localFirestorePort")?.toIntOrNull()
        assumeTrue("Requires the local demo Firestore emulator", port != null)
        owner = "audit-${UUID.randomUUID()}"
        app = FirebaseApp.initializeApp(
            runner.targetContext,
            FirebaseOptions.Builder()
                .setApplicationId("1:123456:android:abc123")
                .setProjectId("demo-radafiq-audit")
                .build(),
            owner
        )
        db = FirebaseFirestore.getInstance(app)
        db.useEmulator("10.0.2.2", requireNotNull(port))
        repository = FirebaseRepository(db, owner)
    }

    @After
    fun closeClient() {
        if (::db.isInitialized) runBlocking { withTimeout(10_000) { db.terminate().await() } }
        if (::app.isInitialized) app.delete()
    }

    @Test
    fun ledgerSyncRequiresServerAndRecoversAfterReconnect() = runBlocking {
        withTimeout(30_000) {
            val customer = root().collection("customers").document("customer")
            customer.set(mapOf("name" to "Before")).await()
            repository.syncLedger()

            db.disableNetwork().await()
            assertTrue(customer.get(Source.CACHE).await().exists())
            val failure = runCatching { repository.syncLedger() }.exceptionOrNull()
            assertEquals(FirebaseFirestoreException.Code.UNAVAILABLE, (failure as? FirebaseFirestoreException)?.code)

            val pendingWrite = customer.update("name", "After")
            db.enableNetwork().await()
            repository.syncLedger()
            assertTrue(pendingWrite.isSuccessful)
            assertEquals("After", customer.get(Source.SERVER).await().getString("name"))
        }
    }

    @Test
    fun renameAndEditSurviveCloudSyncAndDriveBackupRoundTrip() = runBlocking {
        withTimeout(30_000) {
            val id = repository.addCustomer("Meera")
            val transactions = root().collection("transactions")
            repository.addTransaction(id, "Supplies", "card", "Card", AccountKind.CREDIT_CARD, "Meera", 7000.0, "2026-12-24")
            val ref = transactions.get().await().documents.single().reference
            val legacy = transactions.document("legacy")
            legacy.set(mapOf("customerName" to " MeEra ", "accountId" to "card", "amount" to 26.0)).await()
            val duplicateOwner = repository.addCustomer("Nila")
            val unrelatedLegacy = transactions.document("legacy-other")
            unrelatedLegacy.set(mapOf("customerName" to "Nila", "accountId" to "card", "amount" to 33.0)).await()

            repository.renameCustomer(id, "Meera", "Nila")
            repository.updateTransaction(ref.id, "Office supplies", "card", "Card", AccountKind.CREDIT_CARD, 9000.0, "2026-12-24")
            repository.updateTransaction(ref.id, "Office supplies", "card", "Card", AccountKind.CREDIT_CARD, 9000.0, "2026-12-24")
            repository.syncLedger()
            assertEquals("Nila", root().collection("customers").document(id).get(Source.SERVER).await().getString("name"))
            assertEquals(id, legacy.get(Source.SERVER).await().getString("customerId"))
            assertEquals(duplicateOwner, unrelatedLegacy.get(Source.SERVER).await().getString("customerId"))
            assertEquals(9000.0, ref.get(Source.SERVER).await().getDouble("amount"))
            val activity = repository.getActivityLog()
            val edit = activity.single { it.action == LedgerAction.TRANSACTION_EDITED }
            assertEquals("Nila", edit.customerName)
            val amount = edit.changes.single { it.field == "Amount" }
            assertEquals("₹7,000.00", amount.oldValue)
            assertEquals("₹9,000.00", amount.newValue)
            val timestamp = root().collection("activityLog").document(edit.id).get(Source.SERVER).await().getTimestamp("occurredAt")!!
            assertEquals(timestamp.seconds, edit.occurredAt.epochSecond)
            assertEquals(timestamp.nanoseconds, edit.occurredAt.nano)
            assertEquals("Meera", activity.single { it.action == LedgerAction.CUSTOMER_RENAMED }.changes.single().oldValue)

            val backup = BackupJsonSerializer.fromJson(BackupJsonSerializer.toJson(repository.exportBackup()))
            assertEquals("Nila", backup.transactions.single { it.id == ref.id }.fields["customerName"])
            val restored = FirebaseRepository(db, "$owner-restored")
            restored.restoreBackup(backup)
            assertEquals(activity, restored.getActivityLog())
            assertEquals("Nila", restored.exportBackup().customers.single { it.id == id }.fields["name"])
        }
    }

    @Test
    fun offlineTransactionEditSyncsBothVersionsAfterReconnect() = runBlocking {
        withTimeout(30_000) {
            val id = repository.addCustomer("Meera")
            repository.addTransaction(id, "Office supplies", "card", "Card", AccountKind.CREDIT_CARD, "Meera", 7000.0, "2026-12-24")
            val ref = root().collection("transactions").get(Source.SERVER).await().documents.single().reference
            db.disableNetwork().await()
            val edit = async {
                repository.updateTransaction(ref.id, "Office supplies", "card", "Card", AccountKind.CREDIT_CARD, 9000.0, "2026-12-24")
            }
            try {
                while (ref.get(Source.CACHE).await().getDouble("amount") != 9000.0) delay(100)
                val cached = root().collection("activityLog").get(Source.CACHE).await().documents
                    .single { it.getString("action") == LedgerAction.TRANSACTION_EDITED.name }
                assertTrue(cached.getTimestamp("editedAt") != null)
            } finally {
                db.enableNetwork().await()
            }
            edit.await()
            val change = repository.getActivityLog().single { it.action == LedgerAction.TRANSACTION_EDITED }.changes.single()
            assertEquals("₹7,000.00", change.oldValue)
            assertEquals("₹9,000.00", change.newValue)
        }
    }

    @Test
    fun offlineCustomerRemovalQueuesTheActivityWithTheCustomerWrite() = runBlocking {
        withTimeout(45_000) {
            val id = repository.addCustomer("Meera")
            val ref = root().collection("customers").document(id)
            db.disableNetwork().await()
            val removal = async { repository.deleteCustomer(id, "Meera") }
            try {
                while (ref.get(Source.CACHE).await().getBoolean("isDeleted") != true) delay(100)
                val cachedLog = root().collection("activityLog").get(Source.CACHE).await()
                assertTrue(cachedLog.documents.any { it.getString("action") == LedgerAction.CUSTOMER_REMOVED.name })
            } finally {
                db.enableNetwork().await()
            }
            removal.await()
            assertEquals(1, repository.getActivityLog().count { it.action == LedgerAction.CUSTOMER_REMOVED })
        }
    }

    @Test
    fun activityLogTracksCommittedCustomerAndTransactionChanges() = runBlocking {
        withTimeout(30_000) {
            val customerId = repository.addCustomer("Meera")
            repository.addTransaction(
                customerId, "Supplies", "card", "Card", AccountKind.CREDIT_CARD,
                "Meera", 7000.0, "2026-12-24"
            )
            val document = root().collection("transactions").get().await().documents.single()
            val added = repository.getActivityLog().first()
            assertEquals(LedgerAction.TRANSACTION_ADDED, added.action)
            assertEquals("Supplies", added.transactionName)
            assertEquals(7000.0, requireNotNull(added.amount), 0.0)
            assertEquals(document.getTimestamp("createdAt")?.seconds, added.occurredAt.epochSecond)
            assertTrue(added.formattedTime(ZoneOffset.ofHoursMinutes(5, 30)).matches(
                Regex(".* \\d{2}:\\d{2}:\\d{2} UTC\\+05:30")
            ))

            repository.deleteTransaction(document.id)
            repository.deleteTransaction(document.id)
            repository.deleteCustomer(customerId, "Meera")
            repository.deleteCustomer(customerId, "Meera")
            repository.permanentlyDeleteCustomer(customerId, "Meera")

            val entries = repository.getActivityLog()
            assertEquals(
                listOf(
                    LedgerAction.CUSTOMER_DELETED, LedgerAction.CUSTOMER_REMOVED,
                    LedgerAction.TRANSACTION_REMOVED, LedgerAction.TRANSACTION_ADDED,
                    LedgerAction.CUSTOMER_ADDED
                ),
                entries.map { it.action }
            )
            assertTrue(entries.all { it.customerName == "Meera" })
            assertEquals(7000.0, requireNotNull(entries[2].amount), 0.0)
            assertFalse(document.reference.get().await().exists())
        }
    }

    @Test
    fun deletingSameNamedCustomerKeepsOtherLedgerAndAmbiguousLegacyEntry() = runBlocking {
        withTimeout(30_000) {
            val accounts = root().collection("customers")
            val transactions = root().collection("transactions")
            val savings = root().collection("savings")
            val docs = db.batch()
            docs.set(accounts.document("a"), mapOf("name" to "Meera", "isDeleted" to true))
            docs.set(accounts.document("b"), mapOf("name" to "Meera"))
            docs.set(transactions.document("a-charge"), mapOf("customerId" to "a", "customerName" to "Meera"))
            docs.set(transactions.document("b-charge"), mapOf("customerId" to "b", "customerName" to "Meera"))
            docs.set(transactions.document("legacy"), mapOf("customerName" to "Meera"))
            docs.set(savings.document("a-saving"), mapOf("customerId" to "a"))
            val history = transactions.document("a-charge").collection("settlementHistory").document("payment")
            docs.set(history, mapOf("amount" to 25.0))
            docs.commit().await()

            repository.permanentlyDeleteCustomer("a", "Meera")

            assertFalse(accounts.document("a").get().await().exists())
            assertTrue(accounts.document("b").get().await().exists())
            assertFalse(transactions.document("a-charge").get().await().exists())
            assertTrue(transactions.document("b-charge").get().await().exists())
            assertTrue(transactions.document("legacy").get().await().getBoolean("legacyUnassigned") == true)
            assertFalse(history.get().await().exists())
            val activity = repository.getActivityLog()
            assertEquals(setOf(LedgerAction.TRANSACTION_REMOVED, LedgerAction.CUSTOMER_DELETED),
                activity.map { it.action }.toSet())
            assertFalse(savings.document("a-saving").get().await().exists())
        }
    }

    @Test
    fun accountsPayOldestFirstAndRejectChangedTotalAtomically() = runBlocking {
        withTimeout(30_000) {
            val transactions = root().collection("transactions")
            val first = transactions.document("first")
            val second = transactions.document("second")
            val data = mapOf("customerId" to "customer", "accountId" to "card", "amount" to 75.0)
            db.batch().set(first, data).set(second, data).commit().await()

            val date = "2026-12-05"
            val ids = listOf(first.id, second.id)
            val failed = runCatching { repository.applyAccountPayment("customer", "card", ids, 151.0, date) }
            assertTrue(failed.isFailure)
            assertFalse(first.get().await().getBoolean("isSettled") == true)
            assertTrue(first.collection("settlementHistory").get().await().isEmpty)

            repository.applyAccountPayment("customer", "card", ids, 100.0, date)

            assertTrue(first.get().await().getBoolean("isSettled") == true)
            assertEquals(25.0, requireNotNull(second.get().await().getDouble("partialPaidAmount")), 0.0)
            assertEquals(1, first.collection("settlementHistory").get().await().size())
            assertEquals(1, second.collection("settlementHistory").get().await().size())
        }
    }

    @Test
    fun failedLargeRestoreUndoRemovesNewRecordsAndFields() = runBlocking {
        withTimeout(45_000) {
            val customers = root().collection("customers")
            customers.document("existing").set(mapOf("name" to "Before")).await()
            val records = listOf(BackupRecord("existing", mapOf("name" to "After", "added" to true))) +
                (1..399).map { BackupRecord("new-$it", mapOf("name" to "Customer $it")) } +
                BackupRecord("invalid", mapOf("name" to Any()))
            val payload = FirestoreBackupPayload(exportedAt = "", customers = records)

            assertTrue(runCatching { repository.restoreBackup(payload) }.isFailure)
            val remaining = customers.get().await().documents
            assertEquals(listOf("existing"), remaining.map { it.id })
            assertEquals(mapOf("name" to "Before"), remaining.single().data)
        }
    }

    private fun root() = db.collection("users").document(owner)
}
