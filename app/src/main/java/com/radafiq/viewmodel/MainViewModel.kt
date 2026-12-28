package com.radafiq.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.radafiq.data.auth.CredentialManagerHelper
import com.radafiq.data.auth.LocalIdentityRepository
import com.radafiq.data.backup.BackupJsonSerializer
import com.radafiq.data.backup.DriveBackupRepository
import com.radafiq.data.security.SecurityBackupStore
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.AppData
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Source
import com.radafiq.data.models.CardSummary
import com.radafiq.data.models.CustomerSettlementEntry
import com.radafiq.data.models.CustomerSummary
import com.radafiq.data.models.CustomerTransaction
import com.radafiq.data.models.FirestoreBackupPayload
import com.radafiq.data.models.LedgerActivity
import com.radafiq.data.models.LedgerActivityDestination
import com.radafiq.data.models.SettlementHistoryEntry
import com.radafiq.data.models.TransferHistoryEntry
import com.radafiq.data.models.SplitEntry
import com.radafiq.data.profile.UserProfileRepository
import com.radafiq.data.repository.FirebaseRepository
import com.radafiq.data.repository.LedgerCloudState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import com.radafiq.data.settings.AppSettingsRepository
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Persists in-progress transaction form state across lock/unlock cycles. */
data class DraftTransactionState(
    val customerId: String = "",
    val transactionName: String = "",
    val selectedKindName: String = "",       // AccountKind.name
    val selectedAccountId: String = "",
    val personName: String = "",
    val amountExpression: String = "",
    val transactionDate: String = "",
    val splitEnabled: Boolean = false,
    val splitEntries: List<SplitEntry> = listOf(SplitEntry(), SplitEntry()),
    val emiEnabled: Boolean = false,
    val emiMonths: String = "",
    val emiFirstMonthOverride: String = "",
    val emiManualDates: Boolean = false,
    val emiDateOverrides: Map<Int, String> = emptyMap()
) {
    val isEmpty: Boolean get() = customerId.isBlank() && transactionName.isBlank() && amountExpression.isBlank() && transactionDate.isBlank()
}

// ── Pre-computed aggregate data classes for 120Hz fluid UI ────────────────────
data class CardTotals(
    val used: Double = 0.0,
    val paid: Double = 0.0,
    val balance: Double = 0.0
)

data class PersonSummary(
    val personId: String,
    val personName: String,
    val totalUsed: Double,
    val totalDue: Double
)

data class CustomerAggregates(
    val emiOutstandingByAccount: Map<String, Double> = emptyMap(),
    val nonEmiDueByAccount: Map<String, Double> = emptyMap(),
    val personSummaries: List<PersonSummary> = emptyList()
)

data class DashboardAggregates(
    val snapshotVersion: Long = 0L,
    val usedAccountIds: Set<String> = emptySet(),
    val visibleCards: List<CardSummary> = emptyList(),
    val cardTotals: CardTotals = CardTotals(),
    val customerAgg: CustomerAggregates = CustomerAggregates(),
    val availableKinds: List<AccountKind> = emptyList(),
    val savingsCustomers: List<CustomerSummary> = emptyList()
)

/**
 * Computes all dashboard aggregates from raw cards + customers data.
 * Designed to run on [Dispatchers.Default] — never call from the main thread.
 */
internal fun computeAggregates(
    snapshotVersion: Long,
    cards: List<CardSummary>,
    customers: List<CustomerSummary>
): DashboardAggregates {
    val usedAccountIds = mutableSetOf<String>()
    customers.forEach { c -> c.transactions.forEach { usedAccountIds.add(it.accountId) } }

    val visibleCards = if (usedAccountIds.isEmpty()) emptyList()
        else cards.filter { it.id in usedAccountIds && it.payable > 0.0 }

    var totalUsed = 0.0; var totalPaid = 0.0; var totalBalance = 0.0
    for (c in customers) { totalUsed += c.totalAmount; totalPaid += c.creditDueAmount; totalBalance += c.balance }
    val cardTotals = CardTotals(totalUsed, totalPaid, totalBalance)

    // ── Customer aggregator (EMI / non-EMI / person) ──
    val emiMap = mutableMapOf<String, Double>()
    val nonEmiMap = mutableMapOf<String, Double>()
    val personMap = linkedMapOf<String, Triple<String, Double, Double>>()
    customers.forEach { customer ->
        customer.transactions.forEach { t ->
            if (t.accountKind == AccountKind.PERSON) {
                if (t.isVisibleInTransactions()) {
                    val key = t.accountId
                    val name = t.personName.ifBlank { t.accountName }
                    val used = t.amount
                    val due = if (t.isSettled) 0.0 else (t.amount - t.partialPaidAmount).coerceAtLeast(0.0)
                    val existing = personMap[key]
                    personMap[key] = if (existing == null) Triple(name, used, due)
                        else Triple(existing.first, existing.second + used, existing.third + due)
                }
            } else if (!t.isEmi) {
                if (t.isVisibleInTransactions()) {
                    val due = if (t.isSettled) 0.0 else (t.amount - t.partialPaidAmount).coerceAtLeast(0.0)
                    if (due > 0.0) nonEmiMap[t.accountId] = (nonEmiMap[t.accountId] ?: 0.0) + due
                }
            } else {
                val due = if (t.isSettled) 0.0 else (t.amount - t.partialPaidAmount).coerceAtLeast(0.0)
                if (due > 0.0) {
                    // Visible installments are payable now → Current Due (nonEmiMap)
                    // Future installments are still in the pipeline → EMI Outstanding (emiMap)
                    if (t.isVisibleInTransactions()) {
                        nonEmiMap[t.accountId] = (nonEmiMap[t.accountId] ?: 0.0) + due
                    } else {
                        emiMap[t.accountId] = (emiMap[t.accountId] ?: 0.0) + due
                    }
                }
            }
        }
    }
    val customerAgg = CustomerAggregates(
        emiOutstandingByAccount = emiMap,
        nonEmiDueByAccount = nonEmiMap,
        personSummaries = personMap.entries
            .map { (id, v) -> PersonSummary(id, v.first, v.second, v.third) }
            .filter { it.totalDue > 0.0 }
            .sortedByDescending { it.totalDue }
    )

    val availableKinds = buildList {
        visibleCards.mapTo(this) { it.accountKind }
        if (customerAgg.personSummaries.isNotEmpty() && !contains(AccountKind.PERSON)) add(AccountKind.PERSON)
    }.distinct()

    val savingsCustomers = customers.filter { it.savingsBalance > 0.0 }
        .sortedByDescending { it.savingsBalance }

    return DashboardAggregates(
        snapshotVersion = snapshotVersion,
        usedAccountIds = usedAccountIds,
        visibleCards = visibleCards,
        cardTotals = cardTotals,
        customerAgg = customerAgg,
        availableKinds = availableKinds,
        savingsCustomers = savingsCustomers
    )
}

