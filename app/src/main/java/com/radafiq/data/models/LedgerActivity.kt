package com.radafiq.data.models

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.text.NumberFormat
import java.util.Locale

enum class LedgerAction(val label: String) {
    CUSTOMER_ADDED("Customer added"),
    CUSTOMER_RENAMED("Customer renamed"),
    CUSTOMER_REMOVED("Customer moved to recycle bin"),
    CUSTOMER_DELETED("Customer permanently deleted"),
    TRANSACTION_ADDED("Transaction added"),
    TRANSACTION_EDITED("Transaction edited"),
    TRANSACTION_REMOVED("Transaction removed"),
    TRANSACTION_TRANSFERRED("Transaction transferred"),
    TRANSACTION_PARTIALLY_SETTLED("Partial payment"),
    TRANSACTION_SETTLED("Transaction settled"),
    TRANSACTION_REOPENED("Transaction reopened");

    val isTransactionEvent: Boolean
        get() = this in setOf(TRANSACTION_ADDED, TRANSACTION_EDITED, TRANSACTION_REMOVED, TRANSACTION_TRANSFERRED,
            TRANSACTION_PARTIALLY_SETTLED, TRANSACTION_SETTLED, TRANSACTION_REOPENED)
}

sealed interface LedgerActivityDestination {
    data class Transaction(val customerId: String, val transactionId: String, val isSettled: Boolean) : LedgerActivityDestination
    data class Unavailable(val message: String) : LedgerActivityDestination
}

data class LedgerChange(val field: String, val oldValue: String, val newValue: String) {
    val description: String
        get() = "${this.field} · ${oldValue.ifBlank { "None" }} → ${newValue.ifBlank { "None" }}"
}

internal fun activityMoney(amount: Number): String {
    val formatter = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN")).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 12
    }
    return "₹${formatter.format(amount)}"
}

/** Compare user-facing values, including records written before the current ledger schema. */
internal fun transactionChanges(before: Map<String, Any>, after: Map<String, Any>): List<LedgerChange> {
    fun Map<String, Any>.text(key: String) = (this[key] as? String).orEmpty()
    fun Map<String, Any>.kind() = AccountKind.fromStorage(
        this["accountType"] as? String ?: IndianAccountCatalog.optionById(text("accountId"))?.accountKind?.storageValue
    )
    fun Map<String, Any>.account() = text("accountName").ifBlank {
        IndianAccountCatalog.optionById(text("accountId"))?.name ?: text("accountId")
    }
    fun Map<String, Any>.date(): String {
        if (text("emiGroupId").isNotBlank()) {
            val due = runCatching { java.time.LocalDate.parse(text("dueDate")) }.getOrNull()
            if (due != null) return due.minusDays(20).toString()
        }
        return text("transactionDate").ifBlank { text("givenDate") }
    }
    return buildList {
        fun changed(label: String, old: String, new: String) {
            if (old != new) add(LedgerChange(label, old, new))
        }
        changed("Name", before.text("transactionName").ifBlank { before.text("name") }, after.text("transactionName").ifBlank { after.text("name") })
        changed("Amount", activityMoney(before["amount"] as? Number ?: 0), activityMoney(after["amount"] as? Number ?: 0))
        changed("Account type", before.kind().label, after.kind().label)
        if (before.kind() != AccountKind.PERSON || after.kind() != AccountKind.PERSON) {
            changed("Account", before.account(), after.account())
        }
        changed("Person", before.text("personName"), after.text("personName"))
        changed("Transaction date", before.date(), after.date())
        changed("Due date", before.text("dueDate"), after.text("dueDate"))
    }
}

data class LedgerActivity(
    val id: String,
    val action: LedgerAction,
    val customerName: String,
    val transactionName: String,
    val amount: Double?,
    val transactionCount: Int,
    val occurredAt: Instant,
    val changes: List<LedgerChange> = emptyList(),
    val transactionIds: List<String> = emptyList(),
    val customerId: String = "",
    val accountId: String = "",
    val accountName: String = "",
    val paymentDate: String = "",
    val amountSettled: Double? = null,
    val accountWasStored: Boolean = false,
    val fromCustomerName: String = "",
    val toCustomerName: String = ""
) {
    fun detailLines(formatMoney: (Double) -> String): List<String> = buildList {
        if (action == LedgerAction.TRANSACTION_TRANSFERRED) {
            add("From · $fromCustomerName")
            add("To · $toCustomerName")
        } else if (action != LedgerAction.CUSTOMER_RENAMED && customerName.isNotBlank()) {
            add(customerName)
        }
        val transaction = listOfNotNull(
            transactionName.takeIf { it.isNotBlank() },
            amount?.takeIf { changes.none { change -> change.field == "Amount" } }?.let(formatMoney),
            "${transactionCount} entries".takeIf { transactionCount > 1 }
        ).joinToString(" · ")
        if (transaction.isNotEmpty()) add(transaction)
        if (accountName.isNotBlank()) add(accountName)
        amountSettled?.let { add("${formatMoney(it)} settled") }
        if (paymentDate.isNotBlank()) {
            val date = runCatching { java.time.LocalDate.parse(paymentDate).format(paymentDateFormat) }.getOrDefault(paymentDate)
            add(if (action == LedgerAction.TRANSACTION_REOPENED) "Reopened on $date" else "Payment date · $date")
        }
        changes.forEach { add(it.description) }
    }

    fun formattedTime(zone: ZoneId): String =
        activityTime.withZone(zone).format(occurredAt)

    companion object {
        private val activityTime = DateTimeFormatter.ofPattern("dd MMM uuuu, HH:mm:ss 'UTC'xxx", Locale.getDefault())
        private val paymentDateFormat = DateTimeFormatter.ofPattern("dd MMM uuuu", Locale.getDefault())
    }
}
