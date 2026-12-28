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
import com.radafiq.data.models.AppData
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.FirestoreBackupPayload
import com.radafiq.data.models.LedgerAction
import com.radafiq.data.models.LedgerActivityDestination
import com.radafiq.data.repository.FirebaseRepository
import com.radafiq.data.repository.LedgerCloudState
import com.radafiq.viewmodel.MainViewModel
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
    fun dashboardWithAnEmptyCacheWaitsForRealTotalsInsteadOfPublishingZero() = runBlocking {
        withTimeout(30_000) {
            // Use a different Firestore client to create a populated server ledger without warming this cache.
            val runner = InstrumentationRegistry.getInstrumentation()
            val writerApp = FirebaseApp.initializeApp(runner.targetContext, app.options, UUID.randomUUID().toString())
            val writer = FirebaseFirestore.getInstance(writerApp)
            writer.useEmulator("10.0.2.2", checkNotNull(InstrumentationRegistry.getArguments().getString("localFirestorePort")).toInt())
            val store = ViewModelStore()
            try {
                val serverRepository = FirebaseRepository(writer, owner)
                val customer = serverRepository.addCustomer("Fixture")
                serverRepository.addTransaction(customer, "Fixture entry", "card", "Card", AccountKind.CREDIT_CARD,
                    "Fixture", 725.0, "2026-12-24")
                db.disableNetwork().await()
                val vm = withContext(Dispatchers.Main) {
                    MainViewModel(repository).also { store.put("ledger", it); it.openLedger() }
                }
                vm.ledgerCloudState.first { it == LedgerCloudState.CACHED }
                assertEquals(0L, vm.aggregates.value.snapshotVersion)
                db.enableNetwork().await()
                val firstReady = vm.aggregates.first { it.snapshotVersion > 0 }
                assertEquals(725.0, firstReady.cardTotals.balance, 0.01)
            } finally {
                withContext(Dispatchers.Main) { store.clear() }
                writer.terminate().await()
                writerApp.delete()
            }
        }
    }

    @Test
    fun confirmedEmptyLedgerIsAllowedToShowZero() = runBlocking {
        withTimeout(20_000) {
            val first = MutableStateFlow<AppData?>(null)
            val listeners = repository.listenAllData { first.value = it }
            try {
                assertTrue(checkNotNull(first.first { it != null }).customers.isEmpty())
            } finally {
                listeners.forEach { it.remove() }
            }
        }
    }

    @Test
    fun liveStatusTracksCachePendingWriteAndServerAcknowledgement() = runBlocking {
        withTimeout(30_000) {
            val ref = root().collection("customers").document("fixture")
            ref.set(mapOf("name" to "Fixture")).await()
            val status = MutableStateFlow(LedgerCloudState.CONNECTING)
            val renders = AtomicInteger()
            val listeners = repository.listenAllData({ status.value = it }) { renders.incrementAndGet() }
            try {
                status.first { it == LedgerCloudState.CURRENT }
                while (renders.get() == 0) delay(10)
                val initial = renders.get()
                db.disableNetwork().await()
                status.first { it == LedgerCloudState.CACHED }
                assertEquals(initial, renders.get())
                val write = ref.update("name", "Updated fixture")
                status.first { it == LedgerCloudState.PENDING }
                db.enableNetwork().await()
                write.await()
                status.first { it == LedgerCloudState.CURRENT }
                assertEquals(initial + 1, renders.get())
            } finally {
                listeners.forEach { it.remove() }
            }
        }
    }

    @Test
    fun backupPreservesSettlementAndTransferHistoryAcrossReadBatches() = runBlocking {
        withTimeout(120_000) {
            val batch = db.batch()
            val ids = (1..25).map { "fixture-$it" }
            ids.forEach { id ->
                val transaction = root().collection("transactions").document(id)
                batch.set(transaction, mapOf("name" to id, "amount" to 20.0))
                batch.set(transaction.collection("settlementHistory").document("s"), mapOf("note" to "settled-$id"))
                batch.set(transaction.collection("transferHistory").document("t"), mapOf("note" to "transfer-$id"))
            }
            batch.commit().await()
            val backup = repository.exportBackup()
            assertEquals(ids.toSet(), backup.transactionHistory.map { it.transactionId }.toSet())
            backup.transactionHistory.forEach { history ->
                assertEquals("settled-${history.transactionId}", history.settlements.single().fields["note"])
                assertEquals("transfer-${history.transactionId}", history.transfers.single().fields["note"])
            }
            recordSamples("emulator_25_transaction_export_and_json", 5) {
                check(BackupJsonSerializer.toJson(repository.exportBackup()).isNotEmpty())
            }
        }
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
    fun groupedTransfersLogOneAmountAndFollowTheOriginalTransaction() = runBlocking {
        withTimeout(50_000) {
            val source = repository.addCustomer("Source customer")
            val destination = repository.addCustomer("Destination customer")
            val other = repository.addCustomer("Different customer")
            val transactions = root().collection("transactions")
            val group = mapOf(
                "customerId" to source, "customerName" to "Source customer", "transactionName" to "Supplies",
                "accountId" to "card_sbi", "accountName" to "SBI", "transactionDate" to "2026-12-24",
                "splitGroupId" to "group"
            )
            db.batch()
                .set(transactions.document("a-sibling"), group + ("amount" to 700.0) + ("isSettled" to true))
                .set(transactions.document("z-original"), group + ("amount" to 1800.0))
                .commit().await()

            repository.transferTransaction("z-original", destination, "Stale destination", source, "Stale source")
            val transfer = repository.getActivityLog().single { it.action == LedgerAction.TRANSACTION_TRANSFERRED }
            assertEquals(listOf("z-original", "a-sibling"), transfer.transactionIds)
            assertEquals(2500.0, transfer.amount)
            assertEquals(2, transfer.transactionCount)
            assertEquals("From · Source customer", transfer.detailLines { "₹${it.toInt()}" }[0])
            assertEquals("To · Destination customer", transfer.detailLines { "₹${it.toInt()}" }[1])
            assertEquals(LedgerActivityDestination.Transaction(destination, "z-original", false),
                repository.resolveActivityTransaction(transfer))
            for (id in transfer.transactionIds) {
                val row = transactions.document(id)
                assertEquals(destination, row.get(Source.SERVER).await().getString("customerId"))
                val time = checkNotNull(row.collection("transferHistory").document(transfer.id)
                    .get(Source.SERVER).await().getTimestamp("timestamp"))
                assertEquals(time.seconds, transfer.occurredAt.epochSecond)
                assertEquals(time.nanoseconds, transfer.occurredAt.nano)
            }

            repository.transferTransaction("z-original", destination, "Destination customer", source, "Source customer")
            assertTrue(runCatching {
                repository.transferTransaction("z-original", other, "Different customer", source, "Source customer")
            }.isFailure)
            assertEquals(1, repository.getActivityLog().count { it.action == LedgerAction.TRANSACTION_TRANSFERRED })
            repository.toggleTransactionSettled("z-original", true, "2026-12-25")
            repository.transferTransaction("z-original", source, "Source customer", destination, "Destination customer")
            assertEquals(LedgerActivityDestination.Transaction(source, "z-original", true),
                repository.resolveActivityTransaction(transfer))
            val entries = repository.getActivityLog()
            assertTrue(entries.any {
                it.action == LedgerAction.TRANSACTION_TRANSFERRED && it.fromCustomerName == "Destination customer" &&
                    it.toCustomerName == "Source customer" && it.amount == 2500.0
            })
            val json = BackupJsonSerializer.toDriveJson(repository.exportBackup(), null)
            val restored = FirebaseRepository(db, "$owner-transfer-copy")
            restored.restoreBackup(BackupJsonSerializer.fromJson(json))
            assertEquals(entries, restored.getActivityLog())
            assertEquals(LedgerActivityDestination.Transaction(source, "z-original", true),
                restored.resolveActivityTransaction(transfer))
        }
    }

    @Test
    fun offlineTransferQueuesItsActivityUntilFirestoreReconnects() = runBlocking {
        withTimeout(30_000) {
            val source = repository.addCustomer("Offline source")
            val destination = repository.addCustomer("Offline destination")
            repository.addTransaction(source, "Offline fixture", "card_sbi", "SBI", AccountKind.CREDIT_CARD,
                "Offline source", 450.0, "2026-12-24")
            val row = root().collection("transactions").get(Source.SERVER).await().documents.single()
            root().collection("customers").get(Source.SERVER).await()
            db.disableNetwork().await()
            val transfer = async {
                repository.transferTransaction(row.id, destination, "Offline destination", source, "Offline source")
            }
            try {
                while (row.reference.get(Source.CACHE).await().getString("customerId") != destination) delay(50)
                assertFalse(transfer.isCompleted)
            } finally {
                db.enableNetwork().await()
            }
            transfer.await()
            val entry = repository.getActivityLog().single { it.action == LedgerAction.TRANSACTION_TRANSFERRED }
            assertEquals(450.0, entry.amount)
            assertEquals(LedgerActivityDestination.Transaction(destination, row.id, false),
                repository.resolveActivityTransaction(entry))
        }
    }

    @Test
    fun activityLogRecordsEachPaymentAndFollowsTheTransactionCurrentStatus() = runBlocking {
        withTimeout(30_000) {
            val originalCustomer = repository.addCustomer("Payment fixture")
            val accountId = "stored-card"
            val account = root().collection("accounts").document(accountId)
            account.set(mapOf("name" to "Fixture card", "accountType" to "credit_card")).await()
            repository.addTransaction(originalCustomer, "Equipment", accountId, "Fixture card", AccountKind.CREDIT_CARD,
                "Payment fixture", 2500.0, "2026-12-20")
            val txnId = root().collection("transactions").get(Source.SERVER).await().documents.single().id
            val added = repository.getActivityLog().single { it.action == LedgerAction.TRANSACTION_ADDED }
            assertEquals(listOf(txnId), added.transactionIds)

            repository.addPartialPayment(txnId, 500.0, "2026-12-21")
            val partial = repository.getActivityLog().single { it.action == LedgerAction.TRANSACTION_PARTIALLY_SETTLED }
            assertEquals(500.0, partial.amountSettled)
            assertEquals("2026-12-21", partial.paymentDate)
            assertEquals("Equipment", partial.transactionName)
            assertEquals("Fixture card", partial.accountName)
            assertTrue(partial.detailLines { "₹${it.toInt()}" }.contains("₹500 settled"))
            assertTrue(partial.formattedTime(ZoneOffset.UTC).contains(Regex("\\d{2}:\\d{2}:\\d{2}")))
            val history = root().collection("transactions").document(txnId)
                .collection("settlementHistory").document(partial.id).get(Source.SERVER).await()
            val timestamp = checkNotNull(history.getTimestamp("timestamp"))
            assertEquals(timestamp.seconds, partial.occurredAt.epochSecond)
            assertEquals(timestamp.nanoseconds, partial.occurredAt.nano)
            assertEquals(LedgerActivityDestination.Transaction(originalCustomer, txnId, false),
                repository.resolveActivityTransaction(partial))

            repository.applyAccountPayment(originalCustomer, accountId, listOf(txnId), 2000.0, "2026-12-22")
            repository.toggleTransactionSettled(txnId, true, "2026-12-22")
            val full = repository.getActivityLog().single { it.action == LedgerAction.TRANSACTION_SETTLED }
            assertEquals(2000.0, full.amountSettled)
            assertEquals(LedgerActivityDestination.Transaction(originalCustomer, txnId, true),
                repository.resolveActivityTransaction(partial))

            repository.toggleTransactionSettled(txnId, false, "2026-12-23")
            val reopened = repository.getActivityLog().single { it.action == LedgerAction.TRANSACTION_REOPENED }
            assertEquals(null, reopened.amountSettled)
            val transferCustomer = repository.addCustomer("New owner")
            repository.transferTransaction(txnId, transferCustomer, "New owner", originalCustomer, "Payment fixture")
            assertEquals(LedgerActivityDestination.Transaction(transferCustomer, txnId, false),
                repository.resolveActivityTransaction(full))

            account.delete().await()
            assertEquals(LedgerActivityDestination.Unavailable("This account has been deleted."),
                repository.resolveActivityTransaction(full))
            account.set(mapOf("name" to "Fixture card")).await()
            repository.deleteCustomer(transferCustomer, "New owner")
            assertEquals(LedgerActivityDestination.Unavailable("This customer account has been deleted."),
                repository.resolveActivityTransaction(full))
            repository.permanentlyDeleteCustomer(transferCustomer, "New owner")
            val removed = repository.getActivityLog().single { it.action == LedgerAction.TRANSACTION_REMOVED }
            assertEquals(LedgerActivityDestination.Unavailable("This customer account has been deleted."),
                repository.resolveActivityTransaction(removed))

            val archive = BackupJsonSerializer.fromJson(BackupJsonSerializer.toJson(repository.exportBackup()))
            val restored = FirebaseRepository(db, "$owner-payment-log-copy")
            restored.restoreBackup(archive)
            assertEquals(repository.getActivityLog(), restored.getActivityLog())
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
            assertTrue(repository.getActivityLog().isEmpty())

            repository.applyAccountPayment("customer", "card", ids, 100.0, date)

            assertTrue(first.get().await().getBoolean("isSettled") == true)
            assertEquals(25.0, requireNotNull(second.get().await().getDouble("partialPaidAmount")), 0.0)
            assertEquals(1, first.collection("settlementHistory").get().await().size())
            assertEquals(1, second.collection("settlementHistory").get().await().size())
            val allocations = repository.getActivityLog().associateBy { it.transactionIds.single() }
            assertEquals(75.0, allocations.getValue(first.id).amountSettled)
            assertEquals(25.0, allocations.getValue(second.id).amountSettled)
            repository.addPartialPayment(second.id, 50.0, date)
            assertTrue(second.get().await().getBoolean("isSettled") == true)
            val finalPayment = repository.getActivityLog().single {
                it.transactionIds == listOf(second.id) && it.action == LedgerAction.TRANSACTION_SETTLED
            }
            assertEquals(50.0, finalPayment.amountSettled)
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