/**
 * Events emitted by [MainViewModel.transferTransaction] to signal the UI
 * that a transfer has completed (success) or failed (rollback applied).
 */
sealed class TransferEvent {
    data class Success(
        val transactions: List<CustomerTransaction>,
        val fromCustomerId: String,
        val fromCustomerName: String,
        val toCustomerId: String,
        val toCustomerName: String
    ) : TransferEvent()
    data class Failure(
        val transactionId: String,
        val error: String
    ) : TransferEvent()
}

/** Group EMI plans first so a split installment stays part of its plan. */
fun CustomerTransaction.groupKey(): String = when {
    emiGroupId.isNotBlank() -> "e:$emiGroupId"
    splitGroupId.isNotBlank() -> "s:$splitGroupId"
    else -> "t:$id"
}

class MainViewModel(
    private var repository: FirebaseRepository = FirebaseRepository()
) : ViewModel() {

    private val _cards = MutableStateFlow<List<CardSummary>>(emptyList())
    val cards: StateFlow<List<CardSummary>> = _cards.asStateFlow()

    private val _customers = MutableStateFlow<List<CustomerSummary>>(emptyList())
    val customers: StateFlow<List<CustomerSummary>> = _customers.asStateFlow()

    private val _deletedCustomers = MutableStateFlow<List<CustomerSummary>>(emptyList())
    val deletedCustomers: StateFlow<List<CustomerSummary>> = _deletedCustomers.asStateFlow()

    private val _driveOperationMessage = MutableStateFlow<String?>(null)
    val driveOperationMessage: StateFlow<String?> = _driveOperationMessage.asStateFlow()

    private val _settlementHistory = MutableStateFlow<List<SettlementHistoryEntry>>(emptyList())
    val settlementHistory: StateFlow<List<SettlementHistoryEntry>> = _settlementHistory.asStateFlow()

    private val _settlementHistoryLoading = MutableStateFlow(false)
    val settlementHistoryLoading: StateFlow<Boolean> = _settlementHistoryLoading.asStateFlow()

    // ── Transfer History state ──────────────────────────────────────────────────
    private val _transferHistory = MutableStateFlow<List<TransferHistoryEntry>>(emptyList())
    val transferHistory: StateFlow<List<TransferHistoryEntry>> = _transferHistory.asStateFlow()

    private val _transferHistoryLoading = MutableStateFlow(false)
    val transferHistoryLoading: StateFlow<Boolean> = _transferHistoryLoading.asStateFlow()

    // ── Transfer event channel (signals UI when Firestore write completes) ──────────
    private val _transferEvents = Channel<TransferEvent>(Channel.BUFFERED)
    val transferEvents = _transferEvents.receiveAsFlow()
    private val ledgerErrorMessages = Channel<String>(Channel.BUFFERED)
    val ledgerErrors = ledgerErrorMessages.receiveAsFlow()

    fun loadTransferHistory(transactionId: String) {
        viewModelScope.launch {
            // Clear stale data immediately so we don't flash previous transaction's history
            _transferHistory.value = emptyList()
            _transferHistoryLoading.value = true
            try {
                _transferHistory.value = repository.getTransferHistory(transactionId)
            } catch (e: Exception) {
                android.util.Log.e("TransferHistory", "Failed to load history: ${e.localizedMessage}", e)
                _transferHistory.value = emptyList()
            } finally {
                _transferHistoryLoading.value = false
            }
        }
    }

    // ── Pre-computed dashboard aggregates (computed off main thread) ─────────────────
    private val _aggregates = MutableStateFlow(DashboardAggregates())
    val aggregates: StateFlow<DashboardAggregates> = _aggregates.asStateFlow()
    private val hasLedgerSnapshot = MutableStateFlow(false)

    private val _accountUsage = MutableStateFlow<Map<String, Int>>(emptyMap())
    val accountUsage: StateFlow<Map<String, Int>> = _accountUsage.asStateFlow()

    suspend fun getActivityLog() = repository.getActivityLog()

    suspend fun resolveActivityTransaction(activity: LedgerActivity) = withTimeout(12_000L) {
        val ids = activity.transactionIds.toSet()
        val legacyOwners = customers.value.flatMap { customer ->
            customer.transactions.filter { it.id in ids }.map { it.id to customer.id }
        }.toMap()
        val target = repository.resolveActivityTransaction(activity, legacyOwners)
        if (target is LedgerActivityDestination.Transaction) customers.first { snapshot ->
            snapshot.any { customer ->
                customer.id == target.customerId && customer.transactions.any { transaction ->
                    transaction.id == target.transactionId && transaction.isSettled == target.isSettled
                }
            }
        }
        target
    }

    suspend fun renameCustomer(customerId: String, oldName: String, name: String) {
        repository.renameCustomer(customerId, oldName, name)
        scheduleAutoBackup()
    }

    private var _snapshotVersion = 0L // simple counter, incremented on each data change

    private var _computeAggregatesJob: Job? = null

    /** Starts the background aggregation flow. Call after any data reset. */
    private fun startAggregationFlow() {
        _computeAggregatesJob?.cancel()
        _computeAggregatesJob = viewModelScope.launch(Dispatchers.Default) {
            combine(_cards, _customers, hasLedgerSnapshot) { _, _, ready ->
                if (!ready) return@combine DashboardAggregates()
                // Both lists are published before readiness. Read their current values even if the
                // individual combine collectors have not delivered their initial updates yet.
                val cards = _cards.value
                val customers = _customers.value
                _snapshotVersion++
                val aggregates = computeAggregates(_snapshotVersion, cards, customers)
                val transactionAccounts = customers.asSequence().flatMap { it.transactions.asSequence() }
                    .filter { it.accountKind != AccountKind.PERSON && it.accountId.isNotBlank() }
                    .distinctBy { it.accountId to it.groupKey() }
                    .map { it.accountId }
                val savingsAccounts = customers.asSequence().flatMap { it.savingsEntries.asSequence() }
                    .map { it.bankAccountId }.filter { it.isNotBlank() }
                _accountUsage.value = (transactionAccounts + savingsAccounts).groupingBy { it }.eachCount()
                aggregates
            }.collect { result ->
                _aggregates.value = result
            }
        }
    }

    fun loadSettlementHistory(transactionId: String) {
        viewModelScope.launch {
            _settlementHistoryLoading.value = true
            try {
                _settlementHistory.value = repository.getSettlementHistory(transactionId)
            } catch (e: Exception) {
                android.util.Log.e("SettlementHistory", "Failed to load history: ${e.localizedMessage}", e)
                _settlementHistory.value = emptyList()
            } finally {
                _settlementHistoryLoading.value = false
            }
        }
    }

    // ── Customer-wide consolidated settlement history ─────────────────────────
    private val _allSettlementHistory = MutableStateFlow<List<CustomerSettlementEntry>>(emptyList())
    val allSettlementHistory: StateFlow<List<CustomerSettlementEntry>> = _allSettlementHistory.asStateFlow()

    private val _allSettlementHistoryLoading = MutableStateFlow(false)
    val allSettlementHistoryLoading: StateFlow<Boolean> = _allSettlementHistoryLoading.asStateFlow()

    /**
     * Loads settlement history for every transaction in [customer], combining
     * them into a single list sorted newest-first.  Mirrors the web app's
     * "Settlement History" button that shows all payment events under the
     * customer summary card.
     */
    fun loadAllSettlementHistory(customer: CustomerSummary) {
        viewModelScope.launch {
            _allSettlementHistoryLoading.value = true
            _allSettlementHistory.value = emptyList()
            try {
                val txnPairs = customer.transactions
                    .map { it.id to it.name }
                _allSettlementHistory.value = repository.getAllSettlementHistory(txnPairs)
            } catch (e: Exception) {
                android.util.Log.e("AllSettlementHistory", "Failed: ${e.localizedMessage}", e)
                _allSettlementHistory.value = emptyList()
            } finally {
                _allSettlementHistoryLoading.value = false
            }
        }
    }

    // In-progress transaction form draft — survives lock/unlock
    private val _draftTransaction = MutableStateFlow(DraftTransactionState())
    val draftTransaction: StateFlow<DraftTransactionState> = _draftTransaction.asStateFlow()

    fun saveDraftTransaction(draft: DraftTransactionState) {
        _draftTransaction.value = draft
    }

    fun clearDraftTransaction() {
        _draftTransaction.value = DraftTransactionState()
    }

    private fun rebuildSummary(customer: CustomerSummary, newTxns: List<CustomerTransaction>): CustomerSummary {
        val visible = newTxns.filter { it.isVisibleInTransactions() }
        val totalAmount = visible.sumOf { it.amount }
        val settledAmount = visible.filter { it.isSettled }.sumOf { it.amount }
        val partialAmount = visible.filter { !it.isSettled }.sumOf { it.partialPaidAmount }
        val paidAmount = customer.manualPaidAmount + settledAmount + partialAmount
        return customer.copy(
            totalAmount = totalAmount,
            creditDueAmount = paidAmount,
            settledTransactionAmount = settledAmount,
            partialPaidAmount = partialAmount,
            balance = (totalAmount - paidAmount).coerceAtLeast(0.0),
            transactions = newTxns.sortedWith(compareByDescending<CustomerTransaction> { it.transactionDate }.thenByDescending { it.id }),
            snapshotVersion = customer.snapshotVersion + 1
        )
    }

    enum class SyncState { IDLE, SYNCING, SUCCESS, ERROR }
    data class SyncStatus(val state: SyncState = SyncState.IDLE, val message: String = "")
    private val _syncStatus = MutableStateFlow(SyncStatus())
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()
    private val _ledgerCloudState = MutableStateFlow(LedgerCloudState.CONNECTING)
    val ledgerCloudState = _ledgerCloudState.asStateFlow()
    private var syncJob: Job? = null
    private var syncStatusResetJob: Job? = null

    private var autoBackupJob: Job? = null
    private var autoBackupPending = false
    private var appContext: Context? = null
    private var profileRepository: UserProfileRepository? = null
    private var settingsRepository: AppSettingsRepository? = null
    private val driveBackupRepository = DriveBackupRepository()
    private val driveOperationMutex = Mutex()
    private var hasObservedInitialSnapshot = false
    private val restoreMutex = Mutex()
    private var restoreInProgress = false
    private var firestoreListeners: List<com.google.firebase.firestore.ListenerRegistration> = emptyList()

    // Call once from MainActivity to enable auto-backup
    fun initAutoBackup(
        context: Context,
        profileRepo: UserProfileRepository,
        settingsRepo: AppSettingsRepository
    ) {
        if (appContext == null) appContext = context.applicationContext
        profileRepository = profileRepo
        settingsRepository = settingsRepo
        if (autoBackupPending) startPendingBackup()
    }

    init {
        // Grab application context immediately from Firebase so appContext is never null
        appContext = runCatching {
            com.google.firebase.FirebaseApp.getInstance().applicationContext
        }.getOrNull()
        // Pre-warm encrypted prefs on IO — starts in parallel with startListening
        appContext?.let { ctx ->
            viewModelScope.launch(Dispatchers.IO) {
                LocalIdentityRepository.warmUp(ctx)
            }
        }
        startAggregationFlow()
    }

    fun openLedger() {
        if (firestoreListeners.isEmpty()) startListening()
    }

    private fun startListening() {
        val owner = repository
        firestoreListeners = owner.listenAllData(onStatus = { state ->
            if (repository === owner) {
                _ledgerCloudState.value = state
                if (state == LedgerCloudState.CURRENT && autoBackupPending) startPendingBackup()
            }
        }) { data -> if (repository === owner) handleObservedAppData(data) }
    }

    /**
     * Called after logout + identity reset, or after Google Sign-In switches the identity.
     * Replaces the repository so ALL reads AND writes use the new Firestore path.
     */
    fun reinitialize() {
        autoBackupJob?.cancel()
        autoBackupJob = null
        autoBackupPending = false
        _ledgerCloudState.value = LedgerCloudState.CONNECTING
        syncJob?.cancel()
        syncStatusResetJob?.cancel()
        _syncStatus.value = SyncStatus()
        _computeAggregatesJob?.cancel()
        // BUG-26: Remove old listeners before clearing to prevent memory leak
        firestoreListeners.forEach { it.remove() }
        firestoreListeners = emptyList()
        hasObservedInitialSnapshot = false
        hasLedgerSnapshot.value = false
        _cards.value = emptyList()
        _customers.value = emptyList()
        _deletedCustomers.value = emptyList()
        _accountUsage.value = emptyMap()
        _driveOperationMessage.value = null
        _draftTransaction.value = DraftTransactionState()
        _aggregates.value = DashboardAggregates()
        _snapshotVersion = 0L
        repository = FirebaseRepository()
        startAggregationFlow()
    }

    private fun handleObservedAppData(appData: AppData) {
        val firstSnapshot = !hasObservedInitialSnapshot
        hasObservedInitialSnapshot = true
        _cards.value = appData.accounts
        _customers.value = appData.customers
        _deletedCustomers.value = appData.deletedCustomers
        hasLedgerSnapshot.value = true

        if (!firstSnapshot && !restoreInProgress) scheduleAutoBackup()
    }

    private fun scheduleAutoBackup() {
        autoBackupPending = true
        startPendingBackup()
    }

    fun queueDriveSecurityBackup(userId: String) {
        viewModelScope.launch {
            if (FirebaseAuth.getInstance().currentUser?.uid == userId) scheduleAutoBackup()
        }
    }

    private fun startPendingBackup() {
        val context = appContext ?: return
        if (profileRepository == null || settingsRepository == null) return
        if (autoBackupJob?.isActive == true || _ledgerCloudState.value != LedgerCloudState.CURRENT) return
        autoBackupJob = viewModelScope.launch {
            while (autoBackupPending && _ledgerCloudState.value == LedgerCloudState.CURRENT) {
                delay(3_000L)
                if (_ledgerCloudState.value != LedgerCloudState.CURRENT) break
                autoBackupPending = false
                performAutoBackup(context)
            }
        }
    }

    private suspend fun performAutoBackup(context: Context) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val email = user.email ?: return
        val activeRepository = repository
        val profile = profileRepository ?: return
        val settings = settingsRepository ?: return
        driveOperationMutex.lock()
        try {
            val uploaded = withTimeout(30_000L) {
                val token = CredentialManagerHelper.fetchDriveToken(context, email)
                if (token == null) return@withTimeout false
                if (FirebaseAuth.getInstance().currentUser?.uid != user.uid) return@withTimeout false
                withContext(Dispatchers.IO) {
                    val json = encodeDriveBackup(user.uid) {
                        activeRepository.exportBackup(
                            profile = profile.exportProfileMap(Source.SERVER),
                            settings = mapOf("app" to settings.exportSettings()),
                            source = Source.SERVER
                        )
                    }
                    if (FirebaseAuth.getInstance().currentUser?.uid != user.uid) false
                    else {
                        driveBackupRepository.uploadBackup(token, json).getOrThrow()
                        true
                    }
                }
            }
            if (uploaded && FirebaseAuth.getInstance().currentUser?.uid == user.uid) {
                recordDriveBackupCompleted()
            }
        } catch (_: TimeoutCancellationException) {
            if (_ledgerCloudState.value != LedgerCloudState.CURRENT) autoBackupPending = true
            android.util.Log.w("AutoBackup", "Auto-backup timed out")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (_ledgerCloudState.value != LedgerCloudState.CURRENT) autoBackupPending = true
            android.util.Log.w("AutoBackup", "Auto-backup failed")
        } finally {
            driveOperationMutex.unlock()
        }
    }

    suspend fun withDriveOperation(message: String, operation: suspend () -> Unit) {
        driveOperationMutex.withLock {
            _driveOperationMessage.value = message
            try {
                operation()
            } finally {
                _driveOperationMessage.value = null
            }
        }
    }

    fun updateDriveOperationMessage(message: String) {
        if (_driveOperationMessage.value != null) _driveOperationMessage.value = message
    }

    fun recordDriveBackupCompleted() {
        settingsRepository?.setLastDriveBackupTime(currentTimestampLabel())
    }

    fun recordDriveRestoreCompleted() {
        settingsRepository?.setLastDriveRestoreTime(currentTimestampLabel())
    }

    /** Refresh the customer ledger from Firestore. */
    fun triggerSync() {
        if (syncJob?.isActive == true) return
        if (_ledgerCloudState.value == LedgerCloudState.ERROR) {
            firestoreListeners.forEach { it.remove() }
            _ledgerCloudState.value = LedgerCloudState.CONNECTING
            startListening()
        }
        val activeRepository = repository
        syncStatusResetJob?.cancel()
        _syncStatus.value = SyncStatus(SyncState.SYNCING, "Syncing ledger…")
        syncJob = viewModelScope.launch {
            try {
                withTimeout(12_000L) {
                    restoreMutex.withLock { activeRepository.syncLedger() }
                }
                setSyncResult(SyncState.SUCCESS, "Ledger is up to date.")
            } catch (_: TimeoutCancellationException) {
                setSyncResult(SyncState.ERROR, "Ledger sync timed out. Try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (e is FirebaseFirestoreException &&
                    e.code == FirebaseFirestoreException.Code.UNAVAILABLE
                ) "Can't reach the ledger server. Check your connection and try again."
                else "Couldn't sync the ledger. Try again."
                setSyncResult(SyncState.ERROR, message)
                android.util.Log.w("LedgerSync", "Ledger refresh failed", e)
            } finally {
                if (repository === activeRepository && _syncStatus.value.state == SyncState.SYNCING) {
                    _syncStatus.value = SyncStatus()
                }
            }
        }
    }

    private fun setSyncResult(state: SyncState, message: String) {
        _syncStatus.value = SyncStatus(state, message)
        syncStatusResetJob?.cancel()
        syncStatusResetJob = viewModelScope.launch {
            delay(4_000L) // show message for 4 seconds then clear
            _syncStatus.value = SyncStatus(SyncState.IDLE, "")
        }
    }

    suspend fun exportBackup(
        profile: Map<String, Any?>,
        settings: Map<String, Any?>,
        source: Source = Source.SERVER
    ) = repository.exportBackup(profile = profile, settings = settings, source = source)

    internal suspend fun encodeDriveBackup(userId: String, ledger: suspend () -> FirestoreBackupPayload): String =
        coroutineScope {
            val security = async { SecurityBackupStore().load(userId) }
            BackupJsonSerializer.toDriveJson(ledger(), security.await())
        }

    /** Restore backup using the ViewModel's own repository — awaits all Firestore writes. */
    suspend fun restoreBackup(payload: FirestoreBackupPayload) = restoreMutex.withLock {
        restoreInProgress = true
        autoBackupJob?.cancel()
        autoBackupPending = false
        try {
            repository.restoreBackup(payload)
        } finally {
            restoreInProgress = false
        }
    }

    private fun currentTimestampLabel(): String {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a"))
    }

    fun addCustomer(name: String, onCreated: (customerId: String) -> Unit = {}) {
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) return
        launchLedgerWrite("Could not add the customer.") {
            val id = repository.addCustomer(trimmedName)
            onCreated(id)
        }
    }

    fun deleteCustomer(customerId: String, customerName: String) {
        launchLedgerWrite("Could not move the customer to the recycle bin.") {
            repository.deleteCustomer(customerId = customerId, customerName = customerName)
        }
    }

    fun restoreCustomer(customerId: String) {
        launchLedgerWrite("Could not restore the customer.") { repository.restoreCustomer(customerId) }
    }

    fun permanentlyDeleteCustomer(customerId: String, customerName: String) {
        launchLedgerWrite("Could not finish deleting the customer. Check the recycle bin and retry.") {
            repository.permanentlyDeleteCustomer(customerId = customerId, customerName = customerName)
        }
    }

    fun updateCustomerDueAmount(customerId: String, customerName: String, amount: String) {
        val parsedAmount = amount.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return
        launchLedgerWrite("Could not update the customer balance.") {
            repository.updateCustomerDueAmount(
                customerId = customerId,
                customerName = customerName,
                creditDueAmount = parsedAmount
            )
        }
    }

    fun updateCreditCardDue(
        accountId: String,
        accountName: String,
        amount: String,
        dueDate: String,
        remindersEnabled: Boolean,
        reminderEmail: String,
        reminderWhatsApp: String
    ) {
        val parsedAmount = amount.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return
        // FIX-5: Validate due date format before writing to Firestore
        val trimmedDueDate = dueDate.trim()
        if (trimmedDueDate.isNotBlank()) {
            val parsed = runCatching { java.time.LocalDate.parse(trimmedDueDate) }.getOrNull()
            if (parsed == null) {
                android.util.Log.w("MainViewModel", "Account due date was invalid")
                return
            }
        }
        // FIX-5: Validate email format
        val trimmedEmail = reminderEmail.trim()
        val safeEmail = if (trimmedEmail.isBlank() ||
            android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()
        ) trimmedEmail else ""

        // FIX-5: Validate WhatsApp number — digits only, 7–15 chars
        val trimmedWhatsApp = reminderWhatsApp.trim().filter { it.isDigit() || it == '+' }
        val safeWhatsApp = if (trimmedWhatsApp.length in 7..16) trimmedWhatsApp else ""

        viewModelScope.launch {
            repository.updateCreditCardDue(
                accountId = accountId,
                accountName = accountName,
                dueAmount = parsedAmount,
                dueDate = trimmedDueDate,
                remindersEnabled = remindersEnabled,
                reminderEmail = safeEmail,
                reminderWhatsApp = safeWhatsApp
            )
        }
    }

    fun addTransaction(
        customerId: String,
        transactionName: String,
        customerName: String,
        accountId: String,
        accountName: String,
        accountKind: AccountKind,
        amount: String,
        transactionDate: String,
        personName: String = ""
    ) {
        val parsedAmount = amount.toDoubleOrNull() ?: return
        // BUG-36: Validate required fields before writing to Firestore
        if (!parsedAmount.isFinite() || parsedAmount <= 0.0) return
        if (customerId.isBlank()) return
        if (transactionName.isBlank()) return
        // For non-person accounts, accountId must be non-blank
        if (accountKind != AccountKind.PERSON && accountId.isBlank()) return
        val safeDate = transactionDate.ifBlank { LocalDate.now().toString() }
        launchLedgerWrite("Could not add the transaction.") {
            repository.addTransaction(
                customerId = customerId,
                transactionName = transactionName.trim(),
                accountId = accountId,
                accountName = accountName,
                accountKind = accountKind,
                customerName = customerName.trim(),
                amount = parsedAmount,
                transactionDate = safeDate,
                personName = personName.trim()
            )
            // Firestore snapshot listener delivers the confirmed doc — no temp ID needed
        }
    }

    fun addEmiTransactions(
        customerId: String,
        transactionName: String,
        customerName: String,
        accountId: String,
        accountName: String,
        totalAmount: Double,
        transactionDate: String,
        months: Int,
        firstMonthOverride: Double?,
        dateOverrides: Map<Int, String> = mapOf()
    ) {
        // FIX-8: Validate all required fields before creating EMI transactions
        if (months <= 0 || totalAmount <= 0.0) return
        if (customerId.isBlank()) return
        if (transactionName.isBlank()) return
        if (accountId.isBlank()) return
        val baseDate = runCatching { LocalDate.parse(transactionDate) }.getOrDefault(LocalDate.now())

        // Intentional design: baseEmi = totalAmount / months is the standard instalment amount.
        // The first-month override is an independent amount (e.g. a down payment or processing fee)
        // and does NOT affect the remaining instalments — each of months 2..N stays at baseEmi.
        val baseEmi = totalAmount / months
        val firstEmi = firstMonthOverride?.takeIf { it > 0.0 } ?: baseEmi

        val groupId = java.util.UUID.randomUUID().toString()
        viewModelScope.launch {
            try {
                val instalments = (0 until months).map { i ->
                    val emiAmount = if (i == 0) firstEmi else baseEmi
                    // dueDate = same day next month for each instalment (baseDate + i+1 months)
                    // transactionDate = dueDate - 20 days (so it appears in the transaction tab
                    // 20 days before payment is due, giving the user time to prepare)
                    val dueDate = dateOverrides[i]?.let {
                        runCatching { LocalDate.parse(it) }.getOrNull()
                    } ?: baseDate.plusMonths((i + 1).toLong())
                    val emiDate = dueDate.minusDays(20)
                    mutableMapOf<String, Any>(
                        "customerId" to customerId,
                        "transactionName" to "${transactionName.trim()} — EMI ${i + 1}/$months",
                        "accountId" to accountId,
                        "accountName" to accountName,
                        "accountType" to AccountKind.CREDIT_CARD.storageValue,
                        "customerName" to customerName.trim(),
                        "amount" to emiAmount,
                        "transactionDate" to emiDate.toString(),
                        "givenDate" to emiDate.toString(),
                        "dueDate" to dueDate.toString(),
                        "emiGroupId" to groupId,
                        "emiIndex" to i.toLong(),
                        "emiTotal" to months.toLong(),
                        "isSettled" to false
                    )
                }
                repository.addEmiTransactionsBatch(instalments = instalments)
            } catch (e: Exception) {
                android.util.Log.e("EMI", "Failed to save EMI transactions: ${e.localizedMessage}", e)
            }
        }
    }

    fun updateTransaction(
        transactionId: String,
        transactionName: String,
        accountId: String,
        accountName: String,
        accountKind: AccountKind,
        amount: String,
        transactionDate: String,
        personName: String = "",
        dueDate: String = ""
    ) {
        val parsedAmount = amount.toDoubleOrNull() ?: return
        // BUG-36: Validate required fields before writing to Firestore
        if (!parsedAmount.isFinite() || parsedAmount <= 0.0) return
        if (transactionId.isBlank()) return
        if (transactionName.isBlank()) return
        val safeDate = transactionDate.ifBlank { LocalDate.now().toString() }
        launchLedgerWrite("Could not save the transaction edit. Reopen it and try again.") {
            repository.updateTransaction(
                transactionId = transactionId,
                transactionName = transactionName.trim(),
                accountId = accountId,
                accountName = accountName,
                accountKind = accountKind,
                amount = parsedAmount,
                transactionDate = safeDate,
                personName = personName.trim(),
                dueDate = dueDate
            )
        }
    }

    fun deleteSplitTransactions(customerId: String, groupId: String) {
        val customer = _customers.value.find { it.id == customerId } ?: return
        val ids = customer.transactions.filter { it.splitGroupId == groupId }.map { it.id }
        deleteTransactions(ids)
    }

    fun deleteTransactions(transactionIds: List<String>) {
        if (transactionIds.isEmpty()) return
        launchLedgerWrite("Could not delete the entries. Try again.") {
            repository.deleteTransactions(transactionIds)
        }
    }

    fun deleteTransaction(transactionId: String) {
        if (transactionId.isBlank() || transactionId.startsWith("optimistic_")) {
            android.util.Log.w("DeleteTxn", "Skipped: blank or temp id")
            return
        }
        deleteTransactions(listOf(transactionId))
    }

    /**
     * Transfer a transaction (and its split/EMI group siblings) from one customer to another.
     * Optimistically updates both the source and target customer's transaction lists.
     * Emits [TransferEvent.Success] on Firestore write success, or [TransferEvent.Failure]
     * on failure (with automatic rollback of the optimistic update).
     */
    fun transferTransaction(
        transaction: CustomerTransaction,
        newCustomerId: String,
        newCustomerName: String
    ) {
        val transactionId = transaction.id
        if (transactionId.isBlank()) return
        // Guard against self-transfer (defense-in-depth — UI should prevent this too)
        if (transaction.customerId == newCustomerId) return

        // Pre-identify siblings from the SOURCE customer (siblings still live on source)
        val sourceCustomer = _customers.value.find { it.id == transaction.customerId }
        val sourceSiblings = sourceCustomer?.transactions?.filter {
            (transaction.splitGroupId.isNotBlank() && it.splitGroupId == transaction.splitGroupId) ||
            (transaction.emiGroupId.isNotBlank() && it.emiGroupId == transaction.emiGroupId)
        }?.filter { it.id != transactionId } ?: emptyList()
        val oldCustomerName = sourceCustomer?.name ?: ""

        // Save previous state for rollback on Firestore write failure
        val previousCustomers = _customers.value

        // Optimistic update
        _customers.value = _customers.value.map { customer ->
            if (customer.id == transaction.customerId) {
                // Remove transaction AND all siblings from source
                val idsToRemove = (listOf(transactionId) + sourceSiblings.map { it.id }).toSet()
                val cleaned = customer.transactions.filter { it.id !in idsToRemove }
                rebuildSummary(customer, cleaned)
            } else if (customer.id == newCustomerId) {
                // Add transaction AND all siblings to target
                val siblingsUpdated = sourceSiblings.map { it.copy(customerId = newCustomerId) }
                val updatedTxn = transaction.copy(customerId = newCustomerId)
                val newTxns = customer.transactions + siblingsUpdated + updatedTxn
                rebuildSummary(customer, newTxns)
            } else {
                customer
            }
        }

        viewModelScope.launch {
            try {
                repository.transferTransaction(
                    transactionId = transactionId,
                    newCustomerId = newCustomerId,
                    newCustomerName = newCustomerName,
                    oldCustomerId = transaction.customerId,
                    oldCustomerName = oldCustomerName
                )
                // Signal UI that transfer committed — only now should it set undo state
                _transferEvents.send(TransferEvent.Success(
                    transactions = listOf(transaction) + sourceSiblings,
                    fromCustomerId = transaction.customerId,
                    fromCustomerName = oldCustomerName,
                    toCustomerId = newCustomerId,
                    toCustomerName = newCustomerName
                ))
            } catch (e: Exception) {
                android.util.Log.e("Transfer", "transferTransaction FAILED: ${e.localizedMessage}", e)
                // Rollback optimistic update
                _customers.value = previousCustomers
                _transferEvents.send(TransferEvent.Failure(
                    transactionId = transactionId,
                    error = e.localizedMessage ?: "Unknown error"
                ))
            }
        }
    }

    /**
     * Updates the dueDate for all parts of an EMI installment (handles split installments
     * where multiple transaction IDs share the same emiIndex).
     * transactionDate is derived from dueDate at read time — no extra write needed.
     */
    fun updateEmiDueDate(transactionIds: List<String>, dueDate: String) {
        if (transactionIds.isEmpty() || runCatching { LocalDate.parse(dueDate) }.isFailure) return
        launchLedgerWrite("Could not update the installment due date.") {
            repository.updateEmiDueDate(transactionIds, dueDate)
        }
    }

    fun addPartialPayment(transactionId: String, amount: String) {
        val parsedAmount = amount.toDoubleOrNull() ?: return
        if (!parsedAmount.isFinite() || parsedAmount < 0.01) return
        launchLedgerWrite("Could not record the payment.") {
            repository.addPartialPayment(transactionId, parsedAmount, LocalDate.now().toString())
        }
    }

    fun toggleTransactionSettled(transactionId: String, isSettled: Boolean) {
        setTransactionsSettled(listOf(transactionId), isSettled)
    }

    fun setTransactionsSettled(transactionIds: List<String>, isSettled: Boolean) {
        launchLedgerWrite("Could not update the payment status.") {
            repository.setTransactionsSettled(transactionIds, isSettled, LocalDate.now().toString())
        }
    }

    private fun launchLedgerWrite(errorMessage: String, write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("MainViewModel", errorMessage, e)
                ledgerErrorMessages.send(errorMessage)
            }
        }
    }

    suspend fun applyAccountPayment(customerId: String, accountId: String, amount: Double) {
        val today = LocalDate.now()
        val customer = checkNotNull(_customers.value.find { it.id == customerId }) {
            "This customer is no longer active."
        }
        val orderedIds = customer.transactions
            .filter { it.accountId == accountId && !it.isSettled && it.isVisibleInTransactions(today) }
            .sortedWith(compareBy<CustomerTransaction> { it.transactionDate }.thenBy { it.id })
            .map { it.id }
        repository.applyAccountPayment(customerId, accountId, orderedIds, amount, today.toString())
    }

    fun addSplitTransactions(
        customerId: String,
        customerName: String,
        transactionName: String,
        transactionDate: String,
        splits: List<SplitEntry>
    ) {
        if (splits.isEmpty()) return
        val groupId = java.util.UUID.randomUUID().toString()
        viewModelScope.launch {
            val docs = splits.mapNotNull { split ->
                val amount = split.amount.toDoubleOrNull() ?: return@mapNotNull null
                if (!amount.isFinite() || amount < 0.01) return@mapNotNull null
                val isPerson = split.accountKind == com.radafiq.data.models.AccountKind.PERSON
                // Use accountName as fallback id for non-person entries where id may be blank
                val accountId = when {
                    isPerson -> "person_${split.personName.trim().lowercase().replace(" ", "_")}"
                    split.accountId.isNotBlank() -> split.accountId
                    split.accountName.isNotBlank() -> split.accountName.trim().lowercase().replace(" ", "_")
                    else -> return@mapNotNull null  // no usable account — skip
                }
                val accountName = if (isPerson) split.personName.trim() else split.accountName.trim()
                if (accountName.isBlank()) return@mapNotNull null
                mutableMapOf<String, Any>(
                    "customerId"      to customerId,
                    "customerName"    to customerName,
                    "transactionName" to transactionName,
                    "accountId"       to accountId,
                    "accountName"     to accountName,
                    "accountType"     to split.accountKind.storageValue,
                    "amount"          to amount,
                    "transactionDate" to transactionDate.ifBlank { LocalDate.now().toString() },
                    "givenDate"       to transactionDate.ifBlank { LocalDate.now().toString() },
                    "splitGroupId"    to groupId
                ).also { data ->
                    if (isPerson && split.personName.isNotBlank()) data["personName"] = split.personName.trim()
                }
            }
            if (docs.isNotEmpty()) repository.addSplitTransactionsBatch(docs)
        }
    }

    fun convertEmiInstallmentToSplit(
        originalTransactionId: String,
        customerId: String,
        customerName: String,
        transactionName: String,
        transactionDate: String,
        dueDate: String,
        emiGroupId: String,
        emiIndex: Int,
        emiTotal: Int,
        splits: List<SplitEntry>
    ) {
        if (splits.isEmpty()) return
        val splitGroupId = java.util.UUID.randomUUID().toString()
        viewModelScope.launch {
            val docs = splits.mapNotNull { split ->
                val amount = split.amount.toDoubleOrNull() ?: return@mapNotNull null
                if (!amount.isFinite() || amount < 0.01) return@mapNotNull null
                val isPerson = split.accountKind == com.radafiq.data.models.AccountKind.PERSON
                val accountId = when {
                    isPerson -> "person_${split.personName.trim().lowercase().replace(" ", "_")}"
                    split.accountId.isNotBlank() -> split.accountId
                    split.accountName.isNotBlank() -> split.accountName.trim().lowercase().replace(" ", "_")
                    else -> return@mapNotNull null
                }
                val accountName = if (isPerson) split.personName.trim() else split.accountName.trim()
                if (accountName.isBlank()) return@mapNotNull null
                mutableMapOf<String, Any>(
                    "customerId"      to customerId,
                    "customerName"    to customerName,
                    "transactionName" to transactionName,
                    "accountId"       to accountId,
                    "accountName"     to accountName,
                    "accountType"     to split.accountKind.storageValue,
                    "amount"          to amount,
                    "transactionDate" to transactionDate.ifBlank { LocalDate.now().toString() },
                    "givenDate"       to transactionDate.ifBlank { LocalDate.now().toString() },
                    "splitGroupId"    to splitGroupId,
                    "emiGroupId"      to emiGroupId,
                    "emiIndex"        to emiIndex,
                    "emiTotal"        to emiTotal
                ).also { data ->
                    if (dueDate.isNotBlank()) data["dueDate"] = dueDate
                    if (isPerson && split.personName.isNotBlank()) data["personName"] = split.personName.trim()
                }
            }
            if (docs.isNotEmpty()) {
                try {
                    repository.convertEmiInstallmentToSplit(originalTransactionId, docs)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("MainViewModel", "Could not split the installment", e)
                    ledgerErrorMessages.send("Could not split the installment. Review its balance and try again.")
                }
            }
        }
    }

    fun addPayment(accountId: String, accountName: String, accountKind: AccountKind, amount: String, date: String = LocalDate.now().toString()) {
        val parsedAmount = amount.toDoubleOrNull() ?: return
        if (!parsedAmount.isFinite() || parsedAmount <= 0.0) return
        val safeDate = runCatching { LocalDate.parse(date) }.getOrDefault(LocalDate.now()).toString()
        viewModelScope.launch {
            repository.addPayment(
                accountId = accountId,
                accountName = accountName,
                accountKind = accountKind,
                amount = parsedAmount,
                date = safeDate
            )
        }
    }

    // ── Savings ───────────────────────────────────────────────────────────────

    private fun optimisticallyAddSavingsEntry(entry: com.radafiq.data.models.SavingsEntry) {
        _customers.value = _customers.value.map { customer ->
            if (customer.id != entry.customerId) return@map customer
            val newEntries = customer.savingsEntries + entry
            val sortedEntries = newEntries.sortedByDescending { it.date }
            val newBalance = sortedEntries.sumOf {
                if (it.type == com.radafiq.data.models.SavingsType.DEPOSIT) it.amount else -it.amount
            }
            customer.copy(
                savingsEntries = sortedEntries,
                savingsBalance = newBalance,
                snapshotVersion = customer.snapshotVersion + 1
            )
        }
    }

    private fun optimisticallyDeleteSavingsEntry(entryId: String) {
        _customers.value = _customers.value.map { customer ->
            val newEntries = customer.savingsEntries.filter { it.id != entryId }
            if (newEntries.size == customer.savingsEntries.size) return@map customer
            val newBalance = newEntries.sumOf {
                if (it.type == com.radafiq.data.models.SavingsType.DEPOSIT) it.amount else -it.amount
            }
            customer.copy(
                savingsEntries = newEntries.sortedByDescending { it.date },
                savingsBalance = newBalance,
                snapshotVersion = customer.snapshotVersion + 1
            )
        }
    }

    fun addSavingsDeposit(customerId: String, customerName: String, amount: String, note: String, bankAccountId: String = "", bankAccountName: String = "", date: String = LocalDate.now().toString()) {
        val parsed = amount.toDoubleOrNull() ?: return
        if (!parsed.isFinite() || parsed <= 0.0) return
        val tempEntry = com.radafiq.data.models.SavingsEntry(
            id = "optimistic_savings_${System.currentTimeMillis()}",
            customerId = customerId,
            customerName = customerName,
            amount = parsed,
            type = com.radafiq.data.models.SavingsType.DEPOSIT,
            note = note.trim(),
            date = date,
            bankAccountId = bankAccountId,
            bankAccountName = bankAccountName
        )
        optimisticallyAddSavingsEntry(tempEntry)
        viewModelScope.launch {
            repository.addSavingsEntry(
                customerId = customerId,
                customerName = customerName,
                amount = parsed,
                type = com.radafiq.data.models.SavingsType.DEPOSIT,
                note = note.trim(),
                date = date,
                bankAccountId = bankAccountId,
                bankAccountName = bankAccountName
            )
        }
    }

    fun addSavingsWithdrawal(customerId: String, customerName: String, amount: String, note: String, bankAccountId: String = "", bankAccountName: String = "", date: String = LocalDate.now().toString()) {
        val parsed = amount.toDoubleOrNull() ?: return
        if (!parsed.isFinite() || parsed <= 0.0) return
        val tempEntry = com.radafiq.data.models.SavingsEntry(
            id = "optimistic_savings_${System.currentTimeMillis()}",
            customerId = customerId,
            customerName = customerName,
            amount = parsed,
            type = com.radafiq.data.models.SavingsType.WITHDRAWAL,
            note = note.trim(),
            date = date,
            bankAccountId = bankAccountId,
            bankAccountName = bankAccountName
        )
        optimisticallyAddSavingsEntry(tempEntry)
        viewModelScope.launch {
            repository.addSavingsEntry(
                customerId = customerId,
                customerName = customerName,
                amount = parsed,
                type = com.radafiq.data.models.SavingsType.WITHDRAWAL,
                note = note.trim(),
                date = date,
                bankAccountId = bankAccountId,
                bankAccountName = bankAccountName
            )
        }
    }

    fun deleteSavingsEntry(entryId: String) {
        if (!entryId.startsWith("optimistic_savings_")) {
            optimisticallyDeleteSavingsEntry(entryId)
        }
        viewModelScope.launch { repository.deleteSavingsEntry(entryId) }
    }

    override fun onCleared() {
        super.onCleared()
        autoBackupJob?.cancel()
        syncStatusResetJob?.cancel()
        _computeAggregatesJob?.cancel()
        firestoreListeners.forEach { it.remove() }
    }
}
