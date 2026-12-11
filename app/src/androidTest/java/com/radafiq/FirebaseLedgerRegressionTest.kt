package com.radafiq

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.radafiq.data.models.BackupRecord
import com.radafiq.data.models.FirestoreBackupPayload
import com.radafiq.data.repository.FirebaseRepository
import java.util.UUID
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
