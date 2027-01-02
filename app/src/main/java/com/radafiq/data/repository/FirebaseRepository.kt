package com.radafiq.data.repository

import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.AppData
import com.radafiq.data.models.BackupRecord
import com.radafiq.data.models.BackupTransactionHistory
import com.radafiq.data.models.CardSummary
import com.radafiq.data.models.CustomerSettlementEntry
import com.radafiq.data.models.CustomerSummary
import com.radafiq.data.models.CustomerTransaction
import com.radafiq.data.models.FirestoreBackupPayload
import com.radafiq.data.models.IndianAccountCatalog
import com.radafiq.data.models.LedgerAction
import com.radafiq.data.models.LedgerActivity
import com.radafiq.data.models.LedgerActivityDestination
import com.radafiq.data.models.LedgerChange
import com.radafiq.data.models.activityMoney
import com.radafiq.data.models.transactionChanges
import com.radafiq.data.models.SavingsEntry
import com.radafiq.data.models.SavingsType
import com.radafiq.data.models.SettlementHistoryEntry
import com.radafiq.data.models.TransferHistoryEntry
import com.radafiq.data.auth.LocalIdentityRepository
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

enum class LedgerCloudState(val label: String) {
    CONNECTING("Connecting to cloud…"),
    CACHED("Showing cached ledger"),
    PENDING("Ledger changes awaiting cloud confirmation"),
    CURRENT("Ledger up to date in cloud"),
    ERROR("Cloud updates paused. Tap sync to retry.")
}

class FirebaseRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val userId: String = LocalIdentityRepository.userId()
) {
    suspend fun addCustomer(name: String): String {
        val data = hashMapOf(
            "name" to name,
            "creditDueAmount" to 0.0,
            "isDeleted" to false
        )
        val ref = customersCollection().document()
        db.batch()
            .set(ref, data)
            .set(activityCollection().document(), activityFields(LedgerAction.CUSTOMER_ADDED, name))
            .commit().await()
        return ref.id
    }

    suspend fun renameCustomer(customerId: String, expectedName: String, newName: String) {
        val name = newName.trim()
        require(name.isNotEmpty() && name.length <= 120) { "Enter a name of up to 120 characters." }
        if (name == expectedName) return
        val customer = customersCollection().document(customerId)
        val activity = activityCollection().document()
        val oldKey = expectedName.trim().lowercase()
        val newKey = name.lowercase()
        val affectedKeys = setOf(oldKey, newKey)
        // Older transactions can be linked by name alone. Pin their existing ownership before renaming.
        val owners = customersCollection().get(Source.SERVER).await().documents
            .groupBy { it.getString("name").orEmpty().trim().lowercase() }
        val legacyRows = if (oldKey == newKey) emptyList() else
            transactionsCollection().get(Source.SERVER).await().documents.filter { row ->
                row.getString("customerId").isNullOrBlank() && row.getBoolean("legacyUnassigned") != true &&
                    row.getString("customerName").orEmpty().trim().lowercase() in affectedKeys
            }
        check(legacyRows.size <= MAX_BATCH_WRITE_COUNT - 2) {
            "This customer has too many older transactions to rename together."
        }
        val relatedCustomers = affectedKeys.flatMap { owners[it].orEmpty() }.map { it.reference }.distinct()

        db.runTransaction { transaction ->
            val current = transaction.get(customer)
            check(current.exists() && current.getBoolean("isDeleted") != true &&
                current.getString("name") == expectedName) { "The customer changed. Reopen the customer and try again." }
            val currentOwners = relatedCustomers.map(transaction::get).filter { it.exists() }
                .groupBy { it.getString("name").orEmpty().trim().lowercase() }
            val migrationRows = legacyRows.map { transaction.get(it.reference) }
            migrationRows.forEach { row ->
                val key = row.getString("customerName").orEmpty().trim().lowercase()
                if (row.exists() && row.getString("customerId").isNullOrBlank() &&
                    row.getBoolean("legacyUnassigned") != true && key in affectedKeys) {
                    val owner = currentOwners[key]?.singleOrNull()
                    if (owner == null) {
                        transaction.update(row.reference, "legacyUnassigned", true)
                    } else {
                        transaction.update(row.reference, mapOf(
                            "customerId" to owner.id,
                            "customerName" to if (owner.id == customerId) name else owner.getString("name").orEmpty()
                        ))
                    }
                }
            }
            transaction.update(customer, "name", name)
            transaction.set(activity, activityFields(
                LedgerAction.CUSTOMER_RENAMED, name,
                changes = listOf(LedgerChange("Customer name", expectedName, name))
            ))
        }.await()
    }

    suspend fun deleteCustomer(
        customerId: String,
        customerName: String
    ) {
        val ref = customersCollection().document(customerId)
        val activity = activityCollection().document()
        val removal = mapOf("isDeleted" to true, "deletedAt" to FieldValue.serverTimestamp())

        suspend fun queueRemoval(customer: DocumentSnapshot) {
            if (customer.exists() && customer.getBoolean("isDeleted") != true) {
                db.batch()
                    .update(ref, removal)
                    .set(activity, activityFields(
                        LedgerAction.CUSTOMER_REMOVED, customer.getString("name") ?: customerName
                    ))
                    .commit().await()
            }
        }

        val current = ref.get().await()
        if (current.metadata.isFromCache) {
            queueRemoval(current)
            return
        }
        try {
            db.runTransaction { transaction ->
                val customer = transaction.get(ref)
                if (customer.exists() && customer.getBoolean("isDeleted") != true) {
                    transaction.update(ref, removal)
                    transaction.set(activity, activityFields(
                        LedgerAction.CUSTOMER_REMOVED, customer.getString("name") ?: customerName
                    ))
                }
            }.await()
        } catch (failure: FirebaseFirestoreException) {
            if (failure.code != FirebaseFirestoreException.Code.UNAVAILABLE) throw failure
            queueRemoval(ref.get(Source.CACHE).await())
        }
    }

    suspend fun restoreCustomer(customerId: String) {
        customersCollection()
            .document(customerId)
            .set(
                mapOf(
                    "isDeleted" to false,
                    "deletedAt" to FieldValue.delete()
                ),
                SetOptions.merge()
            )
            .await()
    }

    suspend fun permanentlyDeleteCustomer(customerId: String, customerName: String) {
        val customerRef = customersCollection().document(customerId)
        val owner = customerRef.get(Source.SERVER).await()
        check(owner.getBoolean("isDeleted") == true) { "This customer is no longer in the recycle bin." }
        val name = owner.getString("name") ?: customerName
        val sameNameCustomers = customersCollection().get(Source.SERVER).await().documents
            .filter { it.getString("name").orEmpty().trim().equals(name.trim(), ignoreCase = true) }

        val explicitTransactions = transactionsCollection().whereEqualTo("customerId", customerId)
            .get(Source.SERVER).await().documents
        val legacyTransactions = sameNameCustomers.mapNotNull { it.getString("name") }
            .distinct().flatMap { storedName ->
                transactionsCollection().whereEqualTo("customerName", storedName).get(Source.SERVER)
                    .await().documents.filter {
                        it.getString("customerId").isNullOrBlank() && it.getBoolean("legacyUnassigned") != true
                    }
            }.distinctBy { it.id }
        val hasUniqueOwner = sameNameCustomers.singleOrNull()?.id == customerId
        val transactionIds = (explicitTransactions + if (hasUniqueOwner) legacyTransactions else emptyList())
            .map { it.id }.distinct()
        val ambiguous = if (hasUniqueOwner) emptyList() else legacyTransactions
        val savings = savingsCollection().whereEqualTo("customerId", customerId)
            .get(Source.SERVER).await().documents.map { it.reference }
        val references = transactionDeletionReferences(transactionIds) + savings + customerRef

        ambiguous.chunked(MAX_BATCH_WRITE_COUNT).forEach { chunk ->
            db.runTransaction { transaction ->
                check(transaction.get(customerRef).getBoolean("isDeleted") == true) {
                    "This customer is no longer in the recycle bin."
                }
                val unclaimed = chunk.map { transaction.get(it.reference) }.filter {
                    it.exists() && it.getString("customerId").isNullOrBlank()
                }
                unclaimed.forEach { transaction.update(it.reference, "legacyUnassigned", true) }
            }.await()
        }
        // Keep the recycle-bin row until all of its related records have been removed.
        references.chunked(MAX_BATCH_WRITE_COUNT / 2).forEach { chunk ->
            db.runTransaction { transaction ->
                check(transaction.get(customerRef).getBoolean("isDeleted") == true) {
                    "This customer is no longer in the recycle bin."
                }
                val parentTransactions = chunk.mapNotNull { ref ->
                    when (ref.parent.id) {
                        "transactions" -> ref
                        "settlementHistory", "transferHistory" -> ref.parent.parent
                        else -> null
                    }
                }.distinct().map(transaction::get)
                check(parentTransactions.all { row ->
                    val id = row.getString("customerId")
                    !row.exists() || id == customerId || (hasUniqueOwner && id.isNullOrBlank() &&
                        row.id in transactionIds && row.getString("customerName").orEmpty().trim().equals(name.trim(), true) &&
                        row.getBoolean("legacyUnassigned") != true)
                }) { "A transaction changed owners. Review the customer before retrying." }
                writeTransactionRemovalActivities(transaction, chunk, parentTransactions)
                if (customerRef in chunk) {
                    transaction.set(activityCollection().document(), activityFields(LedgerAction.CUSTOMER_DELETED, name))
                }
                chunk.forEach { transaction.delete(it) }
            }.await()
        }
    }

    suspend fun updateCustomerDueAmount(
        customerId: String,
        customerName: String,
        creditDueAmount: Double
    ) {
        customersCollection()
            .document(customerId)
            .set(
                mapOf(
                    "name" to customerName,
                    "creditDueAmount" to creditDueAmount
                ),
                SetOptions.merge()
            )
            .await()
    }

    suspend fun updateCreditCardDue(
        accountId: String,
        accountName: String,
        dueAmount: Double,
        dueDate: String,
        remindersEnabled: Boolean,
        reminderEmail: String,
        reminderWhatsApp: String
    ) {
        accountsCollection()
            .document(accountId)
            .set(
                mapOf(
                    "name" to accountName,
                    "accountType" to AccountKind.CREDIT_CARD.storageValue,
                    "type" to AccountKind.CREDIT_CARD.storageValue,
                    "dueAmount" to dueAmount,
                    "dueDate" to dueDate,
                    "remindersEnabled" to remindersEnabled,
                    "reminderEmail" to reminderEmail,
                    "reminderWhatsApp" to reminderWhatsApp
                ),
                SetOptions.merge()
            )
            .await()
    }

    suspend fun toggleTransactionSettled(
        transactionId: String,
        isSettled: Boolean,
        settledDate: String
    ) {
        setTransactionsSettled(listOf(transactionId), isSettled, settledDate)
    }

    suspend fun setTransactionsSettled(transactionIds: List<String>, isSettled: Boolean, date: String) {
        val refs = transactionIds.distinct().map { id ->
            transactionsCollection().document(id) to settlementHistoryCollection(id).document()
        }
        db.runTransaction { transaction ->
            val documents = refs.map { (ref, history) -> transaction.get(ref) to history }
            check(documents.all { (document) -> document.exists() }) { "A transaction was deleted." }
            val changed = documents.filter { (document) -> (document.getBoolean("isSettled") == true) != isSettled }
            check(changed.size <= MAX_BATCH_WRITE_COUNT / 3) { "Select fewer transactions to update together." }
            val storedAccounts = storedActivityAccounts(transaction, changed.map { it.first })
            changed.forEach { (document, history) ->
                writeSettlement(transaction, document, history, isSettled, date, storedAccounts)
            }
        }.await()
    }

    private fun writeSettlement(
        transaction: Transaction,
        document: DocumentSnapshot,
        historyRef: DocumentReference,
        isSettled: Boolean,
        date: String,
        storedAccounts: Set<String>
    ) {
        val paid = document.getDouble("partialPaidAmount") ?: 0.0
        transaction.update(document.reference, mapOf(
            "isSettled" to isSettled,
            "settledDate" to if (isSettled) date else FieldValue.delete()
        ))
        transaction.set(historyRef, settlementHistoryFields(
            document, if (isSettled) "settled" else "unsettled",
            document.getDouble("amount") ?: 0.0, paid, paid, isSettled, date
        ))
        val remaining = ((document.getDouble("amount") ?: 0.0) - paid).coerceAtLeast(0.0)
        writeSettlementActivity(transaction, document, historyRef,
            if (isSettled) LedgerAction.TRANSACTION_SETTLED else LedgerAction.TRANSACTION_REOPENED,
            if (isSettled) toPaise(remaining) / 100.0 else null, date, storedAccounts)
    }

    suspend fun addTransaction(
        customerId: String,
        transactionName: String,
        accountId: String,
        accountName: String,
        accountKind: AccountKind,
        customerName: String,
        amount: Double,
        transactionDate: String,
        personName: String = "",
        splitGroupId: String = "",
        dueDate: String = "",
        emiGroupId: String = "",
        emiIndex: Int = 0,
        emiTotal: Int = 0
    ) {
        val data = mutableMapOf<String, Any>(
            "customerId" to customerId,
            "transactionName" to transactionName,
            "accountId" to accountId,
            "accountName" to accountName,
            "accountType" to accountKind.storageValue,
            "customerName" to customerName,
            "amount" to amount,
            "transactionDate" to transactionDate,
            "givenDate" to transactionDate
        )
        if (personName.isNotBlank()) data["personName"] = personName
        if (splitGroupId.isNotBlank()) data["splitGroupId"] = splitGroupId
        if (dueDate.isNotBlank()) data["dueDate"] = dueDate
        if (emiGroupId.isNotBlank()) {
            data["emiGroupId"] = emiGroupId
            data["emiIndex"] = emiIndex
            data["emiTotal"] = emiTotal
        }
        addTransactionBatch(listOf(data), transactionName)
    }

    suspend fun addSplitTransactionsBatch(splits: List<Map<String, Any>>) {
        addTransactionBatch(splits)
    }

    /**
     * Convert a single EMI installment into split entries.
     * Deletes the original transaction and creates new split docs that preserve
     * emiGroupId/emiIndex/emiTotal so the installment still belongs to the EMI plan.
     */
    suspend fun convertEmiInstallmentToSplit(
        originalTransactionId: String,
        splits: List<Map<String, Any>>
    ) {
        val original = transactionsCollection().document(originalTransactionId)
        val replacements = splits.map { transactionsCollection().document() to it }
        db.runTransaction { transaction ->
            val current = transaction.get(original)
            check(current.exists() && current.getBoolean("isSettled") != true &&
                (current.getDouble("partialPaidAmount") ?: 0.0) == 0.0 &&
                current.getString("splitGroupId").isNullOrBlank()
            ) { "This installment changed. Reopen it before splitting." }
            val matchingPrincipal = replacements.sumOf { (_, data) -> toPaise((data["amount"] as Number).toDouble()) }
            require(replacements.size >= 2 && matchingPrincipal == toPaise(current.getDouble("amount") ?: 0.0)) {
                "The split amounts must add up to the original installment."
            }
            val createdAt = current.getTimestamp("createdAt")
            val before = current.data.orEmpty()
            val common = splits.first().filterKeys { it in setOf("transactionName", "transactionDate", "givenDate", "dueDate") }
            val allocation = LedgerChange(
                "Allocation",
                "${current.getString("accountName").orEmpty()} ${activityMoney(current.getDouble("amount") ?: 0.0)}",
                splits.joinToString(" + ") { "${it["accountName"]} ${activityMoney(it["amount"] as Number)}" }
            )
            transaction.set(activityCollection().document(), editActivity(
                current, transactionChanges(before, before + common) + allocation,
                transactionIds = replacements.map { it.first.id }
            ))
            replacements.forEach { (ref, data) ->
                transaction.set(ref, if (createdAt == null) data else data + ("createdAt" to createdAt))
            }
            transaction.delete(original)
        }.await()
    }

    suspend fun addEmiTransactionsBatch(instalments: List<Map<String, Any>>) {
        val name = (instalments.firstOrNull()?.get("transactionName") as? String)?.substringBeforeLast(" — EMI ")
        addTransactionBatch(instalments, name)
    }

    private suspend fun addTransactionBatch(rows: List<Map<String, Any>>, name: String? = null) {
        if (rows.isEmpty()) return
        val batch = db.batch()
        val ids = rows.map { data ->
            val ref = transactionsCollection().document()
            batch.set(ref, data + ("createdAt" to FieldValue.serverTimestamp()))
            ref.id
        }
        val first = rows.first()
        batch.set(activityCollection().document(), activityFields(
            LedgerAction.TRANSACTION_ADDED,
            (first["customerName"] as? String).orEmpty(),
            name ?: (first["transactionName"] as? String).orEmpty(),
            rows.sumOf { (it["amount"] as Number).toDouble() },
            rows.size,
            customerId = (first["customerId"] as? String).orEmpty(),
            transactionIds = ids
        ))
        batch.commit().await()
    }

    /**
     * Only updates the dueDate field on an EMI installment document.
     * transactionDate is computed from dueDate at read time, so no write needed for it.
     */
    suspend fun updateEmiDueDate(transactionIds: List<String>, dueDate: String) {
        editTransactions(transactionIds, mapOf("dueDate" to dueDate))
    }

    suspend fun updateTransaction(
        transactionId: String,
        transactionName: String,
        accountId: String,
        accountName: String,
        accountKind: AccountKind,
        amount: Double,
        transactionDate: String,
        personName: String = "",
        dueDate: String = ""
    ) {
        require(amount.isFinite() && amount > 0.0)
        val data = mutableMapOf<String, Any>(
            "transactionName" to transactionName,
            "accountId" to accountId,
            "accountName" to accountName,
            "accountType" to accountKind.storageValue,
            "amount" to amount,
            "transactionDate" to transactionDate,
            "givenDate" to transactionDate
        )
        if (dueDate.isNotBlank()) data["dueDate"] = dueDate
        else data["dueDate"] = FieldValue.delete()
        if (personName.isNotBlank()) data["personName"] = personName
        else data["personName"] = FieldValue.delete()

        editTransactions(listOf(transactionId), data)
    }

    private fun editActivity(
        row: DocumentSnapshot,
        changes: List<LedgerChange>,
        customerName: String? = null,
        transactionIds: List<String> = listOf(row.id)
    ) =
        activityFields(
            LedgerAction.TRANSACTION_EDITED,
            customerName ?: row.getString("customerName").orEmpty(),
            row.getString("transactionName") ?: row.getString("name").orEmpty(),
            row.getDouble("amount"),
            changes = changes,
            customerId = row.getString("customerId").orEmpty(),
            transactionIds = transactionIds
        ) + ("transactionId" to row.id)

    private suspend fun editTransactions(ids: List<String>, fields: Map<String, Any>) {
        if (ids.isEmpty()) return
        val references = ids.distinct().map { transactionsCollection().document(it) }
        fun changesFor(row: DocumentSnapshot): List<LedgerChange> {
            val before = checkNotNull(row.data) { "The transaction was deleted." }
            val amount = fields["amount"] as? Double
            require(amount == null || amount >= (row.getDouble("partialPaidAmount") ?: 0.0)) {
                "The payment exceeds the new transaction amount."
            }
            return transactionChanges(before, before + fields)
        }

        // Firestore transactions need a connection. Queue both writes together for cached offline edits.
        val first = references.first().get().await()
        if (first.metadata.isFromCache) {
            val batch = db.batch()
            val editedAt = Timestamp.now()
            val cached = listOf(first) + references.drop(1).map { it.get(Source.CACHE).await() }
            cached.forEach { row ->
                val changes = changesFor(row)
                if (changes.isNotEmpty()) {
                    batch.update(row.reference, fields)
                    batch.set(activityCollection().document(), editActivity(row, changes) + ("editedAt" to editedAt))
                }
            }
            batch.commit().await()
            return
        }

        db.runTransaction { transaction ->
            val documents = references.map(transaction::get)
            val edited = documents.map { row -> row to changesFor(row) }.filter { it.second.isNotEmpty() }
            val names = edited.mapNotNull { (row) ->
                row.getString("customerId")?.takeIf { it.isNotBlank() }
            }.distinct().associateWith { id ->
                transaction.get(customersCollection().document(id)).getString("name")
            }
            edited.forEach { (row, changes) ->
                transaction.update(row.reference, fields)
                transaction.set(activityCollection().document(), editActivity(row, changes, names[row.getString("customerId")]))
            }
        }.await()
    }

    suspend fun deleteTransactions(transactionIds: List<String>) {
        transactionDeletionReferences(transactionIds).chunked(MAX_BATCH_WRITE_COUNT / 2).forEach { chunk ->
            db.runTransaction { transaction ->
                val rows = chunk.filter { it.parent.id == "transactions" }.map(transaction::get)
                writeTransactionRemovalActivities(transaction, chunk, rows)
                chunk.forEach { transaction.delete(it) }
            }.await()
        }
    }

    private fun writeTransactionRemovalActivities(
        transaction: Transaction,
        deletedReferences: List<DocumentReference>,
        rows: List<DocumentSnapshot>
    ) {
        rows.filter { it.exists() && it.reference in deletedReferences }.forEach { row ->
            transaction.set(activityCollection().document(), activityFields(
                LedgerAction.TRANSACTION_REMOVED,
                row.getString("customerName").orEmpty(),
                row.getString("transactionName") ?: row.getString("name").orEmpty(),
                row.getDouble("amount"),
                customerId = row.getString("customerId").orEmpty(),
                transactionIds = listOf(row.id)
            ))
        }
    }

    private fun activityFields(
        action: LedgerAction,
        customerName: String,
        transactionName: String = "",
        amount: Double? = null,
        transactionCount: Int = 1,
        changes: List<LedgerChange> = emptyList(),
        customerId: String = "",
        transactionIds: List<String> = emptyList()
    ) = mapOf(
        "action" to action.name,
        "customerName" to customerName,
        "customerId" to customerId,
        "transactionName" to transactionName,
        "amount" to amount,
        "transactionCount" to transactionCount,
        "transactionIds" to transactionIds,
        "changes" to changes.map {
            mapOf("field" to it.field, "oldValue" to it.oldValue, "newValue" to it.newValue)
        },
        "occurredAt" to FieldValue.serverTimestamp()
    )

    suspend fun getActivityLog(): List<LedgerActivity> =
        activityCollection().orderBy("occurredAt", Query.Direction.DESCENDING)
            .get(Source.SERVER).await().documents.mapNotNull { document ->
                val time = document.getTimestamp("editedAt") ?: document.getTimestamp("occurredAt") ?: return@mapNotNull null
                val action = LedgerAction.entries.firstOrNull { it.name == document.getString("action") }
                    ?: return@mapNotNull null
                LedgerActivity(
                    id = document.id,
                    action = action,
                    customerName = document.getString("customerName").orEmpty(),
                    transactionName = document.getString("transactionName").orEmpty(),
                    amount = document.getDouble("amount"),
                    transactionCount = (document.getLong("transactionCount") ?: 1).toInt(),
                    occurredAt = Instant.ofEpochSecond(time.seconds, time.nanoseconds.toLong()),
                    transactionIds = (document.get("transactionIds") as? List<*>).orEmpty().filterIsInstance<String>()
                        .ifEmpty { listOfNotNull(document.getString("transactionId")?.takeIf(String::isNotBlank)) },
                    customerId = document.getString("customerId").orEmpty(),
                    accountId = document.getString("accountId").orEmpty(),
                    accountName = document.getString("accountName").orEmpty(),
                    paymentDate = document.getString("paymentDate").orEmpty(),
                    amountSettled = document.getDouble("amountSettled"),
                    accountWasStored = document.getBoolean("accountWasStored") == true,
                    fromCustomerName = document.getString("fromCustomerName").orEmpty(),
                    toCustomerName = document.getString("toCustomerName").orEmpty(),
                    changes = (document.get("changes") as? List<*>).orEmpty().mapNotNull { item ->
                        val fields = item as? Map<*, *> ?: return@mapNotNull null
                        LedgerChange(
                            fields["field"] as? String ?: return@mapNotNull null,
                            fields["oldValue"] as? String ?: return@mapNotNull null,
                            fields["newValue"] as? String ?: return@mapNotNull null
                        )
                    }
                )
            }.sortedByDescending { it.occurredAt }

    suspend fun resolveActivityTransaction(
        activity: LedgerActivity, legacyOwners: Map<String, String> = emptyMap()
    ): LedgerActivityDestination {
        val ids = activity.transactionIds.distinct().filter { it.isNotBlank() && '/' !in it }
        var row: DocumentSnapshot? = null
        for (chunk in ids.chunked(12)) {
            row = coroutineScope {
                chunk.map { id ->
                    async { transactionsCollection().document(id).get(Source.SERVER).await() }
                }.awaitAll().firstOrNull { it.exists() }
            }
            if (row != null) break
        }
        val customerId = if (row == null) activity.customerId else
            row.getString("customerId").orEmpty().ifBlank { legacyOwners[row.id].orEmpty() }
        if (customerId.isNotBlank() && '/' !in customerId) {
            val customer = customersCollection().document(customerId).get(Source.SERVER).await()
            if (!customer.exists() || customer.getBoolean("isDeleted") == true) {
                return LedgerActivityDestination.Unavailable("This customer account has been deleted.")
            }
        }
        val accountId = row?.getString("accountId") ?: activity.accountId
        if (accountId.isNotBlank() && '/' !in accountId) {
            val account = accountsCollection().document(accountId).get(Source.SERVER).await()
            if (account.getBoolean("isDeleted") == true ||
                (accountId == activity.accountId && activity.accountWasStored && !account.exists())) {
                return LedgerActivityDestination.Unavailable("This account has been deleted.")
            }
        }
        return when {
            row == null -> LedgerActivityDestination.Unavailable(
                if (ids.isEmpty() && activity.action != LedgerAction.TRANSACTION_REMOVED)
                    "This older activity entry has no saved transaction link."
                else "This transaction has been deleted."
            )
            customerId.isBlank() || '/' in customerId ->
                LedgerActivityDestination.Unavailable("This transaction is no longer linked to an active customer.")
            else -> LedgerActivityDestination.Transaction(customerId, row.id, row.getBoolean("isSettled") == true)
        }
    }

    suspend fun deleteTransaction(transactionId: String) {
        deleteTransactions(listOf(transactionId))
    }

    private suspend fun transactionDeletionReferences(ids: List<String>): List<DocumentReference> =
        ids.distinct().chunked(12).flatMap { chunk ->
            coroutineScope {
                chunk.map { id -> async {
                    val settlements = settlementHistoryCollection(id).get(Source.SERVER).await().documents
                    val transfers = transferHistoryCollection(id).get(Source.SERVER).await().documents
                    (settlements + transfers).map { it.reference } + transactionsCollection().document(id)
                } }.awaitAll().flatten()
            }
        }

    suspend fun transferTransaction(
        transactionId: String,
        newCustomerId: String,
        newCustomerName: String,
        oldCustomerId: String,
        oldCustomerName: String
    ) {
        if (oldCustomerId == newCustomerId) return
        val transactions = transactionsCollection()
        val original = transactions.document(transactionId).get().await()
        check(original.exists()) { "This transaction has been deleted." }
        val groups = listOf("splitGroupId", "emiGroupId").associateWith { original.getString(it).orEmpty() }
        val siblings = coroutineScope {
            groups.filterValues { it.isNotBlank() }.map { (field, id) ->
                async { transactions.whereEqualTo(field, id).get().await().documents }
            }.awaitAll().flatten()
        }
        val references = (listOf(original) + siblings).distinctBy { it.id }.map { it.reference }
        check(references.size * 2 < MAX_BATCH_WRITE_COUNT) { "This transfer has too many entries." }

        val source = customersCollection().document(oldCustomerId)
        val destination = customersCollection().document(newCustomerId)
        val activity = activityCollection().document()
        val requestedAt = Timestamp.now()

        fun applyTransfer(
            rows: List<DocumentSnapshot>, from: DocumentSnapshot?, to: DocumentSnapshot, occurredAt: Any,
            move: (DocumentReference, Map<String, Any>) -> Unit,
            record: (DocumentReference, Map<String, Any?>) -> Unit
        ) {
            check(to.exists() && to.getBoolean("isDeleted") != true) { "The destination customer is no longer active." }
            val first = rows.first()
            check(rows.all { it.exists() } && groups.all { (field, id) -> first.getString(field).orEmpty() == id }) {
                "The transaction changed. Reopen it before transferring."
            }
            if (rows.all { it.getString("customerId") == newCustomerId }) return
            val fromName = from?.getString("name") ?: oldCustomerName.ifBlank { first.getString("customerName").orEmpty() }
            val toName = to.getString("name") ?: newCustomerName
            check(rows.all { row ->
                val owner = row.getString("customerId").orEmpty()
                owner == oldCustomerId || (owner.isBlank() && row.getBoolean("legacyUnassigned") != true &&
                    row.getString("customerName").orEmpty().trim().equals(fromName.trim(), ignoreCase = true))
            }) { "A transaction changed owners. Reopen it before transferring." }

            val ids = rows.map { it.id }
            val history = mapOf(
                "fromCustomerId" to oldCustomerId, "fromCustomerName" to fromName,
                "toCustomerId" to newCustomerId, "toCustomerName" to toName,
                "transactionIds" to ids, "timestamp" to occurredAt
            )
            val fields = mapOf("customerId" to newCustomerId, "customerName" to toName)
            rows.forEach { row ->
                move(row.reference, fields)
                record(transferHistoryCollection(row.id).document(activity.id), history)
            }
            record(activity, activityFields(
                LedgerAction.TRANSACTION_TRANSFERRED,
                customerName = toName,
                transactionName = first.getString("transactionName") ?: first.getString("name").orEmpty(),
                amount = rows.sumOf { it.getDouble("amount") ?: 0.0 },
                transactionCount = ids.size,
                customerId = newCustomerId,
                transactionIds = ids
            ) + mapOf(
                "fromCustomerId" to oldCustomerId, "fromCustomerName" to fromName,
                "toCustomerId" to newCustomerId, "toCustomerName" to toName,
                "occurredAt" to occurredAt
            ))
        }

        if (original.metadata.isFromCache) {
            val rows = (listOf(original) + siblings).distinctBy { it.id }
            val from = source.get(Source.CACHE).await()
            val to = destination.get(Source.CACHE).await()
            // Queue the ownership changes and both histories together when offline.
            val batch = db.batch()
            applyTransfer(rows, from, to, requestedAt, { ref, fields -> batch.update(ref, fields) },
                { ref, fields -> batch.set(ref, fields) })
            batch.commit().await()
        } else {
            db.runTransaction { transaction ->
                val rows = references.map(transaction::get)
                val from = transaction.get(source)
                val to = transaction.get(destination)
                applyTransfer(rows, from, to, FieldValue.serverTimestamp(), { ref, fields -> transaction.update(ref, fields) },
                    { ref, fields -> transaction.set(ref, fields) })
            }.await()
        }
    }

    suspend fun addPartialPayment(transactionId: String, amount: Double, date: String) {
        val amountPaise = toPaise(amount)
        require(amountPaise > 0) { "Enter a positive payment amount." }
        val ref = transactionsCollection().document(transactionId)
        val historyRef = settlementHistoryCollection(transactionId).document()
        db.runTransaction { transaction ->
            val current = transaction.get(ref)
            check(current.exists() && current.getBoolean("isSettled") != true) {
                "This transaction is no longer unpaid."
            }
            val due = toPaise(current.getDouble("amount") ?: 0.0) -
                toPaise(current.getDouble("partialPaidAmount") ?: 0.0)
            require(amountPaise <= due) { "The amount exceeds the current balance." }
            val storedAccounts = storedActivityAccounts(transaction, listOf(current))
            if (amountPaise == due) writeSettlement(transaction, current, historyRef, true, date, storedAccounts)
            else writePartialPayment(transaction, current, historyRef, amountPaise, date, storedAccounts)
        }.await()
    }

    suspend fun applyAccountPayment(
        customerId: String,
        accountId: String,
        orderedTransactionIds: List<String>,
        amount: Double,
        date: String
    ) {
        val amountPaise = toPaise(amount)
        require(amountPaise > 0) { "Enter a positive payment amount." }
        val transactionRefs = orderedTransactionIds.distinct().map { id ->
            transactionsCollection().document(id) to settlementHistoryCollection(id).document()
        }
        db.runTransaction { transaction ->
            // Read all candidate rows before scheduling writes. Firestore can retry on concurrent edits.
            val candidates = transactionRefs.map { (ref, history) -> transaction.get(ref) to history }
            val storedAccounts = storedActivityAccounts(transaction, candidates.map { it.first })
            var remaining = amountPaise
            var applied = 0
            for ((current, historyRef) in candidates) {
                if (remaining == 0L) break
                val owner = current.getString("customerId")
                if (!current.exists() || current.getBoolean("isSettled") == true ||
                    current.getString("accountId") != accountId ||
                    (!owner.isNullOrBlank() && owner != customerId)
                ) continue
                val due = toPaise(current.getDouble("amount") ?: 0.0) -
                    toPaise(current.getDouble("partialPaidAmount") ?: 0.0)
                if (due <= 0) continue
                check(++applied <= MAX_BATCH_WRITE_COUNT / 3) {
                    "This payment covers too many transactions. Record a smaller payment."
                }
                val allocated = minOf(remaining, due)
                if (allocated == due) writeSettlement(transaction, current, historyRef, true, date, storedAccounts)
                else writePartialPayment(transaction, current, historyRef, allocated, date, storedAccounts)
                remaining -= allocated
            }
            check(remaining == 0L) { "The outstanding balance changed. Review it and try again." }
        }.await()
    }

    private fun writePartialPayment(
        transaction: Transaction,
        document: DocumentSnapshot,
        historyRef: DocumentReference,
        amountPaise: Long,
        date: String,
        storedAccounts: Set<String>
    ) {
        val previousPaise = toPaise(document.getDouble("partialPaidAmount") ?: 0.0)
        val newPaid = (previousPaise + amountPaise) / 100.0
        transaction.update(document.reference, mapOf(
            "partialPaidAmount" to newPaid,
            "lastPartialPaymentDate" to date
        ))
        transaction.set(historyRef, settlementHistoryFields(
            document, "partial", amountPaise / 100.0, previousPaise / 100.0,
            newPaid, false, date
        ))
        writeSettlementActivity(transaction, document, historyRef, LedgerAction.TRANSACTION_PARTIALLY_SETTLED,
            amountPaise / 100.0, date, storedAccounts)
    }

    private fun storedActivityAccounts(transaction: Transaction, rows: List<DocumentSnapshot>): Set<String> =
        rows.mapNotNull { row -> row.getString("accountId")?.takeIf { it.isNotBlank() && '/' !in it } }
            .distinct().filterTo(mutableSetOf()) { id ->
                IndianAccountCatalog.optionById(id) == null &&
                    transaction.get(accountsCollection().document(id)).exists()
            }

    private fun writeSettlementActivity(
        transaction: Transaction, row: DocumentSnapshot, history: DocumentReference,
        action: LedgerAction, settled: Double?, date: String, storedAccounts: Set<String>
    ) {
        val accountId = row.getString("accountId").orEmpty()
        transaction.set(activityCollection().document(history.id), activityFields(
            action,
            row.getString("customerName").orEmpty(),
            row.getString("transactionName") ?: row.getString("name").orEmpty(),
            customerId = row.getString("customerId").orEmpty(),
            transactionIds = listOf(row.id)
        ) + mapOf(
            "accountId" to accountId,
            "accountName" to (row.getString("accountName") ?: IndianAccountCatalog.optionById(accountId)?.name.orEmpty()),
            "accountWasStored" to (accountId in storedAccounts),
            "amountSettled" to settled,
            "paymentDate" to date
        ))
    }

    private fun toPaise(amount: Double): Long {
        require(amount.isFinite() && amount in 0.0..(Long.MAX_VALUE / 100.0)) { "Invalid amount." }
        return Math.round(amount * 100)
    }

    suspend fun addPayment(
        accountId: String,
        accountName: String,
        accountKind: AccountKind,
        amount: Double,
        date: String
    ) {
        val data = hashMapOf(
            "accountId" to accountId,
            "accountName" to accountName,
            "accountType" to accountKind.storageValue,
            "amount" to amount,
            "date" to date
        )

        paymentsCollection().add(data).await()
    }

    // ── Savings ───────────────────────────────────────────────────────────────

    suspend fun addSavingsEntry(
        customerId: String,
        customerName: String,
        amount: Double,
        type: SavingsType,
        note: String,
        date: String,
        bankAccountId: String = "",
        bankAccountName: String = ""
    ) {
        savingsCollection().add(
            hashMapOf(
                "customerId"      to customerId,
                "customerName"    to customerName,
                "amount"          to amount,
                "type"            to type.storageValue,
                "note"            to note,
                "date"            to date,
                "bankAccountId"   to bankAccountId,
                "bankAccountName" to bankAccountName
            )
        ).await()
    }

    suspend fun deleteSavingsEntry(entryId: String) {
        savingsCollection().document(entryId).delete().await()
    }

    fun listenAllData(
        onStatus: (LedgerCloudState) -> Unit = {},
        onResult: (AppData) -> Unit
    ): List<com.google.firebase.firestore.ListenerRegistration> {
        val collections = listOf("customers", "accounts", "transactions", "payments", "savings")
        val snapshots = mutableMapOf<String, QuerySnapshot>()
        val states = mutableMapOf<String, LedgerCloudState>()
        var snapshotVersion = 0L

        fun publishStatus() {
            onStatus(when {
                LedgerCloudState.ERROR in states.values -> LedgerCloudState.ERROR
                LedgerCloudState.PENDING in states.values -> LedgerCloudState.PENDING
                LedgerCloudState.CACHED in states.values -> LedgerCloudState.CACHED
                states.size < collections.size -> LedgerCloudState.CONNECTING
                else -> LedgerCloudState.CURRENT
            })
        }

        return collections.map { name ->
            userRoot().collection(name).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null || snapshot == null) {
                    states[name] = LedgerCloudState.ERROR
                    publishStatus()
                    return@addSnapshotListener
                }
                states[name] = when {
                    snapshot.metadata.hasPendingWrites() -> LedgerCloudState.PENDING
                    snapshot.metadata.isFromCache -> LedgerCloudState.CACHED
                    else -> LedgerCloudState.CURRENT
                }
                publishStatus()
                snapshots[name] = snapshot
                if (snapshots.size != collections.size) return@addSnapshotListener
                if (snapshotVersion == 0L) {
                    // An empty initial cache also occurs on a fresh device with a populated server ledger.
                    val hasCachedLedger = listOf("transactions", "payments", "savings").any { !snapshots.getValue(it).isEmpty } ||
                        snapshots.getValue("accounts").documents.any { (it.getDouble("dueAmount") ?: 0.0) != 0.0 } ||
                        snapshots.getValue("customers").documents.any { (it.getDouble("creditDueAmount") ?: 0.0) != 0.0 }
                    val allServer = snapshots.values.none { it.metadata.isFromCache }
                    val populatedCache = hasCachedLedger && snapshots.values.all { it.metadata.isFromCache }
                    if (!allServer && !populatedCache) return@addSnapshotListener
                } else if (snapshot.documentChanges.isEmpty()) {
                    // An acknowledgement updates the status without rebuilding the visible ledger.
                    return@addSnapshotListener
                }
                onResult(buildAppData(
                    customers = snapshots.getValue("customers").documents,
                    accounts = snapshots.getValue("accounts").documents,
                    transactions = snapshots.getValue("transactions").documents,
                    payments = snapshots.getValue("payments").documents,
                    savings = snapshots.getValue("savings").documents,
                    snapshotVersion = ++snapshotVersion
                ))
            }
        }
    }

    suspend fun syncLedger() {
        coroutineScope {
            val pendingWrites = db.waitForPendingWrites()
            // The active listeners deliver the refreshed snapshots to the UI.
            listOf(
                customersCollection(),
                accountsCollection(),
                transactionsCollection(),
                paymentsCollection(),
                savingsCollection()
            ).map { collection ->
                async { collection.get(Source.SERVER).await() }
            }.awaitAll()
            pendingWrites.await()
        }
    }

    suspend fun exportBackup(
        profile: Map<String, Any?> = emptyMap(),
        settings: Map<String, Any?> = emptyMap(),
        source: Source = Source.SERVER
    ): FirestoreBackupPayload {
        // Start independent account-scoped reads together, then join them to build the same payload.
        val customersRead = customersCollection().get(source)
        val accountsRead = accountsCollection().get(source)
        val transactionsRead = transactionsCollection().get(source)
        val paymentsRead = paymentsCollection().get(source)
        val savingsRead = savingsCollection().get(source)
        val activityRead = activityCollection().get(source)
        val customers = customersRead.await().documents.map { document ->
            BackupRecord(
                id = document.id,
                fields = mapOf(
                    "name" to document.getString("name").orEmpty(),
                    "creditDueAmount" to (document.getDouble("creditDueAmount") ?: 0.0),
                    "isDeleted" to (document.getBoolean("isDeleted") == true)
                )
            )
        }
        val customerNames = customers.associate { it.id to it.fields["name"] }
        val accounts = accountsRead.await().documents.map { document ->
            BackupRecord(
                id = document.id,
                fields = mapOf(
                    "name" to document.getString("name").orEmpty(),
                    "accountType" to (
                        document.getString("accountType")
                            ?: document.getString("type")
                            ?: AccountKind.CREDIT_CARD.storageValue
                        ),
                    "dueAmount" to (document.getDouble("dueAmount") ?: 0.0),
                    "dueDate" to document.getString("dueDate").orEmpty(),
                    "remindersEnabled" to (document.getBoolean("remindersEnabled") == true),
                    "reminderEmail" to document.getString("reminderEmail").orEmpty(),
                    "reminderWhatsApp" to document.getString("reminderWhatsApp").orEmpty()
                )
            )
        }
        val transactions = transactionsRead.await().documents.map { document ->
            BackupRecord(
                id = document.id,
                fields = mapOf(
                    "customerId" to document.getString("customerId").orEmpty(),
                    "transactionName" to (
                        document.getString("transactionName")
                            ?: document.getString("name")
                            ?: ""
                        ),
                    "accountId" to document.getString("accountId").orEmpty(),
                    "accountName" to document.getString("accountName").orEmpty(),
                    "accountType" to document.getString("accountType").orEmpty(),
                    "customerName" to (customerNames[document.getString("customerId")] ?: document.getString("customerName").orEmpty()),
                    "legacyUnassigned" to (document.getBoolean("legacyUnassigned") == true),
                    "amount" to (document.getDouble("amount") ?: 0.0),
                    "transactionDate" to (
                        document.getString("transactionDate")
                            ?: document.getString("givenDate")
                            ?: ""
                        ),
                    "givenDate" to (
                        document.getString("givenDate")
                            ?: document.getString("transactionDate")
                            ?: ""
                        ),
                    "isSettled" to (document.getBoolean("isSettled") == true),
                    "settledDate" to document.getString("settledDate").orEmpty(),
                    "dueDate" to document.getString("dueDate").orEmpty(),
                    "createdAt" to document.getTimestamp("createdAt"),
                    "partialPaidAmount" to (document.getDouble("partialPaidAmount") ?: 0.0),
                    "lastPartialPaymentDate" to document.getString("lastPartialPaymentDate").orEmpty(),
                    "emiGroupId" to document.getString("emiGroupId").orEmpty(),
                    "emiIndex" to (document.getLong("emiIndex") ?: 0L),
                    "emiTotal" to (document.getLong("emiTotal") ?: 0L),
                    "personName" to document.getString("personName").orEmpty(),
                    "splitGroupId" to document.getString("splitGroupId").orEmpty()
                )
            )
        }
        val payments = paymentsRead.await().documents.map { document ->
            BackupRecord(
                id = document.id,
                fields = mapOf(
                    "accountId" to document.getString("accountId").orEmpty(),
                    "accountName" to document.getString("accountName").orEmpty(),
                    "accountType" to document.getString("accountType").orEmpty(),
                    "amount" to (document.getDouble("amount") ?: 0.0),
                    "date" to document.getString("date").orEmpty()
                )
            )
        }

        val savings = savingsRead.await().documents.map { document ->
            BackupRecord(
                id = document.id,
                fields = mapOf(
                    "customerId"   to document.getString("customerId").orEmpty(),
                    "customerName" to (customerNames[document.getString("customerId")] ?: document.getString("customerName").orEmpty()),
                    "amount"       to (document.getDouble("amount") ?: 0.0),
                    "type"         to document.getString("type").orEmpty(),
                    "note"         to document.getString("note").orEmpty(),
                    "date"         to document.getString("date").orEmpty(),
                    "bankAccountId" to document.getString("bankAccountId").orEmpty(),
                    "bankAccountName" to document.getString("bankAccountName").orEmpty()
                )
            )
        }

        val history = transactions.chunked(12).flatMap { chunk ->
            coroutineScope {
                chunk.map { record ->
                    async {
                        val settlementRead = settlementHistoryCollection(record.id).get(source)
                        val transfers = transferHistoryCollection(record.id).get(source).await().documents
                        val settlements = settlementRead.await().documents
                        if (settlements.isEmpty() && transfers.isEmpty()) null
                        else BackupTransactionHistory(
                            transactionId = record.id,
                            settlements = settlements.map { BackupRecord(it.id, it.data.orEmpty()) },
                            transfers = transfers.map { BackupRecord(it.id, it.data.orEmpty()) }
                        )
                    }
                }.awaitAll().filterNotNull()
            }
        }

        return FirestoreBackupPayload(
            exportedAt = Instant.now().toString(),
            profile = profile,
            settings = settings,
            customers = customers,
            accounts = accounts,
            transactions = transactions,
            payments = payments,
            savings = savings,
            transactionHistory = history,
            activityLog = activityRead.await().documents.map {
                BackupRecord(it.id, it.data.orEmpty())
            }
        )
    }

    // A Firestore transaction is atomic for one chunk. Retain the original values
    // for earlier chunks so a failed large import can undo exactly what it wrote.
    suspend fun restoreBackup(payload: FirestoreBackupPayload) = withContext(NonCancellable) {
        val applied = mutableListOf<List<RestoreChange>>()
        try {
            buildPendingWrites(payload).chunked(MAX_BATCH_WRITE_COUNT).forEach { chunk ->
                applied += db.runTransaction { transaction ->
                    val changes = chunk.map { write ->
                        val before = transaction.get(write.reference).data
                        RestoreChange(write.reference, before, before.orEmpty() + write.fields)
                    }
                    changes.forEach { transaction.set(it.reference, it.after) }
                    changes
                }.await()
            }
        } catch (failure: Exception) {
            var rollbackIncomplete = false
            for (chunk in applied.asReversed()) {
                try {
                    val complete = db.runTransaction { transaction ->
                        val unchanged = chunk.filter { transaction.get(it.reference).data == it.after }
                        unchanged.forEach { change ->
                            if (change.before == null) transaction.delete(change.reference)
                            else transaction.set(change.reference, change.before)
                        }
                        unchanged.size == chunk.size
                    }.await()
                    if (!complete) rollbackIncomplete = true
                } catch (rollbackFailure: Exception) {
                    rollbackIncomplete = true
                    failure.addSuppressed(rollbackFailure)
                }
            }
            if (rollbackIncomplete) {
                throw IllegalStateException(
                    "Restore failed and some records could not be rolled back. Check your ledger before retrying.",
                    failure
                )
            }
            throw failure
        }
    }

    private data class RestoreChange(
        val reference: DocumentReference,
        val before: Map<String, Any>?,
        val after: Map<String, Any?>
    )

    private data class PendingWrite(
        val reference: DocumentReference,
        val fields: Map<String, Any?>
    )

    private fun buildPendingWrites(payload: FirestoreBackupPayload): List<PendingWrite> {
        return buildList {
            val profile = payload.profile.filterKeys { it != "phoneNumber" && it != "uid" }
                .filterValues { it != null }
            if (profile.isNotEmpty()) {
                add(PendingWrite(userRoot().collection("profile").document("main"), profile + ("uid" to userId)))
            }

            payload.customers.forEach { record ->
                add(
                    PendingWrite(
                        reference = customersCollection().document(record.id),
                        fields = record.fields.filterValues { it != null }
                    )
                )
            }

            payload.accounts.forEach { record ->
                add(
                    PendingWrite(
                        reference = accountsCollection().document(record.id),
                        fields = record.fields.filterValues { it != null }
                    )
                )
            }

            payload.transactions.forEach { record ->
                add(
                    PendingWrite(
                        reference = transactionsCollection().document(record.id),
                        fields = record.fields.filterValues { it != null }
                    )
                )
            }

            payload.payments.forEach { record ->
                add(
                    PendingWrite(
                        reference = paymentsCollection().document(record.id),
                        fields = record.fields.filterValues { it != null }
                    )
                )
            }

            payload.savings.forEach { record ->
                add(
                    PendingWrite(
                        reference = savingsCollection().document(record.id),
                        fields = record.fields.filterValues { it != null }
                    )
                )
            }
            payload.transactionHistory.forEach { history ->
                val settlementRecords = settlementHistoryCollection(history.transactionId)
                val transferRecords = transferHistoryCollection(history.transactionId)
                history.settlements.forEach { record ->
                    add(PendingWrite(settlementRecords.document(record.id), record.fields))
                }
                history.transfers.forEach { record ->
                    add(PendingWrite(transferRecords.document(record.id), record.fields))
                }
            }
            payload.activityLog.forEach { record ->
                add(PendingWrite(activityCollection().document(record.id), record.fields))
            }
        }
    }

    private companion object {
        const val MAX_BATCH_WRITE_COUNT = 400
    }

    private fun buildAppData(
        customers: List<DocumentSnapshot>,
        accounts: List<DocumentSnapshot>,
        transactions: List<DocumentSnapshot>,
        payments: List<DocumentSnapshot>,
        savings: List<DocumentSnapshot>,
        snapshotVersion: Long = 0L
    ): AppData {
        val accountTotals = linkedMapOf<String, RunningAccountTotal>()

        IndianAccountCatalog.all.forEach { option ->
            accountTotals[option.id] = RunningAccountTotal(
                id = option.id,
                name = option.name,
                accountKind = option.accountKind
            )
        }

        accounts.forEach { account ->
            val name = account.getString("name").orEmpty()
            if (name.isBlank()) return@forEach

            val accountKind = AccountKind.fromStorage(
                account.getString("accountType") ?: account.getString("type")
            )
            val accountTotal = accountTotals.getOrPut(account.id) {
                RunningAccountTotal(
                    id = account.id,
                    name = name,
                    accountKind = accountKind
                )
            }
            // Note: totalUsed is accumulated from transactions, not stored on the account doc
            accountTotal.dueAmount = account.getDouble("dueAmount") ?: 0.0
            accountTotal.dueDate = account.getString("dueDate").orEmpty()
            accountTotal.remindersEnabled = account.getBoolean("remindersEnabled") == true
            accountTotal.reminderEmail = account.getString("reminderEmail").orEmpty()
            accountTotal.reminderWhatsApp = account.getString("reminderWhatsApp").orEmpty()
        }

        val customerTotals = linkedMapOf<String, RunningCustomerTotal>()
        val deletedCustomerTotals = linkedMapOf<String, RunningCustomerTotal>()
        val customerIdsByName = mutableMapOf<String, MutableList<String>>()
        val deletedCustomerIds = mutableSetOf<String>()

        customers.forEach { customer ->
            val name = customer.getString("name").orEmpty()
            if (name.isBlank()) return@forEach

            val isDeleted = customer.getBoolean("isDeleted") == true
            val targetMap = if (isDeleted) deletedCustomerTotals else customerTotals

            targetMap[customer.id] = RunningCustomerTotal(
                id = customer.id,
                name = name,
                manualPaidAmount = customer.getDouble("creditDueAmount")
                    ?: customer.getDouble("dueAmount")
                    ?: 0.0,
                isDeleted = isDeleted
            )

            customerIdsByName.getOrPut(name.trim().lowercase()) { mutableListOf() }.add(customer.id)
            if (isDeleted) deletedCustomerIds.add(customer.id)
        }

        transactions.forEach { transaction ->
            val accountId = transaction.getString("accountId").orEmpty()
            val amount = transaction.getDouble("amount") ?: 0.0
            val splitGroupId = transaction.getString("splitGroupId").orEmpty()
            // Allow split parts with blank accountId to still be attached to the customer
            if (amount <= 0.0) return@forEach
            if (accountId.isBlank() && splitGroupId.isBlank()) return@forEach

            val fallbackOption = IndianAccountCatalog.optionById(accountId)
            val accountKind = AccountKind.fromStorage(
                transaction.getString("accountType") ?: fallbackOption?.accountKind?.storageValue
            )
            val accountName = transaction.getString("accountName")
                ?: fallbackOption?.name
                ?: accountId

            val customerName = transaction.getString("customerName").orEmpty()
            if (customerName.isNotBlank()) {
                val storedCustomerId = transaction.getString("customerId").orEmpty()
                val customerId = storedCustomerId.ifBlank {
                    val mayAssignLegacy = transaction.getBoolean("legacyUnassigned") != true
                    val matchingId = customerIdsByName[customerName.trim().lowercase()]?.singleOrNull()
                    matchingId?.takeIf { mayAssignLegacy } ?: legacyCustomerId(customerName)
                }

                val isDeleted = customerId in deletedCustomerIds
                val emiGroupId = transaction.getString("emiGroupId").orEmpty()
                val transactionDateStr = transaction.getString("transactionDate")
                    ?: transaction.getString("givenDate") ?: ""
                val isFutureEmi = isFutureScheduledEmi(
                    transactionDate = transactionDateStr,
                    emiGroupId = emiGroupId,
                    dueDate = transaction.getString("dueDate").orEmpty()
                )

                if (!isDeleted && !isFutureEmi) {
                    // Only bank/credit card transactions affect account totals
                    if (accountKind != AccountKind.PERSON) {
                        val accountTotal = accountTotals.getOrPut(accountId) {
                            RunningAccountTotal(
                                id = accountId,
                                name = accountName,
                                accountKind = accountKind
                            )
                        }
                        accountTotal.totalUsed += amount

                        // Customer partial payments and settlements reduce the outstanding balance
                        val partialPaid = transaction.getDouble("partialPaidAmount") ?: 0.0
                        val isSettledTx = transaction.getBoolean("isSettled") == true
                        when {
                            isSettledTx -> accountTotal.customerPaid += amount
                            partialPaid > 0.0 -> accountTotal.customerPaid += partialPaid
                        }
                    }
                }

                val targetCustomers = if (isDeleted) deletedCustomerTotals else customerTotals
                // Only attach to customers that actually exist — prevents phantom/duplicate entries
                val customerTotal = targetCustomers[customerId] ?: return@forEach
                if (!isFutureEmi) {
                    customerTotal.totalAmount += amount
                }
                val isSettled = transaction.getBoolean("isSettled") == true
                if (isSettled && !isFutureEmi) {
                    customerTotal.settledTransactionAmount += amount
                }

                customerTotal.transactions.add(
                    CustomerTransaction(
                        id = transaction.id,
                        customerId = customerId,
                        name = transaction.getString("transactionName")
                            ?: transaction.getString("name")
                            ?: accountName,
                        accountId = accountId,
                        accountName = accountName,
                        accountKind = accountKind,
                        amount = amount,
                        _transactionDate = transaction.getString("transactionDate")
                            ?: transaction.getString("givenDate")
                            ?: "",
                        isSettled = isSettled,
                        settledDate = transaction.getString("settledDate").orEmpty(),
                        partialPaidAmount = transaction.getDouble("partialPaidAmount") ?: 0.0,
                        lastPartialPaymentDate = transaction.getString("lastPartialPaymentDate").orEmpty(),
                        dueDate = transaction.getString("dueDate").orEmpty(),
                        personName = transaction.getString("personName").orEmpty(),
                        splitGroupId = transaction.getString("splitGroupId").orEmpty(),
                        emiGroupId = transaction.getString("emiGroupId").orEmpty(),
                        emiIndex = (transaction.getLong("emiIndex") ?: 0L).toInt(),
                        emiTotal = (transaction.getLong("emiTotal") ?: 0L).toInt(),
                        createdAt = transaction.getTimestamp("createdAt")?.let {
                            Instant.ofEpochSecond(it.seconds, it.nanoseconds.toLong())
                        }
                    )
                )
            }
        }

        payments.forEach { payment ->
            val accountId = payment.getString("accountId").orEmpty()
            val amount = payment.getDouble("amount") ?: 0.0
            if (accountId.isBlank() || amount <= 0.0) return@forEach

            val fallbackOption = IndianAccountCatalog.optionById(accountId)
            val accountKind = AccountKind.fromStorage(
                payment.getString("accountType") ?: fallbackOption?.accountKind?.storageValue
            )
            val accountName = payment.getString("accountName")
                ?: fallbackOption?.name
                ?: accountId

            val accountTotal = accountTotals.getOrPut(accountId) {
                RunningAccountTotal(
                    id = accountId,
                    name = accountName,
                    accountKind = accountKind
                )
            }
            accountTotal.totalPaid += amount
        }

        val accountSummaries = accountTotals.values.map { total ->
            // payable = what customers still owe (used - customer paid)
            // pending = owner's personal payments toward the account bill
            val customerOutstanding = (total.totalUsed - total.customerPaid).coerceAtLeast(0.0)
            CardSummary(
                id = total.id,
                name = total.name,
                accountKind = total.accountKind,
                bill = total.totalUsed,
                pending = total.totalPaid,
                payable = customerOutstanding,
                dueAmount = total.dueAmount,
                dueDate = total.dueDate,
                remindersEnabled = total.remindersEnabled,
                reminderEmail = total.reminderEmail,
                reminderWhatsApp = total.reminderWhatsApp
            )
        }

        // Attach savings entries to customers
        savings.forEach { doc ->
            val customerId = doc.getString("customerId").orEmpty()
            val amount = doc.getDouble("amount") ?: 0.0
            if (customerId.isBlank() || amount <= 0.0) return@forEach
            val entry = SavingsEntry(
                id = doc.id,
                customerId = customerId,
                customerName = doc.getString("customerName").orEmpty(),
                amount = amount,
                type = SavingsType.fromStorage(doc.getString("type")),
                note = doc.getString("note").orEmpty(),
                date = doc.getString("date").orEmpty(),
                bankAccountId = doc.getString("bankAccountId").orEmpty(),
                bankAccountName = doc.getString("bankAccountName").orEmpty()
            )
            customerTotals[customerId]?.savingsEntries?.add(entry)
            deletedCustomerTotals[customerId]?.savingsEntries?.add(entry)
        }

        val customerSummaries = customerTotals.values.map { total -> total.toSummary(snapshotVersion) }
        val deletedCustomerSummaries = deletedCustomerTotals.values.map { total -> total.toSummary(snapshotVersion) }

        return AppData(
            accounts = accountSummaries,
            customers = customerSummaries,
            deletedCustomers = deletedCustomerSummaries
        )
    }

    private fun RunningCustomerTotal.toSummary(snapshotVersion: Long = 0L): CustomerSummary {
        // totalAmount already excludes future EMIs (set in buildAppData)
        // Use isVisibleInTransactions() which includes the 20-day early-show rule
        val visibleTxns = transactions.filter { t -> t.isVisibleInTransactions() }
        // For settled transactions: count the full amount (partial is subsumed by settlement)
        // For unsettled transactions: count only partial paid amount
        val totalPartialPaid = visibleTxns
            .filter { !it.isSettled }
            .sumOf { it.partialPaidAmount }
        val customerPaidAmount = manualPaidAmount + settledTransactionAmount + totalPartialPaid
        val sortedSavings = savingsEntries.sortedByDescending { it.date }
        val savingsBalance = sortedSavings.sumOf {
            if (it.type == SavingsType.DEPOSIT) it.amount else -it.amount
        }
        return CustomerSummary(
            id = id,
            name = name,
            totalAmount = totalAmount,
            creditDueAmount = customerPaidAmount,
            manualPaidAmount = manualPaidAmount,
            settledTransactionAmount = settledTransactionAmount,
            partialPaidAmount = totalPartialPaid,
            balance = totalAmount - customerPaidAmount,
            transactions = transactions.sortedWith(
                compareByDescending<CustomerTransaction> { it.transactionDate }
                    .thenByDescending { it.id }
            ),
            isDeleted = isDeleted,
            savingsBalance = savingsBalance,
            savingsEntries = sortedSavings,
            snapshotVersion = snapshotVersion
        )
    }

    private fun userRoot() = db.collection("users")
        .document(userId)

    private fun customersCollection() = userRoot()
        .collection("customers")

    private fun accountsCollection() = userRoot()
        .collection("accounts")

    private fun transactionsCollection() = userRoot()
        .collection("transactions")

    private fun activityCollection() = userRoot().collection("activityLog")

    private fun paymentsCollection() = userRoot()
        .collection("payments")

    private fun savingsCollection() = userRoot()
        .collection("savings")

    private fun settlementHistoryCollection(transactionId: String) =
        transactionsCollection().document(transactionId).collection("settlementHistory")

    private fun transferHistoryCollection(transactionId: String) =
        transactionsCollection().document(transactionId).collection("transferHistory")

    suspend fun getTransferHistory(transactionId: String): List<TransferHistoryEntry> {
        val snap = transferHistoryCollection(transactionId)
            .orderBy("timestamp", com.google.firebase.firestore.Query.Direction.ASCENDING)
            .get()
            .await()
        return snap.documents.map { doc ->
            val ts = doc.getTimestamp("timestamp")
            val millis = ts?.toDate()?.time ?: 0L
            TransferHistoryEntry(
                id = doc.id,
                fromCustomerId = doc.getString("fromCustomerId") ?: "",
                fromCustomerName = doc.getString("fromCustomerName") ?: "",
                toCustomerId = doc.getString("toCustomerId") ?: "",
                toCustomerName = doc.getString("toCustomerName") ?: "",
                transactionIds = (doc.get("transactionIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                timestamp = millis
            )
        }
    }

    private fun settlementHistoryFields(
        document: DocumentSnapshot,
        type: String,
        amount: Double,
        previousPartialPaid: Double,
        newPartialPaid: Double,
        newIsSettled: Boolean,
        date: String
    ): Map<String, Any> = mapOf(
        "transactionId" to document.id,
        "customerId" to document.getString("customerId").orEmpty(),
        "type" to type,
        "amount" to amount,
        "previousPartialPaid" to previousPartialPaid,
        "newPartialPaid" to newPartialPaid,
        "previousIsSettled" to (document.getBoolean("isSettled") == true),
        "newIsSettled" to newIsSettled,
        "date" to date,
        "timestamp" to FieldValue.serverTimestamp()
    )

    suspend fun getSettlementHistory(transactionId: String): List<SettlementHistoryEntry> {
        val snap = settlementHistoryCollection(transactionId)
            .orderBy("timestamp", com.google.firebase.firestore.Query.Direction.ASCENDING)
            .get()
            .await()
        return snap.documents.map { doc ->
            SettlementHistoryEntry(
                id = doc.id,
                transactionId = doc.getString("transactionId") ?: "",
                customerId = doc.getString("customerId") ?: "",
                type = doc.getString("type") ?: "",
                amount = doc.getDouble("amount") ?: 0.0,
                previousPartialPaid = doc.getDouble("previousPartialPaid") ?: 0.0,
                newPartialPaid = doc.getDouble("newPartialPaid") ?: 0.0,
                previousIsSettled = doc.getBoolean("previousIsSettled") == true,
                newIsSettled = doc.getBoolean("newIsSettled") == true,
                date = doc.getString("date") ?: "",
                timestamp = (doc.getTimestamp("timestamp")?.toDate()?.time ?: 0L)
            )
        }
    }

    /**
     * Loads settlement history for every transaction in [transactions] in parallel,
     * attaches the transaction name to each entry, and returns the combined list
     * sorted newest-first (by timestamp).  Mirrors the web app's getAllSettlementHistory.
     */
    suspend fun getAllSettlementHistory(
        transactions: List<Pair<String, String>>   // id to name
    ): List<CustomerSettlementEntry> = coroutineScope {
        val deferred = transactions.map { (id, name) ->
            async {
                try {
                    getSettlementHistory(id).map { entry ->
                        CustomerSettlementEntry(base = entry, transactionName = name)
                    }
                } catch (e: Exception) {
                    emptyList()
                }
            }
        }
        deferred
            .flatMap { it.await() }
            .sortedByDescending { it.timestamp }
    }

    private data class RunningAccountTotal(
        val id: String,
        val name: String,
        val accountKind: AccountKind,
        var totalUsed: Double = 0.0,
        var totalPaid: Double = 0.0,       // owner's personal payments (payments collection)
        var customerPaid: Double = 0.0,    // customer partial + settled payments
        var dueAmount: Double = 0.0,
        var dueDate: String = "",
        var remindersEnabled: Boolean = false,
        var reminderEmail: String = "",
        var reminderWhatsApp: String = ""
    )

    private data class RunningCustomerTotal(
        val id: String,
        val name: String,
        var manualPaidAmount: Double = 0.0,
        var settledTransactionAmount: Double = 0.0,
        var totalAmount: Double = 0.0,
        val transactions: MutableList<CustomerTransaction> = mutableListOf(),
        val savingsEntries: MutableList<SavingsEntry> = mutableListOf(),
        val isDeleted: Boolean = false
    )

    private fun legacyCustomerId(customerName: String): String {
        return "legacy_${customerName.trim().lowercase().hashCode()}"
    }

    private fun isFutureScheduledEmi(
        transactionDate: String,
        emiGroupId: String,
        dueDate: String = "",
        referenceDate: LocalDate = LocalDate.now()
    ): Boolean {
        if (emiGroupId.isBlank()) return false
        // Compute the effective transaction date the same way CustomerTransaction does:
        // for EMIs with a dueDate, transactionDate = dueDate - 20 days.
        val effectiveDate = if (dueDate.isNotBlank()) {
            val due = runCatching { LocalDate.parse(dueDate) }.getOrNull()
            due?.minusDays(20)?.toString() ?: transactionDate
        } else transactionDate
        // It's a future EMI (hide it) only if its transaction date is strictly after today.
        val installmentDate = runCatching { LocalDate.parse(effectiveDate) }.getOrNull()
            ?: return false
        return installmentDate.isAfter(referenceDate)
    }
}
