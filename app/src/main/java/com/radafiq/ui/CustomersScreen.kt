package com.radafiq.ui

import android.content.ClipData
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.radafiq.data.backup.StatementGenerator
import com.radafiq.data.backup.StatementFormat
import com.radafiq.data.backup.StatementStyle
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.AccountOption
import com.radafiq.data.models.CustomerSettlementEntry
import com.radafiq.data.models.CustomerSummary
import com.radafiq.data.models.CustomerTransaction
import com.radafiq.data.models.IndianAccountCatalog
import com.radafiq.data.models.SettlementHistoryEntry
import com.radafiq.data.models.SplitEntry
import com.radafiq.data.models.TransferHistoryEntry
import com.radafiq.viewmodel.DraftTransactionState
import com.radafiq.viewmodel.MainViewModel
import com.radafiq.viewmodel.TransferEvent
import com.radafiq.viewmodel.groupKey
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Count split groups as 1 logical transaction each
internal fun List<CustomerTransaction>.countLogicalTransactions(): Int {
    // BUG-19: Use a MutableSet and check add() return value to avoid double-counting
    val seenSplitGroups = mutableSetOf<String>()
    var count = 0
    forEach { t ->
        if (t.splitGroupId.isBlank()) {
            count++
        } else {
            // add() returns true only if the element was not already present
            if (seenSplitGroups.add(t.splitGroupId)) {
                count++
            }
        }
    }
    return count
}

private enum class CustomerViewMode(val label: String) {
    ACTIVE("Active"),
    RECYCLE_BIN("Recycle bin")
}

private enum class TransactionTypeFilter(val label: String) {
    ALL("All Transactions"),
    BANK_ACCOUNT("Bank Account"),
    CREDIT_CARD("Credit Card"),
    PERSON("Person")
}

private enum class SettlementFilter(val label: String) {
    UNSETTLED("Unsettled"),
    SETTLED("Settled"),
    ALL("All");

    fun includes(transaction: CustomerTransaction): Boolean = when (this) {
        UNSETTLED -> !transaction.isSettled
        SETTLED -> transaction.isSettled
        ALL -> true
    }
}

private sealed class CustomerListItem {
    data class Header(val letter: Char) : CustomerListItem()
    data class Customer(val summary: CustomerSummary) : CustomerListItem()
}

@Composable
fun CustomersScreen(
    selectedAccountIds: Set<String>,
    vm: MainViewModel = viewModel(),
    modifier: Modifier = Modifier,
    onOpenCustomer: (String) -> Unit = {},
    onAddCustomer: () -> Unit
) {
    val customers by vm.customers.collectAsState()
    val deletedCustomers by vm.deletedCustomers.collectAsState()
    val syncStatus by vm.syncStatus.collectAsState()
    val ledgerCloudState by vm.ledgerCloudState.collectAsState()
    var viewMode by rememberSaveable { mutableStateOf(CustomerViewMode.ACTIVE) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val allVisibleCustomers = if (viewMode == CustomerViewMode.ACTIVE) customers else deletedCustomers

    // Sort alphabetically, then filter by search
    val sortedCustomers = remember(allVisibleCustomers) {
        allVisibleCustomers.sortedBy { it.name.uppercase() }
    }
    val visibleCustomers = remember(sortedCustomers, searchQuery) {
        if (searchQuery.isBlank()) sortedCustomers
        else sortedCustomers.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }

    // Build letter → first list-item index map (accounts for header + search bar items)
    // Item 0 = header, Item 1 = search bar, then customer rows start at index 2
    // When a letter header is inserted, it occupies an item too.
    // We build a flat ordered list of items: LetterHeader | CustomerItem

    val listItems = remember(sortedCustomers, searchQuery) {
        if (visibleCustomers.isEmpty() || searchQuery.isNotBlank()) {
            // No letter headers when searching
            visibleCustomers.map { CustomerListItem.Customer(it) }
        } else {
            val result = mutableListOf<CustomerListItem>()
            var lastLetter: Char? = null
            visibleCustomers.forEach { c ->
                val letter = c.name.firstOrNull()?.uppercaseChar() ?: '#'
                val bucket = if (letter.isLetter()) letter else '#'
                if (bucket != lastLetter) {
                    result.add(CustomerListItem.Header(bucket))
                    lastLetter = bucket
                }
                result.add(CustomerListItem.Customer(c))
            }
            result
        }
    }

    // Letters present in the current list (for the index strip)
    val indexLetters = remember(listItems) {
        listItems.filterIsInstance<CustomerListItem.Header>().map { it.letter }
    }

    // Map letter → lazylist index (offset by 2 for header + search bar fixed items)
    val letterToIndex = remember(listItems) {
        val map = mutableMapOf<Char, Int>()
        listItems.forEachIndexed { i, item ->
            if (item is CustomerListItem.Header) map[item.letter] = i + 2 // +2 for PageHeader + SearchBar
        }
        map
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val isSyncing = syncStatus.state == MainViewModel.SyncState.SYNCING

    val hasAlphabetIndex = viewMode == CustomerViewMode.ACTIVE && searchQuery.isBlank() && indexLetters.isNotEmpty()
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .radafiqScrollBackground()
                .padding(start = 20.dp, end = if (hasAlphabetIndex) 36.dp else 20.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 25.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PageHeader(
                        title = "Customers",
                        subtitle = if (customers.size == 1) "1 active customer ledger" else "${customers.size} active customer ledgers"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onAddCustomer,
                            shape = MaterialTheme.shapes.medium,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.background,
                                contentColor = if (LocalRadafiqDarkTheme.current) Color.White else Color.Black
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.weight(1f).heightIn(min = 49.dp)
                        ) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Add customer")
                        }
                        OutlinedIconButton(
                            onClick = vm::triggerSync,
                            enabled = !isSyncing,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.size(49.dp)
                        ) {
                            val iconModifier = if (isSyncing) {
                                val transition = rememberInfiniteTransition(label = "Ledger sync")
                                val rotation by transition.animateFloat(
                                    initialValue = 0f,
                                    targetValue = 360f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(800, easing = LinearEasing),
                                        repeatMode = RepeatMode.Restart
                                    ),
                                    label = "Sync icon rotation"
                                )
                                Modifier.rotate(rotation)
                            } else Modifier
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Sync ledger",
                                modifier = iconModifier
                            )
                        }
                    }
                    Text(
                        if (isSyncing || syncStatus.state == MainViewModel.SyncState.ERROR) syncStatus.message else ledgerCloudState.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        CustomerViewMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = viewMode == mode,
                                onClick = {
                                    viewMode = mode
                                    coroutineScope.launch { listState.scrollToItem(0) }
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, CustomerViewMode.entries.size),
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search customers") },
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (visibleCustomers.isEmpty()) {
                item {
                    val title = when {
                        searchQuery.isNotBlank() -> "No matching customers"
                        viewMode == CustomerViewMode.ACTIVE -> "No customers yet"
                        else -> "Recycle bin is empty"
                    }
                    val subtitle = when {
                        searchQuery.isNotBlank() -> "Try a different customer name."
                        viewMode == CustomerViewMode.ACTIVE -> "Add a customer to start tracking their transactions."
                        else -> "Deleted customer ledgers will appear here."
                    }
                    EmptyState(title, subtitle)
                }
            } else {
                items(listItems, key = { item ->
                    when (item) {
                        is CustomerListItem.Header -> "header_${item.letter}"
                        is CustomerListItem.Customer -> item.summary.id
                    }
                }) { item ->
                    when (item) {
                        is CustomerListItem.Header -> {
                            Text(
                                text = item.letter.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(top = 4.dp, bottom = 2.dp, start = 4.dp)
                            )
                        }
                        is CustomerListItem.Customer -> {
                            val customer = item.summary
                            if (viewMode == CustomerViewMode.ACTIVE) {
                                CustomerListRow(
                                    customer = customer,
                                    onClick = { onOpenCustomer(customer.id) }
                                )
                            } else {
                                DeletedCustomerCard(
                                    customer = customer,
                                    onRestore = { vm.restoreCustomer(customer.id) },
                                    onDeleteForever = {
                                        vm.permanentlyDeleteCustomer(
                                            customerId = customer.id,
                                            customerName = customer.name
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Alphabet index strip — only show in active mode with no search query
        if (hasAlphabetIndex) {
            AlphabetIndexStrip(
                letters = indexLetters,
                onLetterSelected = { letter ->
                    letterToIndex[letter]?.let { idx ->
                        coroutineScope.launch { listState.scrollToItem(idx) }
                    }
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(end = 4.dp, top = 80.dp, bottom = 120.dp)
            )
        }
    }
}

@Composable
private fun AlphabetIndexStrip(
    letters: List<Char>,
    onLetterSelected: (Char) -> Unit,
    modifier: Modifier = Modifier
) {
    var stripHeightPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current

    Box(
        modifier = modifier
            .widthIn(min = 20.dp)
            .onSizeChanged { stripHeightPx = it.height }
            .pointerInput(letters) {
                detectDragGestures(
                    onDragStart = { offset ->
                        if (letters.isEmpty() || stripHeightPx == 0) return@detectDragGestures
                        val idx = ((offset.y / stripHeightPx) * letters.size)
                            .toInt().coerceIn(0, letters.lastIndex)
                        onLetterSelected(letters[idx])
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        if (letters.isEmpty() || stripHeightPx == 0) return@detectDragGestures
                        val idx = ((change.position.y / stripHeightPx) * letters.size)
                            .toInt().coerceIn(0, letters.lastIndex)
                        onLetterSelected(letters[idx])
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxHeight()
        ) {
            letters.forEach { letter ->
                Text(
                    text = letter.toString(),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clickable { onLetterSelected(letter) }
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun CustomerCard(
    customer: CustomerSummary,
    vm: MainViewModel,
    selectedAccountIds: Set<String>,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    var showAddTransaction by remember { mutableStateOf(false) }
    var transactionToEdit by remember { mutableStateOf<CustomerTransaction?>(null) }
    var transactionToDelete by remember { mutableStateOf<CustomerTransaction?>(null) }
    var transactionFilter by remember(customer.id) { mutableStateOf(TransactionTypeFilter.ALL) }
    // FIX-17: Confirmation dialog state before deleting a customer
    var showDeleteConfirm by remember { mutableStateOf(false) }
    // Settled transactions are hidden by default; toggle below reveals them
    var showSettled by remember { mutableStateOf(false) }
    // End date filter — when set, only transactions with transactionDate <= endDateFilter are shown
    var endDateFilter by remember { mutableStateOf<String?>(null) }

    // Auto-reopen dialog if a draft exists for this customer (e.g. after biometric lock)
    val draft by vm.draftTransaction.collectAsState()
    LaunchedEffect(draft.customerId) {
        if (draft.customerId == customer.id && !draft.isEmpty) {
            showAddTransaction = true
        }
    }

    val filteredTransactions = remember(customer.snapshotVersion, transactionFilter, showSettled, endDateFilter) {
        val edf = endDateFilter
        val predicate: ((CustomerTransaction) -> Boolean)? = when (transactionFilter) {
            TransactionTypeFilter.ALL -> null
            TransactionTypeFilter.BANK_ACCOUNT -> { t -> t.accountKind == AccountKind.BANK_ACCOUNT }
            TransactionTypeFilter.CREDIT_CARD -> { t -> t.accountKind == AccountKind.CREDIT_CARD }
            TransactionTypeFilter.PERSON -> { t -> t.accountKind == AccountKind.PERSON }
        }
        val today = java.time.LocalDate.now()
        // BUG-17: Do NOT pre-sort here — buildGroupedTransactions handles sorting by group date/total.
        // Pre-sorting by individual amount before grouping produces incorrect group order for splits.
        customer.transactions
            .filter { t -> t.isVisibleInTransactions(today) }
            .filter { t -> edf == null || t.transactionDate <= edf }
            .filter { t -> showSettled || !t.isSettled }
            .let { if (predicate == null) it else it.filter(predicate) }
    }

    // Count settled transactions currently hidden (for the toggle chip)
    val settledHiddenCount = remember(customer.snapshotVersion, transactionFilter, showSettled, endDateFilter) {
        if (showSettled) 0
        else {
            val edf = endDateFilter
            val predicate: ((CustomerTransaction) -> Boolean)? = when (transactionFilter) {
                TransactionTypeFilter.ALL -> null
                TransactionTypeFilter.BANK_ACCOUNT -> { t -> t.accountKind == AccountKind.BANK_ACCOUNT }
                TransactionTypeFilter.CREDIT_CARD -> { t -> t.accountKind == AccountKind.CREDIT_CARD }
                TransactionTypeFilter.PERSON -> { t -> t.accountKind == AccountKind.PERSON }
            }
            val today = java.time.LocalDate.now()
            customer.transactions
                .filter { t -> t.isVisibleInTransactions(today) && t.isSettled }
                .filter { t -> edf == null || t.transactionDate <= edf }
                .let { if (predicate == null) it else it.filter(predicate) }
                .size
        }
    }
    FlowCard(
        accentColor = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .animateContentSize()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .bounceClick(onClick = onToggleExpanded)
                        .padding(4.dp)
                ) {
                    AdaptiveHeaderRow(
                        leading = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .width(48.dp)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = initialsFor(customer.name),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Column(modifier = Modifier.padding(start = 12.dp)) {
                                    Text(
                                        text = customer.name,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${customer.transactions.countLogicalTransactions()} transaction(s)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        },
                        trailing = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Balance",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    AnimatedMoney(
                                        value = customer.balance,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (customer.balance > 0.0) {
                                            warningColor()
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        // FIX-17: Show confirmation before deleting
                                        showDeleteConfirm = true
                                    }
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "Delete Customer",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowUp,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    ResponsiveTwoPane(
                        first = { itemModifier ->
                            MetricPill(
                                label = "Used",
                                amountValue = customer.totalAmount,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = itemModifier
                            )
                        },
                        second = { itemModifier ->
                            MetricPill(
                                label = "Customer Paid",
                                amountValue = customer.creditDueAmount,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = itemModifier
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    AccentValueRow(
                        label = "Balance Remaining",
                        amountValue = customer.balance,
                        color = if (customer.balance > 0.0) warningColor() else MaterialTheme.colorScheme.primary
                    )

                    Text(
                        text = "Manual paid ${formatMoney(customer.manualPaidAmount)} • Settled ${formatMoney(customer.settledTransactionAmount)} • Partial ${formatMoney(customer.partialPaidAmount)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp)
                    )

                    Text(
                        text = "Tap to hide transaction details",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                CustomerSectionHeader(
                    title = "Transactions",
                    actionLabel = "Add",
                    onAction = { showAddTransaction = true }
                )

                TransactionTypeDropdown(
                    selectedFilter = transactionFilter,
                    onFilterSelected = { transactionFilter = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 8.dp)
                )

                // Filter chips row: settled toggle + end date
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Settled toggle chip — shown when there are hidden settled transactions
                    if (settledHiddenCount > 0 || showSettled) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (showSettled) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                )
                                .border(
                                    1.dp,
                                    if (showSettled) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    RoundedCornerShape(999.dp)
                                )
                                .clickable { showSettled = !showSettled }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (showSettled) "Hide Settled" else "${settledHiddenCount} Settled",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (showSettled) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // End Date filter chip
                    val endDatePickerOpen = remember { mutableStateOf(false) }
                    val currentEndDate = endDateFilter
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (currentEndDate != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            )
                            .border(
                                1.dp,
                                if (currentEndDate != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                RoundedCornerShape(999.dp)
                            )
                            .clickable { endDatePickerOpen.value = true }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DateRange,
                            contentDescription = "End Date",
                            tint = if (currentEndDate != null) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (currentEndDate != null) formatDisplayDate(currentEndDate) else "End Date",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (currentEndDate != null) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (currentEndDate != null) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear end date",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { endDateFilter = null }
                            )
                        }
                    }
                    if (endDatePickerOpen.value) {
                        val todayEpochMillis = java.time.LocalDate.now()
                            .atStartOfDay(java.time.ZoneOffset.UTC)
                            .toInstant().toEpochMilli()
                        val datePickerState = androidx.compose.material3.rememberDatePickerState(
                            initialSelectedDateMillis = endDateFilter?.let { iso ->
                                runCatching {
                                    java.time.LocalDate.parse(iso)
                                        .atStartOfDay(java.time.ZoneOffset.UTC)
                                        .toInstant().toEpochMilli()
                                }.getOrNull()
                            } ?: System.currentTimeMillis(),
                            selectableDates = object : androidx.compose.material3.SelectableDates {
                                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                                    return utcTimeMillis <= todayEpochMillis
                                }
                            }
                        )
                        androidx.compose.material3.DatePickerDialog(
                            onDismissRequest = { endDatePickerOpen.value = false },
                            confirmButton = {
                                androidx.compose.material3.TextButton(onClick = {
                                    val millis = datePickerState.selectedDateMillis
                                    if (millis != null) {
                                        val iso = java.time.Instant.ofEpochMilli(millis)
                                            .atZone(java.time.ZoneOffset.UTC)
                                            .toLocalDate().toString()
                                        endDateFilter = iso
                                    }
                                    endDatePickerOpen.value = false
                                }) { Text("OK") }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = {
                                    endDatePickerOpen.value = false
                                }) { Text("Cancel") }
                            }
                        ) {
                            androidx.compose.material3.DatePicker(state = datePickerState)
                        }
                    }
                }

                val today = java.time.LocalDate.now()

                // BUG-09: Use remember to avoid recomputing grouped transactions on every recomposition
                // filteredTransactions is already visibility-filtered, type-filtered, and settled-filtered
                val grouped = remember(customer.snapshotVersion, transactionFilter, showSettled, endDateFilter) {
                    buildGroupedTransactions(filteredTransactions)
                }

                if (grouped.isEmpty()) {
                    EmptyInlineState("No transactions for this selection.")
                } else {
                    val displayData = remember(grouped) {
                        val filteredDue = grouped.sumOf { group ->
                            group.splits.sumOf { split ->
                                if (split.isSettled) 0.0
                                else (split.amount - split.partialPaidAmount).coerceAtLeast(0.0)
                            }
                        }
                        var runningBal = filteredDue
                        val groupsWithBal = grouped.map { group ->
                            val groupDue = group.splits.sumOf { split ->
                                if (split.isSettled) 0.0
                                else (split.amount - split.partialPaidAmount).coerceAtLeast(0.0)
                            }
                            val entry = group to runningBal
                            runningBal -= groupDue
                            entry
                        }
                        val byDate = groupsWithBal.groupBy { (g, _) -> g.transactionDate }
                        val sortedDates = byDate.keys.sortedDescending()
                        Pair(byDate, sortedDates)
                    }
                    val (byDate, sortedDates) = displayData
                    sortedDates.forEach { date ->
                        DateSeparatorChip(date = date, today = today)
                        byDate[date]?.forEach { (group, bal) ->
                            if (group.splits.size > 1) {
                                SplitTransactionRow(
                                    group = group,
                                    runningBalance = bal,
                                    onDeleteAll = { vm.deleteSplitTransactions(customer.id, group.key) },
                                    onSettledChangeAll = { settled ->
                                        vm.setTransactionsSettled(group.splits.map { it.id }, settled)
                                    },
                                    onSettledChange = { txnId, settled -> vm.toggleTransactionSettled(txnId, settled) },
                                    onPartialPayment = { txnId, amount -> vm.addPartialPayment(txnId, amount) },
                                    onEditSplit = { transactionToEdit = it }
                                )
                            } else {
                                val transaction = group.splits.first()
                                TransactionRow(
                                    transaction = transaction,
                                    runningBalance = bal,
                                    onEdit = { transactionToEdit = transaction },
                                    onDelete = { transactionToDelete = transaction },
                                    onSettledChange = { vm.toggleTransactionSettled(transaction.id, it) },
                                    onPartialPayment = { amount -> vm.addPartialPayment(transaction.id, amount) }
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .bounceClick(onClick = onToggleExpanded)
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = customer.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Due ${formatMoney(customer.balance)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (customer.balance > 0.0) {
                                warningColor()
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            textAlign = TextAlign.End
                        )
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showAddTransaction) {
        TransactionEditorDialog(
            customer = customer,
            selectedAccountIds = selectedAccountIds,
            transaction = null,
            onDismiss = { showAddTransaction = false },
            onSave = { transactionName, accountId, accountName, accountKind, amount, transactionDate, personName, _ ->
                vm.addTransaction(
                    customerId = customer.id,
                    transactionName = transactionName,
                    customerName = customer.name,
                    accountId = accountId,
                    accountName = accountName,
                    accountKind = accountKind,
                    amount = amount,
                    transactionDate = transactionDate,
                    personName = personName
                )
                showAddTransaction = false
            },
            onSaveSplit = { transactionName, transactionDate, _, splits ->
                vm.addSplitTransactions(
                    customerId = customer.id,
                    customerName = customer.name,
                    transactionName = transactionName,
                    transactionDate = transactionDate,
                    splits = splits
                )
                showAddTransaction = false
            },
            onSaveEmi = { transactionName, accountId, accountName, months, totalAmount, transactionDate, firstMonthOverride, dateOverrides ->
                vm.addEmiTransactions(
                    customerId = customer.id,
                    transactionName = transactionName,
                    customerName = customer.name,
                    accountId = accountId,
                    accountName = accountName,
                    totalAmount = totalAmount,
                    transactionDate = transactionDate,
                    months = months,
                    firstMonthOverride = firstMonthOverride,
                    dateOverrides = dateOverrides
                )
                showAddTransaction = false
            }
        )
    }

    transactionToEdit?.let { transaction ->
        TransactionEditorDialog(
            customer = customer,
            selectedAccountIds = selectedAccountIds,
            transaction = transaction,
            onDismiss = { transactionToEdit = null },
            onSave = { transactionName, accountId, accountName, accountKind, amount, transactionDate, personName, dueDate ->
                vm.updateTransaction(
                    transactionId = transaction.id,
                    transactionName = transactionName,
                    accountId = accountId,
                    accountName = accountName,
                    accountKind = accountKind,
                    amount = amount,
                    transactionDate = transactionDate,
                    personName = personName,
                    dueDate = if (transaction.isEmi) dueDate else ""
                )
                transactionToEdit = null
            },
            onSaveSplit = if (transaction.isEmi && !transaction.isSplit && !transaction.isSettled && transaction.partialPaidAmount == 0.0) { transactionName, transactionDate, dueDate, splits ->
                vm.convertEmiInstallmentToSplit(
                    originalTransactionId = transaction.id,
                    customerId = customer.id,
                    customerName = customer.name,
                    transactionName = transactionName,
                    transactionDate = transactionDate,
                    dueDate = dueDate,
                    emiGroupId = transaction.emiGroupId,
                    emiIndex = transaction.emiIndex,
                    emiTotal = transaction.emiTotal,
                    splits = splits
                )
                transactionToEdit = null
            } else null
        )
    }

    // FIX-17: Confirmation dialog before moving customer to recycle bin
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Move to Recycle Bin?") },
            text = {
                Text(
                    "\"${customer.name}\" will be moved to the Recycle Bin. " +
                    "You can restore or permanently delete them from there.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        vm.deleteCustomer(customerId = customer.id, customerName = customer.name)
                    }
                ) {
                    Text("Move to Bin", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    // Transaction delete confirmation — at card level so it survives recomposition
    transactionToDelete?.let { txn ->
        AlertDialog(
            onDismissRequest = { transactionToDelete = null },
            title = { Text("Delete transaction?") },
            text = {
                Text(
                    "\"${txn.name}\" (${formatMoney(txn.amount)}) will be permanently deleted. This cannot be undone.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteTransaction(txn.id)
                    transactionToDelete = null
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { transactionToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    val historyList by vm.settlementHistory.collectAsState()
    val historyLoading by vm.settlementHistoryLoading.collectAsState()
}

// ── Simple list row — tapping opens the detail screen ────────────────────────
@Composable
fun CustomerListRow(customer: CustomerSummary, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val transactionCount = remember(customer.transactions) {
        customer.transactions.filter { it.isVisibleInTransactions() }.countLogicalTransactions()
    }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium),
                contentAlignment = Alignment.Center
            ) {
                Text(initialsFor(customer.name), style = MaterialTheme.typography.labelLarge)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(customer.name.ifBlank { "Unnamed customer" }, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (transactionCount == 1) "1 transaction" else "$transactionCount transactions",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Column(
                modifier = Modifier.widthIn(max = 149.dp),
                horizontalAlignment = Alignment.End
            ) {
                AnimatedMoney(
                    value = customer.balance,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2
                )
                Text(
                    if (customer.balance > 0.0) "Due" else "Settled",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                if (customer.savingsBalance > 0.0) {
                    Text(
                        "Savings ${formatMoney(customer.savingsBalance)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CustomerDetailScreen(
    customerId: String,
    selectedAccountIds: Set<String>,
    vm: MainViewModel = viewModel(),
    onBack: () -> Unit,
    onOpenSavings: (String) -> Unit = {},
    snackbarHostState: SnackbarHostState = SnackbarHostState(),
    focusedTransactionId: String = ""
) {
    val confirmation = rememberOperationConfirmation()
    val customers by vm.customers.collectAsState()
    val customer = customers.find { it.id == customerId }

    if (customer == null) {
        // Customer was deleted — navigate back, show background while waiting
        LaunchedEffect(Unit) { onBack() }
        RadafiqBackground { Box(modifier = Modifier.fillMaxSize()) }
        return
    }

    var showAddTransaction by remember { mutableStateOf(false) }
    var editingCustomerName by rememberSaveable(customerId) { mutableStateOf<String?>(null) }
    var transactionToEdit by remember { mutableStateOf<CustomerTransaction?>(null) }
    // transactionToDelete lives at screen level so the confirmation dialog survives
    // LazyColumn item recomposition (which would destroy dialog state inside items)
    var transactionToDelete by remember { mutableStateOf<CustomerTransaction?>(null) }
    var transactionFilter by remember { mutableStateOf(TransactionTypeFilter.ALL) }
    var showShareDialog by remember { mutableStateOf(false) }
    var balanceSharePreview by remember(customerId) { mutableStateOf<String?>(null) }
    var showPaidBreakdown by remember { mutableStateOf(false) }
    var showAllHistory by remember { mutableStateOf(false) }
    val focusedTransaction = customer.transactions.firstOrNull { it.id == focusedTransactionId }
    var settlementFilter by rememberSaveable(customerId, focusedTransactionId) {
        mutableStateOf(if (focusedTransaction?.isSettled == true) SettlementFilter.SETTLED else SettlementFilter.UNSETTLED)
    }
    val showSettled = settlementFilter != SettlementFilter.UNSETTLED
    val detailListState = rememberLazyListState()
    var scrolledToTransaction by rememberSaveable(customerId, focusedTransactionId) { mutableStateOf(false) }
    // End date filter — when set, only transactions with transactionDate <= endDateFilter are shown
    var endDateFilter by remember { mutableStateOf<String?>(null) }
    var showingTransferTransaction by remember { mutableStateOf<CustomerTransaction?>(null) }
    var showingBulkTransfer by remember { mutableStateOf<List<CustomerTransaction>?>(null) }
    var showingTransferHistoryForTxn by remember { mutableStateOf<String?>(null) }
    var selectMode by remember { mutableStateOf(false) }
    var selectedTransactionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val coroutineScope = rememberCoroutineScope()

    // Auto-reopen dialog if a draft exists for this customer (e.g. after biometric lock)
    val draft by vm.draftTransaction.collectAsState()
    LaunchedEffect(draft.customerId) {
        if (draft.customerId == customerId && !draft.isEmpty) {
            showAddTransaction = true
        }
    }

    val filteredTransactions = remember(customer.snapshotVersion, transactionFilter, settlementFilter, endDateFilter, focusedTransactionId) {
        val edf = endDateFilter
        val predicate: ((CustomerTransaction) -> Boolean)? = when (transactionFilter) {
            TransactionTypeFilter.ALL -> null
            TransactionTypeFilter.BANK_ACCOUNT -> { t -> t.accountKind == AccountKind.BANK_ACCOUNT }
            TransactionTypeFilter.CREDIT_CARD -> { t -> t.accountKind == AccountKind.CREDIT_CARD }
            TransactionTypeFilter.PERSON -> { t -> t.accountKind == AccountKind.PERSON }
        }
        val today = LocalDate.now()
        // BUG-35: Do NOT pre-sort here — buildGroupedTransactions handles sorting by group date/total.
        // Pre-sorting by individual amount before grouping produces incorrect group order for splits.
        val visible = customer.transactions
            .filter { t -> t.id == focusedTransactionId || t.isVisibleInTransactions(today) }
            .filter { t -> edf == null || t.transactionDate <= edf }
            .filter(settlementFilter::includes)
            .let { if (predicate == null) it else it.filter(predicate) }
        buildGroupedTransactions(visible)
    }

    // Selected transactions for bulk transfer — includes split group and EMI group siblings.
    // Uses customer.transactions as the source so all siblings (even hidden by endDate/settled)
    // are included in the transfer as expected.
    val selectedTransactions: List<CustomerTransaction> by remember(customer.snapshotVersion, selectedTransactionIds, customer.transactions) {
        val ids = selectedTransactionIds
        val txnList = customer.transactions
        val selectedSplitGroups = txnList.filter { it.id in ids && it.splitGroupId.isNotBlank() }
            .map { it.splitGroupId }.toSet()
        val selectedEmiGroups = txnList.filter { it.id in ids && it.emiGroupId.isNotBlank() }
            .map { it.emiGroupId }.toSet()
        mutableStateOf(txnList.filter { t ->
            t.id in ids ||
                (t.splitGroupId.isNotBlank() && t.splitGroupId in selectedSplitGroups) ||
                (t.emiGroupId.isNotBlank() && t.emiGroupId in selectedEmiGroups)
        })
    }

    val groupedTransactions = filteredTransactions

    val customerDetailDisplayData = remember(filteredTransactions) {
        val fd = filteredTransactions.sumOf { group ->
            group.splits.sumOf { split ->
                if (split.isSettled) 0.0
                else (split.amount - split.partialPaidAmount).coerceAtLeast(0.0)
            }
        }
        val gwb: List<Pair<TransactionGroup, Double>> = run {
            var runningBal = fd
            filteredTransactions.map { group ->
                val groupDue = group.splits.sumOf { split ->
                    if (split.isSettled) 0.0
                    else (split.amount - split.partialPaidAmount).coerceAtLeast(0.0)
                }
                val entry = group to runningBal
                runningBal -= groupDue
                entry
            }
        }
        val byDate = gwb.groupBy { (group, _) -> group.transactionDate }
        val sortedDates = byDate.keys.sortedDescending()
        Triple(gwb, byDate, sortedDates)
    }
    val customerToday = remember { LocalDate.now() }

    // Account breakdown — group all visible transactions by account name+kind
    data class AccountBreakdown(
        val accountId: String,
        val accountName: String,
        val accountKind: AccountKind,
        val totalUsed: Double,
        val totalDue: Double
    )
    val accountBreakdowns = remember(customer.snapshotVersion, showSettled, endDateFilter) {
        val edf = endDateFilter
        val today = LocalDate.now()
        val visible = customer.transactions.filter { t ->
            t.isVisibleInTransactions(today) &&
                (edf == null || t.transactionDate <= edf) &&
                (showSettled || !t.isSettled)
        }
        val map = linkedMapOf<String, AccountBreakdown>()
        visible.forEach { t ->
            val key = "${t.accountKind.name}::${t.accountId}"
            val due = if (t.isSettled) 0.0 else (t.amount - t.partialPaidAmount).coerceAtLeast(0.0)
            val existing = map[key]
            if (existing == null) {
                map[key] = AccountBreakdown(
                    accountId = t.accountId,
                    accountName = t.accountName,
                    accountKind = t.accountKind,
                    totalUsed = t.amount,
                    totalDue = due
                )
            } else {
                map[key] = existing.copy(
                    totalUsed = existing.totalUsed + t.amount,
                    totalDue = existing.totalDue + due
                )
            }
        }
        map.values.sortedWith(
            compareByDescending<AccountBreakdown> { it.totalDue }
                .thenByDescending { it.totalUsed }
        )
    }

    // ── Account-level payment state ───────────────────────────────────────────
    // Holds the breakdown row for which the payment dialog is open
    var accountPayTarget by remember { mutableStateOf<AccountBreakdown?>(null) }
    var accountPayAmount by remember { mutableStateOf("") }
    var accountPaySavingId by remember { mutableStateOf<String?>(null) }
    var accountPayError by remember { mutableStateOf<String?>(null) }

    fun submitAccountPayment(accountId: String, amount: Double, onSuccess: () -> Unit = {}) {
        if (accountPaySavingId != null) return
        accountPaySavingId = accountId
        coroutineScope.launch {
            try {
                vm.applyAccountPayment(customer.id, accountId, amount)
                onSuccess()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                accountPayError = e.localizedMessage ?: "Could not record the payment. Try again."
            } finally {
                accountPaySavingId = null
            }
        }
    }

    accountPayError?.let { message ->
        AlertDialog(
            onDismissRequest = { accountPayError = null },
            title = { Text("Payment failed") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { accountPayError = null }) { Text("OK") } }
        )
    }

    val liveSummary = customer
    val showsSavings = customer.savingsBalance > 0.0 || customer.savingsEntries.isNotEmpty()
    val focusedGroupKey = filteredTransactions.firstOrNull { group ->
        group.splits.any { it.id == focusedTransactionId }
    }?.key
    val tabHeaderOffset = with(LocalDensity.current) { 52.dp.roundToPx() }
    if (focusedGroupKey != null && !scrolledToTransaction) {
        val (_, byDate, dates) = customerDetailDisplayData
        // Summary, history, settlement tabs and transaction filters, followed by date sections.
        var targetIndex = 4 + (if (showsSavings) 1 else 0) + (if (accountBreakdowns.isNotEmpty()) 1 else 0)
        for (date in dates) {
            val rows = byDate.getValue(date)
            val rowIndex = rows.indexOfFirst { it.first.key == focusedGroupKey }
            targetIndex++
            if (rowIndex >= 0) {
                targetIndex += rowIndex
                break
            }
            targetIndex += rows.size
        }
        LaunchedEffect(focusedGroupKey, targetIndex) {
            detailListState.scrollToItem(targetIndex, scrollOffset = -tabHeaderOffset)
            scrolledToTransaction = true
        }
    }

    RadafiqBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                LedgerBackBar(
                    title = customer.name,
                    subtitle = "Balance ${formatMoney(liveSummary.balance)}",
                    onBack = onBack
                ) {
                    IconButton(onClick = { showAddTransaction = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add transaction")
                    }
                    var actionsOpen by rememberSaveable { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { actionsOpen = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "Customer options")
                        }
                        DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Edit customer name") },
                                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = {
                                    actionsOpen = false
                                    editingCustomerName = customer.name
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Savings") },
                                leadingIcon = { Icon(Icons.Filled.Savings, null) },
                                onClick = {
                                    actionsOpen = false
                                    onOpenSavings(customer.id)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share statement") },
                                leadingIcon = { Icon(Icons.Filled.Share, null) },
                                onClick = {
                                    actionsOpen = false
                                    showShareDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share balance as text") },
                                leadingIcon = { Icon(Icons.Filled.Share, null) },
                                onClick = {
                                    actionsOpen = false
                                    balanceSharePreview = balanceShareMessage(customer.name, liveSummary.balance, LocalDate.now())
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete customer") },
                                leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                onClick = {
                                    actionsOpen = false
                                    confirmation.request(
                                        "Move customer to recycle bin?",
                                        "${customer.name} and their ledger will be moved to the recycle bin.",
                                        "Move to bin",
                                        destructive = true
                                    ) { vm.deleteCustomer(customerId = customer.id, customerName = customer.name) }
                                }
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = detailListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .radafiqScrollBackground()
                        .padding(padding)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = if (selectMode) 180.dp else 120.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                // Summary strip — keyed on snapshotVersion so LazyColumn recomposes
                // this item immediately when data changes (lazy items won't update otherwise)
                item(key = "summary_${customer.snapshotVersion}") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricPill(
                            label = "Used",
                            amountValue = liveSummary.totalAmount,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricPill(
                            label = "Paid",
                            amountValue = liveSummary.creditDueAmount,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    vm.loadAllSettlementHistory(customer)
                                    showPaidBreakdown = true
                                }
                        )
                        MetricPill(
                            label = "Balance",
                            amountValue = liveSummary.balance,
                            color = if (liveSummary.balance > 0.0) warningColor()
                                    else MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Savings balance chip (only if there are savings)
                if (showsSavings) {
                    item(key = "savings_${customer.snapshotVersion}") {
                        AccentValueRow(
                            label = "Savings Balance",
                            amountValue = customer.savingsBalance,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Settlement History button — loads all payment events across every
                // transaction for this customer in one consolidated view
                item(key = "history_btn_${customer.snapshotVersion}") {
                    OutlinedButton(
                        onClick = {
                            showAllHistory = true
                            vm.loadAllSettlementHistory(customer)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Restore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Settlement History",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Account breakdown — credit card and bank account totals
                if (accountBreakdowns.isNotEmpty()) {
                    item(key = "breakdown_${customer.snapshotVersion}") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                    RoundedCornerShape(16.dp)
                                )
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Account Breakdown",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                            accountBreakdowns.forEach { breakdown ->
                                val accent = accountAccent(breakdown.accountKind)
                                val kindLabel = when (breakdown.accountKind) {
                                    AccountKind.CREDIT_CARD -> "Credit Card"
                                    AccountKind.BANK_ACCOUNT -> "Bank Account"
                                    else -> breakdown.accountKind.label
                                }
                                val showDueAsPrimary = breakdown.totalDue > 0.0 &&
                                    breakdown.totalDue != breakdown.totalUsed
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(accent.copy(alpha = 0.07f))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(accent)
                                            )
                                            Column {
                                                Text(
                                                    text = breakdown.accountName,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = kindLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = accent
                                                )
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            AnimatedMoney(
                                                value = if (showDueAsPrimary) breakdown.totalDue else breakdown.totalUsed,
                                                style = if (showDueAsPrimary) MaterialTheme.typography.bodyMedium
                                                        else MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (showDueAsPrimary) warningColor() else accent
                                            )
                                            Text(
                                                text = if (breakdown.totalDue > 0.0) {
                                                    if (showDueAsPrimary) "Total ${formatMoney(breakdown.totalUsed)}"
                                                    else "Due ${formatMoney(breakdown.totalDue)}"
                                                } else {
                                                    "✓ Settled"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (breakdown.totalDue > 0.0 && !showDueAsPrimary) warningColor()
                                                        else if (showDueAsPrimary) MaterialTheme.colorScheme.onSurfaceVariant
                                                        else MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    // Pay buttons — only show when there is an outstanding due
                                    if (breakdown.totalDue > 0.0) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                                        ) {
                                            // Partial pay button
                                            OutlinedButton(
                                                onClick = {
                                                    accountPayTarget = breakdown
                                                    accountPayAmount = ""
                                                },
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                                    horizontal = 12.dp, vertical = 4.dp
                                                ),
                                                border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                                                enabled = accountPaySavingId == null
                                            ) {
                                                Text(
                                                    "Partial Pay",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = accent
                                                )
                                            }
                                            // Full payment button
                                            Button(
                                                onClick = {
                                                    confirmation.request(
                                                        "Record full payment?",
                                                        "Apply ${formatMoney(breakdown.totalDue)} to ${breakdown.accountName} for ${customer.name}.",
                                                        "Record payment"
                                                    ) {
                                                        submitAccountPayment(breakdown.accountId, breakdown.totalDue)
                                                    }
                                                },
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                                    horizontal = 12.dp, vertical = 4.dp
                                                ),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = accent,
                                                    contentColor = contentColorFor(accent)
                                                ),
                                                enabled = accountPaySavingId == null
                                            ) {
                                                Text(
                                                    if (accountPaySavingId == breakdown.accountId) "Saving…" else "Full Payment",
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                stickyHeader(key = "settlement-tabs") {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                    ) {
                        SettlementFilter.entries.forEachIndexed { index, filter ->
                            SegmentedButton(
                                selected = settlementFilter == filter,
                                onClick = {
                                    settlementFilter = filter
                                    selectedTransactionIds = emptySet()
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, SettlementFilter.entries.size),
                                label = { Text(filter.label) }
                            )
                        }
                    }
                }

                // Filter chips
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TransactionFilterChips(
                            selectedFilter = transactionFilter,
                            onFilterSelected = { transactionFilter = it }
                        )
                        // End Date filter chip
                        val endDatePickerOpen = remember { mutableStateOf(false) }
                        val currentEndDate = endDateFilter
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (currentEndDate != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                )
                                .border(
                                    1.dp,
                                    if (currentEndDate != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    RoundedCornerShape(999.dp)
                                )
                                .clickable { endDatePickerOpen.value = true }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DateRange,
                                contentDescription = "End Date",
                                tint = if (currentEndDate != null) MaterialTheme.colorScheme.primary
                                       else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (currentEndDate != null) formatDisplayDate(currentEndDate)
                                       else "End Date",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (currentEndDate != null) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (currentEndDate != null) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear end date",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { endDateFilter = null }
                                )
                            }
                        }
                        if (endDatePickerOpen.value) {
                            val todayEpochMillis = java.time.LocalDate.now()
                                .atStartOfDay(java.time.ZoneOffset.UTC)
                                .toInstant().toEpochMilli()
                            val datePickerState = androidx.compose.material3.rememberDatePickerState(
                                initialSelectedDateMillis = endDateFilter?.let { iso ->
                                    runCatching {
                                        java.time.LocalDate.parse(iso)
                                            .atStartOfDay(java.time.ZoneOffset.UTC)
                                            .toInstant().toEpochMilli()
                                    }.getOrNull()
                                } ?: System.currentTimeMillis(),
                                selectableDates = object : androidx.compose.material3.SelectableDates {
                                    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                                        return utcTimeMillis <= todayEpochMillis
                                    }
                                }
                            )
                            androidx.compose.material3.DatePickerDialog(
                                onDismissRequest = { endDatePickerOpen.value = false },
                                confirmButton = {
                                    androidx.compose.material3.TextButton(onClick = {
                                        val millis = datePickerState.selectedDateMillis
                                        if (millis != null) {
                                            val iso = java.time.Instant.ofEpochMilli(millis)
                                                .atZone(java.time.ZoneOffset.UTC)
                                                .toLocalDate().toString()
                                            endDateFilter = iso
                                        }
                                        endDatePickerOpen.value = false
                                    }) { Text("OK") }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(onClick = {
                                        endDatePickerOpen.value = false
                                    }) { Text("Cancel") }
                                }
                            ) {
                                androidx.compose.material3.DatePicker(state = datePickerState)
                            }
                        }
                        // Select mode toggle
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (selectMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                )
                                .border(
                                    1.dp,
                                    if (selectMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    RoundedCornerShape(999.dp)
                                )
                                .clickable {
                                    selectMode = !selectMode
                                    if (!selectMode) selectedTransactionIds = emptySet()
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (selectMode) "Done" else "Select",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selectMode) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (filteredTransactions.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(280.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            EmptyState(
                                title = "No transactions",
                                subtitle = if (endDateFilter != null)
                                    "No transactions found on or before ${formatDisplayDate(endDateFilter!!)}."
                                else
                                    "Tap + to add the first transaction for ${customer.name}."
                            )
                        }
                    }
                } else {
                    val (_, byDate, sortedDates) = customerDetailDisplayData

                    sortedDates.forEach { date ->
                        // Date header
                        item(key = "date_$date") {
                            DateSeparatorChip(date = date, today = customerToday)
                        }
                        // Transactions under this date
                        val groupsForDate = byDate[date] ?: emptyList()
                        items(groupsForDate, key = { (group, _) -> group.key }) { (group, runningBal) ->
                            val focusModifier = if (group.key == focusedGroupKey) {
                                Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                                    .padding(3.dp)
                            } else Modifier
                            Box(modifier = focusModifier.fillMaxWidth()) {
                                if (group.splits.size > 1) {
                                    val allSplitIds = group.splits.map { it.id }
                                    val allSel = selectMode && allSplitIds.all { it in selectedTransactionIds }
                                    SplitTransactionRow(
                                        group = group,
                                        runningBalance = runningBal,
                                        onDeleteAll = { vm.deleteSplitTransactions(customer.id, group.key) },
                                        onSettledChangeAll = { settled ->
                                            vm.setTransactionsSettled(group.splits.map { it.id }, settled)
                                        },
                                        onSettledChange = { txnId, settled -> vm.toggleTransactionSettled(txnId, settled) },
                                        onPartialPayment = { txnId, amount -> vm.addPartialPayment(txnId, amount) },
                                        onEditSplit = { transactionToEdit = it },
                                        onTransfer = { showingTransferTransaction = group.splits.first() },
                                        onViewTransferHistory = { showingTransferHistoryForTxn = group.splits.first().id },
                                        selectMode = selectMode,
                                        isSelected = allSel,
                                        onToggleSelect = {
                                            selectedTransactionIds = if (allSel) {
                                                selectedTransactionIds - allSplitIds.toSet()
                                            } else {
                                                selectedTransactionIds + allSplitIds.toSet()
                                            }
                                        }
                                    )
                                } else {
                                    val transaction = group.splits.first()
                                    val txnId = transaction.id
                                    TransactionRow(
                                        transaction = transaction,
                                        runningBalance = runningBal,
                                        onEdit = { transactionToEdit = transaction },
                                        onDelete = { transactionToDelete = transaction },
                                        onSettledChange = { vm.toggleTransactionSettled(transaction.id, it) },
                                        onPartialPayment = { amount -> vm.addPartialPayment(transaction.id, amount) },
                                        onTransfer = { showingTransferTransaction = transaction },
                                        onViewTransferHistory = { showingTransferHistoryForTxn = txnId },
                                        selectMode = selectMode,
                                        isSelected = txnId in selectedTransactionIds,
                                        onToggleSelect = {
                                            selectedTransactionIds = if (txnId in selectedTransactionIds) {
                                                selectedTransactionIds - txnId
                                            } else {
                                                selectedTransactionIds + txnId
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                }

                // Bulk transfer bottom bar — shown when in select mode with items selected
                if (selectMode && selectedTransactionIds.isNotEmpty()) {
                    val selectedCount = selectedTransactions.distinctBy { it.groupKey() }.size
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(padding)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f)
                                )
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                                    RoundedCornerShape(16.dp)
                                )
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$selectedCount selected",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        selectMode = false
                                        selectedTransactionIds = emptySet()
                                    }
                                ) {
                                    Text("Clear")
                                }
                                Button(
                                    onClick = {
                                        val uniqueGroups = selectedTransactions.distinctBy { t ->
                                            when {
                                                t.splitGroupId.isNotBlank() -> "split:${t.splitGroupId}"
                                                t.emiGroupId.isNotBlank() -> "emi:${t.emiGroupId}"
                                                else -> "txn:${t.id}"
                                            }
                                        }
                                        showingBulkTransfer = uniqueGroups
                                    }
                                ) {
                                    Text("Transfer ($selectedCount)")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddTransaction) {
        TransactionEditorDialog(
            customer = customer,
            selectedAccountIds = selectedAccountIds,
            transaction = null,
            onDismiss = { showAddTransaction = false },
            onSave = { transactionName, accountId, accountName, accountKind, amount, transactionDate, personName, _ ->
                vm.addTransaction(
                    customerId = customer.id,
                    transactionName = transactionName,
                    customerName = customer.name,
                    accountId = accountId,
                    accountName = accountName,
                    accountKind = accountKind,
                    amount = amount,
                    transactionDate = transactionDate,
                    personName = personName
                )
                showAddTransaction = false
            },
            onSaveSplit = { transactionName, transactionDate, _, splits ->
                vm.addSplitTransactions(
                    customerId = customer.id,
                    customerName = customer.name,
                    transactionName = transactionName,
                    transactionDate = transactionDate,
                    splits = splits
                )
                showAddTransaction = false
            },
            onSaveEmi = { transactionName, accountId, accountName, months, totalAmount, transactionDate, firstMonthOverride, dateOverrides ->
                vm.addEmiTransactions(
                    customerId = customer.id,
                    transactionName = transactionName,
                    customerName = customer.name,
                    accountId = accountId,
                    accountName = accountName,
                    totalAmount = totalAmount,
                    transactionDate = transactionDate,
                    months = months,
                    firstMonthOverride = firstMonthOverride,
                    dateOverrides = dateOverrides
                )
                showAddTransaction = false
            }
        )
    }

    transactionToEdit?.let { transaction ->
        TransactionEditorDialog(
            customer = customer,
            selectedAccountIds = selectedAccountIds,
            transaction = transaction,
            onDismiss = { transactionToEdit = null },
            onSave = { transactionName, accountId, accountName, accountKind, amount, transactionDate, personName, dueDate ->
                vm.updateTransaction(
                    transactionId = transaction.id,
                    transactionName = transactionName,
                    accountId = accountId,
                    accountName = accountName,
                    accountKind = accountKind,
                    amount = amount,
                    transactionDate = transactionDate,
                    personName = personName,
                    dueDate = if (transaction.isEmi) dueDate else ""
                )
                transactionToEdit = null
            },
            onSaveSplit = if (transaction.isEmi && !transaction.isSplit && !transaction.isSettled && transaction.partialPaidAmount == 0.0) { transactionName, transactionDate, dueDate, splits ->
                vm.convertEmiInstallmentToSplit(
                    originalTransactionId = transaction.id,
                    customerId = customer.id,
                    customerName = customer.name,
                    transactionName = transactionName,
                    transactionDate = transactionDate,
                    dueDate = dueDate,
                    emiGroupId = transaction.emiGroupId,
                    emiIndex = transaction.emiIndex,
                    emiTotal = transaction.emiTotal,
                    splits = splits
                )
                transactionToEdit = null
            } else null
        )
    }

    // Delete confirmation — lives at screen level so it survives LazyColumn recomposition
    transactionToDelete?.let { txn ->
        AlertDialog(
            onDismissRequest = { transactionToDelete = null },
            title = { Text("Delete transaction?") },
            text = {
                Text(
                    "\"${txn.name}\" (${formatMoney(txn.amount)}) will be permanently deleted. This cannot be undone.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteTransaction(txn.id)
                    transactionToDelete = null
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { transactionToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // ── Single transfer dialog ──────────────────────────────────────────────
    showingTransferTransaction?.let { transaction ->
        CustomerPickerDialog(
            transactions = listOf(transaction),
            currentCustomerName = customer.name,
            customers = customers.filter { it.id != customer.id },
            onTransfer = { newCustomerId, newCustomerName ->
                vm.transferTransaction(
                    transaction = transaction,
                    newCustomerId = newCustomerId,
                    newCustomerName = newCustomerName
                )
                showingTransferTransaction = null
            },
            onDismiss = { showingTransferTransaction = null }
        )
    }

    // ── Bulk transfer dialog ──────────────────────────────────────────────────
    showingBulkTransfer?.let { transactions ->
        // Deduplicate by group key: siblings in the same split/EMI group count as one logical transfer
        val uniqueGroups = transactions.distinctBy { it.groupKey() }
        CustomerPickerDialog(
            transactions = uniqueGroups,
            currentCustomerName = customer.name,
            customers = customers.filter { it.id != customer.id },
            onTransfer = { newCustomerId, newCustomerName ->
                uniqueGroups.forEach { txn ->
                    vm.transferTransaction(
                        transaction = txn,
                        newCustomerId = newCustomerId,
                        newCustomerName = newCustomerName
                    )
                }
                showingBulkTransfer = null
                selectMode = false
                selectedTransactionIds = emptySet()
            },
            onDismiss = { showingBulkTransfer = null }
        )
    }

    // ── Transfer events — shows snackbar only after Firestore write commits ──────
    LaunchedEffect(Unit) {
        vm.transferEvents.collect { event ->
            when (event) {
                is TransferEvent.Success -> {
                    val count = event.transactions.size
                    val message = if (count > 1) "Transferred $count to ${event.toCustomerName}"
                        else "Transferred to ${event.toCustomerName}"
                    val result = snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = "Undo",
                        duration = SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        confirmation.request(
                            "Undo transfer?",
                            "Move the transferred transactions back to ${event.fromCustomerName}.",
                            "Undo transfer"
                        ) {
                            // Deduplicate by group key — transferTransaction already discovers
                            // and moves all siblings internally, so iterating every transaction
                            // would create transient duplicates on the second+ siblings.
                            val seenKeys = mutableSetOf<String>()
                            event.transactions.forEach { txn ->
                                val key = when {
                                    txn.splitGroupId.isNotBlank() -> "s:${txn.splitGroupId}"
                                    txn.emiGroupId.isNotBlank() -> "e:${txn.emiGroupId}"
                                    else -> "t:${txn.id}"
                                }
                                if (seenKeys.add(key)) {
                                    vm.transferTransaction(
                                        transaction = txn.copy(customerId = event.toCustomerId),
                                        newCustomerId = event.fromCustomerId,
                                        newCustomerName = event.fromCustomerName
                                    )
                                }
                            }
                        }
                    }
                }
                is TransferEvent.Failure -> {
                    snackbarHostState.showSnackbar(
                        message = "Transfer failed: ${event.error}",
                        duration = SnackbarDuration.Short
                    )
                }
            }
        }
    }

    editingCustomerName?.let { oldName ->
        RenameCustomerDialog(
            oldName = oldName,
            onDismiss = { editingCustomerName = null },
            onSave = { vm.renameCustomer(customer.id, oldName, it) }
        )
    }

    if (showShareDialog) {
        ShareStatementDialog(
            customer = customer,
            onDismiss = { showShareDialog = false }
        )
    }

    balanceSharePreview?.let { preview ->
        ShareBalanceAsTextDialog(message = preview, onDismiss = { balanceSharePreview = null })
    }

    if (showPaidBreakdown) {
        val history by vm.allSettlementHistory.collectAsState()
        val historyLoading by vm.allSettlementHistoryLoading.collectAsState()
        PaidBreakdownDialog(
            customer = customer,
            history = history,
            historyLoading = historyLoading,
            onDismiss = { showPaidBreakdown = false }
        )
    }

    // ── Account-level payment dialog ──────────────────────────────────────────
    accountPayTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (accountPaySavingId == null) accountPayTarget = null },
            title = {
                Text(
                    text = "Pay — ${target.accountName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                val enteredAmount = accountPayAmount.toDoubleOrNull()
                val exceedsOutstanding = enteredAmount != null && enteredAmount > target.totalDue
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Outstanding: ${formatMoney(target.totalDue)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = warningColor()
                    )
                    Text(
                        text = "Enter an amount to pay. The payment will be applied to the oldest unsettled transactions first, settling each one fully before moving to the next.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = accountPayAmount,
                        onValueChange = { accountPayAmount = it },
                        label = { Text("Amount") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = accountPaySavingId == null,
                        isError = exceedsOutstanding,
                        supportingText = if (exceedsOutstanding) {
                            { Text("Cannot exceed outstanding ${formatMoney(target.totalDue)}") }
                        } else null
                    )
                }
            },
            confirmButton = {
                val enteredAmount = accountPayAmount.toDoubleOrNull()
                Button(
                    onClick = {
                        val amount = enteredAmount ?: return@Button
                        if (amount <= 0.0 || amount > target.totalDue) return@Button
                        confirmation.request(
                            "Record partial payment?",
                            "Apply ${formatMoney(amount)} to the oldest unpaid transactions for ${target.accountName}.",
                            "Record payment"
                        ) {
                            submitAccountPayment(target.accountId, amount) {
                                accountPayTarget = null
                            }
                        }
                    },
                    enabled = accountPaySavingId == null &&
                        enteredAmount != null &&
                        enteredAmount > 0.0 &&
                        enteredAmount <= target.totalDue
                ) {
                    Text(if (accountPaySavingId != null) "Saving…" else "Apply Payment")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { accountPayTarget = null },
                    enabled = accountPaySavingId == null
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    val historyList by vm.settlementHistory.collectAsState()
    val historyLoading by vm.settlementHistoryLoading.collectAsState()

    // ── Consolidated settlement history dialog ────────────────────────────────
    val allHistory by vm.allSettlementHistory.collectAsState()
    val allHistoryLoading by vm.allSettlementHistoryLoading.collectAsState()
    if (showAllHistory) {
        AllSettlementHistoryDialog(
            history = allHistory,
            loading = allHistoryLoading,
            onDismiss = { showAllHistory = false }
        )
    }

    // ── Transfer History dialog ─────────────────────────────────────────────
    // Collect StateFlows only when the dialog is visible to avoid full-screen recomposition.
    showingTransferHistoryForTxn?.let { txnId ->
        val transferHistoryList by vm.transferHistory.collectAsState()
        val transferHistoryLoading by vm.transferHistoryLoading.collectAsState()
        TransferHistoryDialog(
            history = transferHistoryList,
            loading = transferHistoryLoading,
            onDismiss = { showingTransferHistoryForTxn = null },
            onLoad = { vm.loadTransferHistory(txnId) }
        )
    }
}

@Composable
private fun TransferHistoryDialog(
    history: List<TransferHistoryEntry>,
    loading: Boolean,
    onDismiss: () -> Unit,
    onLoad: () -> Unit
) {
    LaunchedEffect(Unit) { onLoad() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Transfer History") },
        text = {
            if (loading) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Loading…", style = MaterialTheme.typography.bodyMedium)
                }
            } else if (history.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No transfer history for this transaction.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(history) { entry ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "Moved from ${entry.fromCustomerName} to ${entry.toCustomerName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (entry.timestamp > 0L) {
                                Text(
                                    text = java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", java.util.Locale.getDefault())
                                        .format(java.util.Date(entry.timestamp)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            if (entry.transactionIds.size > 1) {
                                Text(
                                    text = "${entry.transactionIds.size} transactions",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun RenameCustomerDialog(oldName: String, onDismiss: () -> Unit, onSave: suspend (String) -> Unit) {
    var name by rememberSaveable(oldName) { mutableStateOf(oldName) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Edit customer name") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; error = null },
                label = { Text("Customer name") },
                singleLine = true,
                enabled = !saving,
                isError = error != null,
                supportingText = error?.let { message -> { Text(message) } },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = !saving && name.isNotBlank() && name.trim().length <= 120 && name.trim() != oldName,
                onClick = {
                    saving = true
                    scope.launch {
                        try {
                            onSave(name.trim())
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            error = "Could not save the name. Check your connection and try again."
                        } finally {
                            saving = false
                        }
                    }
                }
            ) { Text(if (saving) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun initialsFor(name: String): String {
    val parts = name
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)

    return parts.joinToString(separator = "") { part ->
        part.first().uppercaseChar().toString()
    }.ifBlank { "RA" }
}

@Composable
private fun CustomerSectionHeader(
    title: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    AdaptiveHeaderRow(
        leading = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        },
        trailing = {
            TextButton(onClick = onAction) {
                Icon(Icons.Filled.Add, contentDescription = actionLabel)
                Spacer(modifier = Modifier.width(4.dp))
                Text(actionLabel)
            }
        }
    )
}

@Composable
private fun EmptyInlineState(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(14.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun DeletedCustomerCard(
    customer: CustomerSummary,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit
) {
    val confirmation = rememberOperationConfirmation()
    FlowCard(accentColor = dangerColor()) {
        Column {
            Text(
                text = customer.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${customer.transactions.countLogicalTransactions()} transaction(s) in recycle bin",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )

            ResponsiveTwoPane(
                first = { itemModifier ->
                    MetricPill(
                        label = "Used",
                        amountValue = customer.totalAmount,
                        color = dangerColor(),
                        modifier = itemModifier
                    )
                },
                second = { itemModifier ->
                    MetricPill(
                        label = "Balance",
                        amountValue = customer.balance,
                        color = warningColor(),
                        modifier = itemModifier
                    )
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            ResponsiveTwoPane(
                first = { itemModifier ->
                    OutlinedButton(
                        onClick = {
                            confirmation.request(
                                "Restore customer?",
                                "Move ${customer.name} and their ledger back to active customers.",
                                "Restore customer"
                            ) { onRestore() }
                        },
                        modifier = itemModifier
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = "Restore Customer")
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Restore")
                    }
                },
                second = { itemModifier ->
                    OutlinedButton(
                        onClick = {
                            confirmation.request(
                                "Permanently delete customer?",
                                "This permanently removes ${customer.name} and their ledger. You cannot undo this.",
                                "Delete forever",
                                destructive = true
                            ) { onDeleteForever() }
                        },
                        modifier = itemModifier
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete Forever")
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Delete Forever")
                    }
                }
            )
        }
    }
}

@Composable
fun TransactionRow(
    transaction: CustomerTransaction,
    runningBalance: Double = -1.0,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSettledChange: (Boolean) -> Unit,
    onPartialPayment: (String) -> Unit = {},
    onTransfer: () -> Unit = {},
    onViewTransferHistory: () -> Unit = {},
    selectMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val lineThrough = if (transaction.isSettled) TextDecoration.LineThrough else TextDecoration.None
    val contentAlpha = if (transaction.isSettled) 0.56f else 1f
    var showPartialPaymentDialog by remember { mutableStateOf(false) }
    var showSettleConfirm by remember { mutableStateOf<Boolean?>(null) } // null=hidden, true=marking paid, false=marking unpaid
    val remaining = (transaction.amount - transaction.partialPaidAmount).coerceAtLeast(0.0)
    val showRemainingAsPrimary = !transaction.isSettled &&
        transaction.partialPaidAmount > 0.0 &&
        remaining != transaction.amount

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .padding(vertical = 6.dp)
    ) {
        // Left accent bar
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accountAccent(transaction.accountKind).copy(alpha = if (transaction.isSettled) 0.3f else 0.7f))
        )
        Spacer(modifier = Modifier.width(10.dp))
        // Main content
        Column(modifier = Modifier.weight(1f)) {
            // Info left, amount + actions right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = transaction.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = lineThrough,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = transaction.accountName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                        modifier = Modifier.padding(top = 2.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (transaction.accountKind == AccountKind.PERSON && transaction.personName.isNotBlank()) {
                        Text(
                            text = "From: ${transaction.personName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = contentAlpha),
                            modifier = Modifier.padding(top = 1.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // Running balance
                if (runningBalance >= 0.0) {
                    Text(
                        text = "Bal. ${formatMoney(runningBalance)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (runningBalance > 0.0) warningColor()
                                else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp),
                        maxLines = 1
                    )
                }
            }

            // Right: amount + action icons
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatMoney(if (showRemainingAsPrimary) remaining else transaction.amount),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    textDecoration = lineThrough,
                    color = warningColor().copy(alpha = contentAlpha)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    if (selectMode) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onToggleSelect() },
                            modifier = Modifier.size(32.dp)
                        )
                    } else {
                        Checkbox(
                            checked = transaction.isSettled,
                            onCheckedChange = { newValue -> showSettleConfirm = newValue },
                            modifier = Modifier.size(32.dp)
                        )
                        IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Filled.Edit,
                                contentDescription = "Edit",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(onClick = {
                            onDelete()
                        }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Delete",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(onClick = onTransfer, modifier = Modifier.size(32.dp)) {
                            Box(modifier = Modifier.size(16.dp)) {
                                Text(
                                    "⇄",
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center)
                                )
                            }
                        }
                        IconButton(onClick = onViewTransferHistory, modifier = Modifier.size(32.dp)) {
                            Box(modifier = Modifier.size(16.dp)) {
                                Text(
                                    "📋",
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (transaction.partialPaidAmount > 0.0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Partial paid: ${formatMoney(transaction.partialPaidAmount)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = if (showRemainingAsPrimary) "Total: ${formatMoney(transaction.amount)}"
                           else "Remaining: ${formatMoney(remaining)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (showRemainingAsPrimary) MaterialTheme.colorScheme.onSurfaceVariant
                            else if (remaining > 0.0) warningColor()
                            else MaterialTheme.colorScheme.primary
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (transaction.isSettled) {
                    "Paid and cleared${transaction.settledDate.takeIf { it.isNotBlank() }?.let { " on $it" }.orEmpty()}"
                } else {
                    "Pending collection"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (transaction.isSettled) MaterialTheme.colorScheme.primary else warningColor()
            )
            if (!transaction.isSettled) {
                TextButton(
                    onClick = { showPartialPaymentDialog = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = "+ Partial Pay",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
    }

    if (showPartialPaymentDialog) {
        PartialPaymentDialog(
            transaction = transaction,
            onDismiss = { showPartialPaymentDialog = false },
            onSave = { amount ->
                onPartialPayment(amount)
                showPartialPaymentDialog = false
            }
        )
    }

    // Settle / Unsettle confirmation dialog
    showSettleConfirm?.let { markingAsPaid ->
        AlertDialog(
            onDismissRequest = { showSettleConfirm = null },
            title = {
                Text(if (markingAsPaid) "Mark as Paid?" else "Mark as Unpaid?")
            },
            text = {
                Text(
                    if (markingAsPaid)
                        "Mark \"${transaction.name}\" as fully paid and settled?"
                    else
                        "Mark \"${transaction.name}\" as unpaid? This will restore it to outstanding."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSettleConfirm = null
                    onSettledChange(markingAsPaid)
                }) {
                    Text(
                        if (markingAsPaid) "Yes, Mark Paid" else "Yes, Mark Unpaid",
                        color = if (markingAsPaid) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSettleConfirm = null }) {
                    Text("Cancel")
                }
            }
        )
    }

}

@Composable
private fun PartialPaymentDialog(
    transaction: CustomerTransaction,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val confirmation = rememberOperationConfirmation()
    var dueAmount by remember { mutableStateOf("") }
    val remaining = (transaction.amount - transaction.partialPaidAmount).coerceAtLeast(0.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Text(
                text = "Adjust Manual Paid Amount",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column {
                Text(
                    text = "Use this when you want to enter a manual paid adjustment outside the transaction checkbox list.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                OutlinedTextField(
                    value = dueAmount,
                    onValueChange = { dueAmount = it },
                    label = { Text("Manual Paid Amount") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    leadingIcon = { Text("₹") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val amount = dueAmount
                    confirmation.request(
                        "Record partial payment?",
                        "Record ${formatMoney(amount.toDouble())} against ${transaction.name}.",
                        "Record payment"
                    ) { onSave(amount) }
                },
                enabled = dueAmount.toDoubleOrNull() != null
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun SettlementHistoryDialog(
    title: String,
    history: List<SettlementHistoryEntry>,
    loading: Boolean,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Text(
                text = "Settlement History — $title",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            if (loading) {
                Text(
                    text = "Loading...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (history.isEmpty()) {
                Text(
                    text = "No settlement history recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    history.forEach { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when (entry.type) {
                                        "settled" -> MaterialTheme.colorScheme.primary
                                        "partial" -> MaterialTheme.colorScheme.secondary
                                        "unsettled" -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    text = entry.date,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = formatMoney(entry.amount),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (history.last() != entry) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                thickness = 0.5.dp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

/**
 * Customer-level consolidated settlement history dialog — shows every payment
 * event across all of this customer's transactions in a single list, sorted
 * newest-first.  Each row displays the transaction name, event type (Fully
 * Settled / Partial Payment / Marked Unpaid), date, and amount — mirroring
 * the web app's "Settlement History" modal.
 */
@Composable
private fun AllSettlementHistoryDialog(
    history: List<CustomerSettlementEntry>,
    loading: Boolean,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Restore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Settlement History",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            androidx.compose.material3.CircularProgressIndicator(
                                modifier = Modifier.size(32.dp),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Loading history…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                history.isEmpty() -> {
                    Text(
                        text = "No settlement history recorded yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        history.forEachIndexed { index, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                // Left column: transaction name + type label + date
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(
                                        text = entry.transactionName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = entry.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = when (entry.type) {
                                            "settled"   -> MaterialTheme.colorScheme.primary
                                            "partial"   -> MaterialTheme.colorScheme.secondary
                                            "unsettled" -> MaterialTheme.colorScheme.error
                                            else        -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                    Text(
                                        text = entry.date,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 1.dp)
                                    )
                                }
                                // Right column: amount
                                Text(
                                    text = formatMoney(entry.amount),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = when (entry.type) {
                                        "settled"   -> MaterialTheme.colorScheme.primary
                                        "partial"   -> MaterialTheme.colorScheme.secondary
                                        "unsettled" -> MaterialTheme.colorScheme.error
                                        else        -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                            if (index < history.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                    thickness = 0.5.dp
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun TransactionEditorDialog(
    customer: CustomerSummary,
    selectedAccountIds: Set<String>,
    transaction: CustomerTransaction?,
    onDismiss: () -> Unit,
    onSave: (
        transactionName: String,
        accountId: String,
        accountName: String,
        accountKind: AccountKind,
        amount: String,
        transactionDate: String,
        personName: String,
        dueDate: String
    ) -> Unit,
    onSaveSplit: ((
        transactionName: String,
        transactionDate: String,
        dueDate: String,
        splits: List<SplitEntry>
    ) -> Unit)? = null,
    onSaveEmi: ((
        transactionName: String,
        accountId: String,
        accountName: String,
        months: Int,
        totalAmount: Double,
        transactionDate: String,
        firstMonthOverride: Double?,
        dateOverrides: Map<Int, String>
    ) -> Unit)? = null,
    vm: MainViewModel = viewModel()
) {
    val availableKinds = remember(selectedAccountIds, transaction?.accountKind) {
        selectedAccountKinds(selectedAccountIds, transaction?.accountKind)
    }
    val defaultKind = remember(availableKinds) {
        when {
            availableKinds.contains(AccountKind.CREDIT_CARD) -> AccountKind.CREDIT_CARD
            availableKinds.isNotEmpty() -> availableKinds.first()
            else -> AccountKind.CREDIT_CARD
        }
    }

    // Load draft from ViewModel if it belongs to this customer and this is a new transaction
    val draft by vm.draftTransaction.collectAsState()
    val hasDraft = transaction == null && draft.customerId == customer.id && !draft.isEmpty

    // Frequently-used account IDs — pre-computed in ViewModel off main thread
    val accountUsage by vm.accountUsage.collectAsState()

    var transactionName by remember(transaction?.id) {
        mutableStateOf(if (hasDraft) draft.transactionName else transaction?.name.orEmpty())
    }
    var selectedKind by remember(transaction?.id, availableKinds) {
        mutableStateOf(
            if (hasDraft) AccountKind.values().firstOrNull { it.name == draft.selectedKindName } ?: defaultKind
            else transaction?.accountKind ?: defaultKind
        )
    }
    var selectedAccountId by remember(transaction?.id) {
        mutableStateOf(if (hasDraft) draft.selectedAccountId else transaction?.accountId.orEmpty())
    }
    var personName by remember(transaction?.id) {
        mutableStateOf(if (hasDraft) draft.personName else transaction?.personName.orEmpty())
    }
    var amountExpression by remember(transaction?.id) {
        mutableStateOf(
            if (hasDraft) draft.amountExpression
            else transaction?.amount?.takeIf { it > 0.0 }?.toString().orEmpty()
        )
    }
    var transactionDate by remember(transaction?.id) {
        mutableStateOf(
            if (hasDraft) draft.transactionDate
            else transaction?.transactionDate?.ifBlank { LocalDate.now().toString() }
                ?: LocalDate.now().toString()
        )
    }

    // Due date — only editable when editing an existing EMI installment
    var dueDate by remember(transaction?.id) {
        mutableStateOf(transaction?.dueDate.orEmpty())
    }

    // EMI state — only for new credit card transactions
    var emiEnabled by remember { mutableStateOf(if (hasDraft) draft.emiEnabled else false) }
    var emiMonths by remember { mutableStateOf(if (hasDraft) draft.emiMonths else "") }
    var emiFirstMonthOverride by remember { mutableStateOf(if (hasDraft) draft.emiFirstMonthOverride else "") }
    var emiManualDates by remember { mutableStateOf(if (hasDraft) draft.emiManualDates else false) }
    var emiDateOverrides by remember { mutableStateOf(if (hasDraft) draft.emiDateOverrides else mapOf<Int, String>()) }

    // Split state — only for new transactions
    var splitEnabled by remember { mutableStateOf(if (hasDraft) draft.splitEnabled else false) }
    var splitEntries by remember {
        mutableStateOf(if (hasDraft && draft.splitEntries.isNotEmpty()) draft.splitEntries else listOf(SplitEntry(), SplitEntry()))
    }

    // EMI-to-split conversion state — only when editing an existing EMI installment
    val isEditingEmi = transaction != null && transaction.isEmi
    var emiSplitEnabled by remember(transaction?.id) { mutableStateOf(false) }
    var emiSplitEntries by remember(transaction?.id) {
        mutableStateOf(
            listOf(
                SplitEntry(
                    accountKind = transaction?.accountKind ?: AccountKind.CREDIT_CARD,
                    accountId = transaction?.accountId.orEmpty(),
                    accountName = transaction?.accountName.orEmpty(),
                    personName = transaction?.personName.orEmpty(),
                    amount = transaction?.amount?.toString().orEmpty()
                ),
                SplitEntry()
            )
        )
    }

    // Persist draft to ViewModel on every state change (new transactions only)
    // Debounced to avoid Firestore writes on every keystroke
    if (transaction == null) {
        LaunchedEffect(
            transactionName, selectedKind, selectedAccountId, personName,
            amountExpression, transactionDate, splitEnabled, splitEntries,
            emiEnabled, emiMonths, emiFirstMonthOverride, emiManualDates, emiDateOverrides
        ) {
            delay(500)
            vm.saveDraftTransaction(
                DraftTransactionState(
                    customerId = customer.id,
                    transactionName = transactionName,
                    selectedKindName = selectedKind.name,
                    selectedAccountId = selectedAccountId,
                    personName = personName,
                    amountExpression = amountExpression,
                    transactionDate = transactionDate,
                    splitEnabled = splitEnabled,
                    splitEntries = splitEntries,
                    emiEnabled = emiEnabled,
                    emiMonths = emiMonths,
                    emiFirstMonthOverride = emiFirstMonthOverride,
                    emiManualDates = emiManualDates,
                    emiDateOverrides = emiDateOverrides
                )
            )
        }
    }

    val isNewCreditCard = transaction == null && selectedKind == AccountKind.CREDIT_CARD
    val amountEvaluation = remember(amountExpression) { evaluateAmountExpression(amountExpression) }
    val calculatedAmount = amountEvaluation.value
    val emiMonthsInt = emiMonths.toIntOrNull()?.takeIf { it in 2..120 }
    val baseEmi = if (calculatedAmount != null && emiMonthsInt != null) calculatedAmount / emiMonthsInt else null
    val firstOverride = emiFirstMonthOverride.toDoubleOrNull()
        ?.takeIf { it > 0.0 }

    val accountOptions = remember(selectedKind, selectedAccountIds, transaction?.accountId, customer.snapshotVersion) {
        selectedAccountOptions(
            accountKind = selectedKind,
            selectedAccountIds = selectedAccountIds,
            pinnedAccountId = transaction?.accountId,
            transactions = customer.transactions
        )
    }
    val selectedAccount = accountOptions.firstOrNull { it.id == selectedAccountId }
        ?: accountOptions.firstOrNull()

    LaunchedEffect(availableKinds) {
        if (selectedKind !in availableKinds && availableKinds.isNotEmpty()) selectedKind = defaultKind
    }
    LaunchedEffect(selectedKind, accountOptions) {
        if (accountOptions.isNotEmpty() && selectedAccountId !in accountOptions.map { it.id }) {
            selectedAccountId = accountOptions.first().id
        }
        if (selectedKind != AccountKind.CREDIT_CARD) emiEnabled = false
    }

    val confirmation = rememberOperationConfirmation()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Text(
                text = if (transaction == null) "Add Transaction" else "Edit Transaction",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = customer.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 12.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                OutlinedTextField(
                    value = transactionName,
                    onValueChange = { transactionName = it },
                    label = { Text("Transaction Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                )

                var showDatePicker by remember { mutableStateOf(false) }

                OutlinedTextField(
                    value = formatDisplayDate(transactionDate),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Transaction Date") },
                    placeholder = { Text("dd/mm/yyyy") },
                    trailingIcon = {
                        androidx.compose.material3.IconButton(onClick = { showDatePicker = true }) {
                            Icon(
                                imageVector = androidx.compose.material.icons.Icons.Default.DateRange,
                                contentDescription = "Pick date"
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clickable { showDatePicker = true }
                )

                if (showDatePicker) {
                    DatePickerDialog(
                        initialDateIso = transactionDate,
                        onDateSelected = { iso ->
                            transactionDate = iso
                            showDatePicker = false
                        },
                        onDismiss = { showDatePicker = false }
                    )
                }

                // ── Split toggle (new transactions only) ──────────────────
                if (transaction == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Split across accounts",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Divide total across multiple accounts/persons",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = splitEnabled,
                            onCheckedChange = { splitEnabled = it; emiEnabled = false },
                            colors = radafiqSwitchColors()
                        )
                    }
                }

                if (splitEnabled && transaction == null) {
                    // Split rows
                    splitEntries.forEachIndexed { index, entry ->
                        SplitEntryRow(
                            index = index,
                            entry = entry,
                            selectedAccountIds = selectedAccountIds,
                            transactions = customer.transactions,
                            accountUsage = accountUsage,
                            onEntryChange = { updated ->
                                splitEntries = splitEntries.toMutableList().also { it[index] = updated }
                            },
                            onRemove = if (splitEntries.size > 2) ({
                                splitEntries = splitEntries.toMutableList().also { it.removeAt(index) }
                            }) else null
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    // Split total — just show the sum, no over-allocation warning
                    // (in split mode the entries define the total; there's no pre-set budget)
                    val splitTotal = splitEntries.sumOf { it.amount.toDoubleOrNull() ?: 0.0 }
                    if (splitTotal > 0.0) {
                        Text(
                            text = "Split Total: ${formatMoney(splitTotal)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    TextButton(
                        onClick = {
                            splitEntries = splitEntries + SplitEntry()
                        },
                        modifier = Modifier.padding(bottom = 8.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add another account")
                    }
                } else if (!splitEnabled) {
                    if (availableKinds.isEmpty() || (selectedKind != AccountKind.PERSON && selectedAccount == null)) {
                        Text(
                            text = "No accounts are enabled in Settings. Select at least one bank or credit card there to add transactions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    } else {
                        AccountKindDropdown(
                            options = availableKinds,
                            selectedKind = selectedKind,
                            onKindSelected = { selectedKind = it },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                        )

                        if (selectedKind == AccountKind.PERSON) {
                            OutlinedTextField(
                                value = personName,
                                onValueChange = { personName = it },
                                label = { Text("Person Name") },
                                placeholder = { Text("Who gave you the money?") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                            )
                        } else {
                            val account = selectedAccount
                            if (account != null) {
                                AccountOptionDropdown(
                                    label = if (selectedKind == AccountKind.BANK_ACCOUNT) "Bank Account" else "Credit Card",
                                    selectedOption = account,
                                    options = accountOptions,
                                    onOptionSelected = { selectedAccountId = it.id },
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                    accountUsage = accountUsage
                                )
                            }
                        }
                    }
                }

                // ── EMI installment split toggle ──────────────────────────────
                // Only shown when editing an existing EMI transaction
                if (isEditingEmi && onSaveSplit != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Split this installment",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Distribute EMI ${transaction.emiIndex + 1}/${transaction.emiTotal} across multiple accounts or persons",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = emiSplitEnabled,
                            onCheckedChange = { emiSplitEnabled = it },
                            colors = radafiqSwitchColors()
                        )
                    }

                    if (emiSplitEnabled) {
                        Spacer(modifier = Modifier.height(8.dp))
                        emiSplitEntries.forEachIndexed { index, entry ->
                            SplitEntryRow(
                                index = index,
                                entry = entry,
                                selectedAccountIds = selectedAccountIds,
                                transactions = customer.transactions,
                                accountUsage = accountUsage,
                                onEntryChange = { updated ->
                                    emiSplitEntries = emiSplitEntries.toMutableList().also { it[index] = updated }
                                },
                                onRemove = if (emiSplitEntries.size > 1) ({
                                    emiSplitEntries = emiSplitEntries.toMutableList().also { it.removeAt(index) }
                                }) else null
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        val emiSplitTotal = emiSplitEntries.sumOf { it.amount.toDoubleOrNull() ?: 0.0 }
                        val emiOriginal = transaction.amount
                        Text(
                            text = "Split Total: ${formatMoney(emiSplitTotal)} / ${formatMoney(emiOriginal)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (kotlin.math.abs(emiSplitTotal - emiOriginal) < 0.01)
                                MaterialTheme.colorScheme.primary else warningColor(),
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        TextButton(
                            onClick = { emiSplitEntries = emiSplitEntries + SplitEntry() },
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add another account")
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(24.dp)
                        )
                        .padding(horizontal = 18.dp, vertical = 20.dp)
                ) {
                    val splitTotal = if (splitEnabled && transaction == null)
                        splitEntries.sumOf { it.amount.toDoubleOrNull() ?: 0.0 }
                    else null

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (splitEnabled && transaction == null) "Split Total" else "Amount",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (splitTotal != null) formatMoney(splitTotal)
                                   else if (amountExpression.isBlank()) "₹0" else "₹$amountExpression",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                        if (splitTotal != null) {
                            Text(
                                text = "${splitEntries.count { (it.amount.toDoubleOrNull() ?: 0.0) > 0.0 }} of ${splitEntries.size} entries filled",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }

                if (!splitEnabled || transaction != null) {
                    val amountError = amountEvaluation.error
                    Text(
                        text = when {
                            amountError != null -> amountError
                            calculatedAmount != null -> "= ${formatMoney(calculatedAmount)}"
                            else -> "Enter an amount or arithmetic expression"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (amountError != null) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 8.dp, bottom = 8.dp)
                            .semantics { if (amountError != null) liveRegion = LiveRegionMode.Polite }
                    )

                    CalculatorPad(
                        expression = amountExpression,
                        onExpressionChange = { amountExpression = it },
                        calculatedAmount = calculatedAmount
                    )
                }

                // ── EMI section (credit card + new transaction only) ──
                if (isNewCreditCard && onSaveEmi != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Split into EMIs",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Credit card only",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = emiEnabled, onCheckedChange = { emiEnabled = it }, colors = radafiqSwitchColors())
                    }

                    if (emiEnabled) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = emiMonths,
                            onValueChange = {
                                emiMonths = it.filter { c -> c.isDigit() }
                                emiDateOverrides = mapOf() // reset overrides when months change
                            },
                            label = { Text("Number of Months") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (baseEmi != null) {
                            Text(
                                text = "Each EMI: ${formatMoney(baseEmi)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = emiFirstMonthOverride,
                                onValueChange = { emiFirstMonthOverride = it },
                                label = { Text("First Month Amount (optional)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                placeholder = { Text(formatMoney(baseEmi)) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (firstOverride != null && emiMonthsInt != null) {
                                val totalBilled = firstOverride + baseEmi * (emiMonthsInt - 1)
                                Text(
                                    text = "Month 1: ${formatMoney(firstOverride)} • Months 2–$emiMonthsInt: ${formatMoney(baseEmi)} each • Total billed: ${formatMoney(totalBilled)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Auto vs Manual date toggle
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "Set dates manually",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (emiManualDates) "Pick each EMI date" else "Auto: same date every month",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = emiManualDates,
                                    colors = radafiqSwitchColors(),
                                    onCheckedChange = {
                                        emiManualDates = it
                                        emiDateOverrides = mapOf()
                                    }
                                )
                            }

                            // Per-EMI date pickers when manual
                            if (emiManualDates && emiMonthsInt != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                val baseDate = runCatching {
                                    java.time.LocalDate.parse(transactionDate)
                                }.getOrDefault(java.time.LocalDate.now())

                                var showEmiDatePickerIndex by remember { mutableStateOf<Int?>(null) }

                                repeat(emiMonthsInt) { i ->
                                    val autoDate = baseDate.plusMonths(i + 1L).toString()
                                    val displayDate = emiDateOverrides[i] ?: autoDate
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "EMI ${i + 1}/$emiMonthsInt",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.width(72.dp)
                                        )
                                        OutlinedTextField(
                                            value = formatDisplayDate(displayDate),
                                            onValueChange = {},
                                            readOnly = true,
                                            singleLine = true,
                                            trailingIcon = {
                                                androidx.compose.material3.IconButton(
                                                    onClick = { showEmiDatePickerIndex = i }
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.DateRange,
                                                        contentDescription = "Pick date"
                                                    )
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { showEmiDatePickerIndex = i }
                                        )
                                    }

                                    if (showEmiDatePickerIndex == i) {
                                        DatePickerDialog(
                                            initialDateIso = displayDate,
                                            onDateSelected = { iso ->
                                                emiDateOverrides = emiDateOverrides + (i to iso)
                                                showEmiDatePickerIndex = null
                                            },
                                            onDismiss = { showEmiDatePickerIndex = null }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val convertingInstallment = isEditingEmi && emiSplitEnabled && onSaveSplit != null
                    val isEditing = transaction != null
                    val title = when {
                        convertingInstallment -> "Split installment?"
                        isEditing -> "Save transaction changes?"
                        emiEnabled -> "Create installment plan?"
                        splitEnabled -> "Add split transaction?"
                        else -> "Add transaction?"
                    }
                    val message = when {
                        convertingInstallment -> "This replaces the selected installment with split entries in ${customer.name}’s ledger."
                        emiEnabled && emiMonthsInt != null -> "This adds ${emiMonthsInt} installments for ${transactionName.trim()} to ${customer.name}’s ledger."
                        else -> "This updates the ledger for ${customer.name} with ${transactionName.trim()}."
                    }
                    val action = when {
                        convertingInstallment -> "Split installment"
                        isEditing -> "Save changes"
                        emiEnabled -> "Create plan"
                        else -> "Add transaction"
                    }
                    confirmation.request(title, message, action) saveTransaction@{
                        // EMI installment being converted to split
                        if (isEditingEmi && emiSplitEnabled && onSaveSplit != null) {
                            onSaveSplit.invoke(transactionName, transactionDate, dueDate, emiSplitEntries)
                            onDismiss()
                            return@saveTransaction
                        }
                        if (splitEnabled && transaction == null) {
                            // Save as split transactions — amount comes from split entries
                            onSaveSplit?.invoke(transactionName, transactionDate, "", splitEntries)
                            vm.clearDraftTransaction()
                            onDismiss()
                            return@saveTransaction
                        }
                        val amount = calculatedAmount ?: return@saveTransaction
                        val isPerson = selectedKind == AccountKind.PERSON
                        val activeAccount = if (isPerson) null else (selectedAccount ?: return@saveTransaction)
                        val resolvedAccountId   = if (isPerson) "person_${personName.trim().lowercase().replace(" ", "_")}" else activeAccount!!.id
                        val resolvedAccountName = if (isPerson) personName.trim() else activeAccount!!.name

                        if (emiEnabled && emiMonthsInt != null && onSaveEmi != null) {
                            onSaveEmi(
                                transactionName,
                                resolvedAccountId,
                                resolvedAccountName,
                                emiMonthsInt,
                                amount,
                                transactionDate,
                                firstOverride,
                                if (emiManualDates) emiDateOverrides else mapOf()
                            )
                        } else {
                            onSave(
                                transactionName,
                                resolvedAccountId,
                                resolvedAccountName,
                                selectedKind,
                                amount.toString(),
                                transactionDate,
                                if (isPerson) personName.trim() else "",
                                if (isEditingEmi) dueDate else ""
                            )
                        }
                        vm.clearDraftTransaction()
                        onDismiss()
                    }
                },
                enabled = transactionName.isNotBlank() &&
                    transactionDate.isNotBlank() &&
                    (isEditingEmi && emiSplitEnabled && onSaveSplit != null &&
                        validSplitEntries(emiSplitEntries, minimum = 2) &&
                        kotlin.math.abs(emiSplitEntries.sumOf { it.amount.toDoubleOrNull() ?: 0.0 } - transaction.amount) < 0.005 ||
                     splitEnabled && transaction == null && onSaveSplit != null &&
                        validSplitEntries(splitEntries, minimum = 2) ||
                     !splitEnabled && !(isEditingEmi && emiSplitEnabled) &&
                        calculatedAmount != null && calculatedAmount >= 0.01 &&
                        calculatedAmount >= (transaction?.partialPaidAmount ?: 0.0) &&
                        (selectedKind == AccountKind.PERSON && personName.isNotBlank() ||
                         selectedKind != AccountKind.PERSON && selectedAccount != null)) &&
                    (!emiEnabled || emiMonthsInt != null)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = {
                vm.clearDraftTransaction()
                onDismiss()
            }) { Text("Cancel") }
        }
    )
}

private fun selectedAccountKinds(
    selectedAccountIds: Set<String>,
    pinnedKind: AccountKind?
): List<AccountKind> {
    val selectedKinds = IndianAccountCatalog.availableKinds(selectedAccountIds).toMutableList()
    if (pinnedKind != null && pinnedKind !in selectedKinds) {
        selectedKinds.add(pinnedKind)
    }
    // PERSON is always available — no catalog entry needed
    if (AccountKind.PERSON !in selectedKinds) selectedKinds.add(AccountKind.PERSON)
    return AccountKind.values().filter { it in selectedKinds }
}

private fun selectedAccountOptions(
    accountKind: AccountKind,
    selectedAccountIds: Set<String>,
    pinnedAccountId: String? = null,
    transactions: List<CustomerTransaction>? = null
): List<AccountOption> {
    val options = IndianAccountCatalog.optionsFor(accountKind, selectedAccountIds).toMutableList()
    val pinnedOption = pinnedAccountId?.let(IndianAccountCatalog::optionById)

    if (
        pinnedOption != null &&
        pinnedOption.accountKind == accountKind &&
        options.none { it.id == pinnedOption.id }
    ) {
        options.add(pinnedOption)
    }

    if (transactions != null) {
        val freq = transactions
            .filter { it.accountKind == accountKind }
            .groupingBy { it.accountId }
            .eachCount()
        options.sortByDescending { freq[it.id] ?: 0 }
    }

    return options
}

@Composable
private fun CalculatorPad(
    expression: String,
    onExpressionChange: (String) -> Unit,
    calculatedAmount: Double?
) {
    val buttonBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val buttonBorder = MaterialTheme.colorScheme.outlineVariant

    val rows = listOf(
        listOf("7", "8", "9", "/"),
        listOf("4", "5", "6", "*"),
        listOf("1", "2", "3", "-"),
        listOf("0", ".", "=", "+"),
        listOf("CLR", "DEL", "(", ")")
    )

    rows.forEach { row ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            row.forEach { label ->
                Button(
                    onClick = {
                        when (label) {
                            "CLR" -> onExpressionChange("")
                            "DEL" -> onExpressionChange(expression.dropLast(1))
                            "=" -> {
                                if (calculatedAmount != null) {
                                    onExpressionChange(trimAmount(calculatedAmount))
                                }
                            }
                            else -> onExpressionChange(expression + label)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                            containerColor = buttonBg,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = BorderStroke(
                            width = 1.dp,
                            color = buttonBorder
                        ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 2.dp)
                ) {
                    Text(label)
                }
            }
        }
    }
}

@Composable
private fun TransactionFilterChips(
    selectedFilter: TransactionTypeFilter,
    onFilterSelected: (TransactionTypeFilter) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                .clickable { expanded = true }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = selectedFilter.label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selectedFilter == TransactionTypeFilter.ALL)
                    MaterialTheme.colorScheme.onSurfaceVariant
                else
                    MaterialTheme.colorScheme.primary
            )
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = "Filter",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            TransactionTypeFilter.values().forEach { filter ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = filter.label,
                            color = if (filter == selectedFilter)
                                MaterialTheme.colorScheme.primary
                            else
                                MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        onFilterSelected(filter)
                        expanded = false
                    }
                )
            }
        }
    }
}

// ── Split transaction grouping ────────────────────────────────────────────────

@Composable
private fun DateSeparatorChip(date: String, today: java.time.LocalDate) {
    val label = remember(date, today) {
        runCatching {
            val d = java.time.LocalDate.parse(date)
            val formatted = d.format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yy"))
            when (d) {
                today -> "$formatted • Today"
                today.minusDays(1) -> "$formatted • Yesterday"
                else -> formatted
            }
        }.getOrDefault(date)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.20f),
            thickness = 1.dp
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        androidx.compose.material3.HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.20f),
            thickness = 1.dp
        )
    }
}

data class TransactionGroup(
    val key: String,                          // splitGroupId or transaction.id
    val name: String,
    val transactionDate: String,
    val splits: List<CustomerTransaction>
)

private fun buildGroupedTransactions(
    transactions: List<CustomerTransaction>,
    filter: ((CustomerTransaction) -> Boolean)? = null
): List<TransactionGroup> {
    val result = mutableListOf<TransactionGroup>()
    val splitMap = linkedMapOf<String, MutableList<CustomerTransaction>>()

    transactions.forEach { t ->
        if (t.splitGroupId.isNotBlank()) {
            splitMap.getOrPut(t.splitGroupId) { mutableListOf() }.add(t)
        } else {
            result.add(TransactionGroup(key = t.id, name = t.name, transactionDate = t.transactionDate, splits = listOf(t)))
        }
    }

    splitMap.forEach { (groupId, splits) ->
        val first = splits.first()
        // Use the earliest date among splits so the group date is stable regardless of insertion order
        val groupDate = splits.minOf { it.transactionDate }
        result.add(TransactionGroup(key = groupId, name = first.name, transactionDate = groupDate, splits = splits))
    }

    val grouped = result.sortedWith(
        compareByDescending<TransactionGroup> { it.transactionDate }
            .thenByDescending { it.splits.sumOf { s -> s.amount } }
    )

    // Apply filter: for split groups, keep the group if ANY split matches; for singles, apply directly
    return if (filter == null) grouped
    else grouped.filter { group ->
        group.splits.any { filter(it) }
    }
}

@Composable
private fun SplitTransactionRow(
    group: TransactionGroup,
    runningBalance: Double = -1.0,
    onDeleteAll: () -> Unit,
    onSettledChangeAll: (Boolean) -> Unit,
    onSettledChange: (transactionId: String, settled: Boolean) -> Unit = { _, _ -> },
    onPartialPayment: (transactionId: String, amount: String) -> Unit = { _, _ -> },
    onEditSplit: ((CustomerTransaction) -> Unit)? = null,
    onTransfer: () -> Unit = {},
    onViewTransferHistory: () -> Unit = {},
    selectMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    var expanded by remember { mutableStateOf(false) }
    var showDetailDialog by remember { mutableStateOf(false) }
    val total = group.splits.sumOf { it.amount }
    val totalDue = group.splits.sumOf { split ->
        if (split.isSettled) 0.0 else (split.amount - split.partialPaidAmount).coerceAtLeast(0.0)
    }
    val allSettled = group.splits.all { it.isSettled }
    val showDueAsPrimary = !allSettled && totalDue > 0.0 && totalDue != total
    val lineThrough = if (allSettled) TextDecoration.LineThrough else TextDecoration.None
    val contentAlpha = if (allSettled) 0.56f else 1f
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showSettleConfirm by remember { mutableStateOf<Boolean?>(null) } // null=hidden, true=marking paid, false=marking unpaid

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        // Left accent bar
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth().bounceClick { showDetailDialog = true },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Split",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = lineThrough,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${group.splits.size} accounts • ${group.transactionDate}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                    modifier = Modifier.padding(top = 2.dp)
                )
                if (runningBalance >= 0.0) {
                    Text(
                        text = "Bal. ${formatMoney(runningBalance)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (runningBalance > 0.0) warningColor()
                                else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = formatMoney(if (showDueAsPrimary) totalDue else total),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        textDecoration = lineThrough,
                        color = warningColor().copy(alpha = contentAlpha)
                    )
                    if (showDueAsPrimary) {
                        Text(
                            text = "Total ${formatMoney(total)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 1.dp)
                        )
                    } else if (!allSettled) {
                        Text(
                            text = "Due ${formatMoney(totalDue)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = warningColor(),
                            modifier = Modifier.padding(top = 1.dp)
                        )
                    }
                }
                if (selectMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier.padding(start = 4.dp)
                    )
                } else {
                    Checkbox(
                        checked = allSettled,
                        onCheckedChange = { newValue -> showSettleConfirm = newValue },
                        modifier = Modifier.padding(start = 4.dp)
                    )
                    IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (expanded) "Collapse" else "Expand",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (onEditSplit != null) {
                        IconButton(onClick = { showDetailDialog = true }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Filled.Edit,
                                contentDescription = "Edit split",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(onClick = onTransfer, modifier = Modifier.size(32.dp)) {
                        Box(modifier = Modifier.size(18.dp)) {
                            Text(
                                "⇄",
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center)
                            )
                        }
                    }
                    IconButton(onClick = onViewTransferHistory, modifier = Modifier.size(32.dp)) {
                        Box(modifier = Modifier.size(18.dp)) {
                            Text(
                                "📋",
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center)
                            )
                        }
                    }
                    IconButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete all splits",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Expanded split breakdown
        if (expanded) {
            Spacer(modifier = Modifier.height(8.dp))
            group.splits.forEach { split ->
                val splitDue = if (split.isSettled) 0.0
                               else (split.amount - split.partialPaidAmount).coerceAtLeast(0.0)
                val showSplitDueAsPrimary = !split.isSettled &&
                    split.partialPaidAmount > 0.0 &&
                    splitDue != split.amount
                val accent = accountAccent(split.accountKind)
                val displayName = if (split.accountKind == AccountKind.PERSON && split.personName.isNotBlank())
                    split.personName else split.accountName
                var showPartialDialog by remember(split.id) { mutableStateOf(false) }
                var showSplitSettleConfirm by remember(split.id) { mutableStateOf<Boolean?>(null) }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(accent)
                            )
                            Column {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = split.accountKind.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = formatMoney(if (showSplitDueAsPrimary) splitDue else split.amount),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                            Text(
                                text = if (split.isSettled) "✓ Settled"
                                       else if (showSplitDueAsPrimary) "Total ${formatMoney(split.amount)}"
                                       else "Due ${formatMoney(splitDue)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (split.isSettled) MaterialTheme.colorScheme.primary
                                        else if (showSplitDueAsPrimary) MaterialTheme.colorScheme.onSurfaceVariant
                                        else warningColor()
                            )
                        }
                    }
                    // Per-entry action buttons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Mark Paid / Mark Unpaid
                        OutlinedButton(
                            onClick = { showSplitSettleConfirm = !split.isSettled },
                            modifier = Modifier.height(28.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (split.isSettled) MaterialTheme.colorScheme.primary else warningColor()
                            ),
                            border = BorderStroke(1.dp, if (split.isSettled) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else warningColor().copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = if (split.isSettled) "✓ Paid" else "Mark Paid",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        // Partial payment (only if not settled)
                        if (!split.isSettled) {
                            OutlinedButton(
                                onClick = { showPartialDialog = true },
                                modifier = Modifier.height(28.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.secondary
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                            ) {
                                Text("+ Partial", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        // Edit button (opens the transaction editor for this split entry)
                        if (onEditSplit != null) {
                            OutlinedButton(
                                onClick = { onEditSplit(split) },
                                modifier = Modifier.height(28.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.primary
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                            ) {
                                Text("Edit", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                // Per-split settle confirmation
                showSplitSettleConfirm?.let { markingAsPaid ->
                    AlertDialog(
                        onDismissRequest = { showSplitSettleConfirm = null },
                        title = { Text(if (markingAsPaid) "Mark as Paid?" else "Mark as Unpaid?") },
                        text = {
                            Text(
                                if (markingAsPaid)
                                    "Mark \"$displayName\" (${formatMoney(split.amount)}) as fully paid?"
                                else
                                    "Mark \"$displayName\" as unpaid? This will restore it to outstanding."
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                showSplitSettleConfirm = null
                                onSettledChange(split.id, markingAsPaid)
                            }) {
                                Text(
                                    if (markingAsPaid) "Yes, Mark Paid" else "Yes, Mark Unpaid",
                                    color = if (markingAsPaid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showSplitSettleConfirm = null }) { Text("Cancel") }
                        }
                    )
                }

                // Per-split partial payment dialog
                if (showPartialDialog) {
                    PartialPaymentDialog(
                        transaction = split,
                        onDismiss = { showPartialDialog = false },
                        onSave = { amount ->
                            onPartialPayment(split.id, amount)
                            showPartialDialog = false
                        }
                    )
                }
            }
        }
    }

    if (showDetailDialog) {
        SplitDetailDialog(
            group = group,
            onDismiss = { showDetailDialog = false },
            onEditSplit = onEditSplit,
            onSettledChange = onSettledChange,
            onPartialPayment = onPartialPayment
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete split transaction?") },
            text = { Text("This will delete all ${group.splits.size} split entries for \"${group.name}\". Cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { onDeleteAll(); showDeleteConfirm = false }) {
                    Text("Delete all", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    // Settle / Unsettle confirmation dialog for split group
    showSettleConfirm?.let { markingAsPaid ->
        AlertDialog(
            onDismissRequest = { showSettleConfirm = null },
            title = {
                Text(if (markingAsPaid) "Mark all as Paid?" else "Mark all as Unpaid?")
            },
            text = {
                Text(
                    if (markingAsPaid)
                        "Mark all ${group.splits.size} entries of \"${group.name}\" as fully paid and settled?"
                    else
                        "Mark all ${group.splits.size} entries of \"${group.name}\" as unpaid? This will restore them to outstanding."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSettleConfirm = null
                    onSettledChangeAll(markingAsPaid)
                }) {
                    Text(
                        if (markingAsPaid) "Yes, Mark Paid" else "Yes, Mark Unpaid",
                        color = if (markingAsPaid) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSettleConfirm = null }) {
                    Text("Cancel")
                }
            }
        )
    }
    }
}

@Composable
private fun SplitDetailDialog(
    group: TransactionGroup,
    onDismiss: () -> Unit,
    onEditSplit: ((CustomerTransaction) -> Unit)? = null,
    onSettledChange: (transactionId: String, settled: Boolean) -> Unit = { _, _ -> },
    onPartialPayment: (transactionId: String, amount: String) -> Unit = { _, _ -> }
) {
    val total = group.splits.sumOf { it.amount }
    val totalPaid = group.splits.sumOf { split ->
        if (split.isSettled) split.amount else split.partialPaidAmount
    }
    val totalDue = (total - totalPaid).coerceAtLeast(0.0)
    val allSettled = group.splits.all { it.isSettled }
    val settledCount = group.splits.count { it.isSettled }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Split",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = group.transactionDate,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Total due — prominent hero row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (allSettled) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                            else warningColor().copy(alpha = 0.08f)
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Total Due",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatMoney(totalDue),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (allSettled) MaterialTheme.colorScheme.primary else warningColor()
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Total Amount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatMoney(total),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Summary strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f))
                            .padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Paid", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatMoney(totalPaid), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Parts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${group.splits.size}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (allSettled) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                else warningColor().copy(alpha = 0.08f)
                            )
                            .padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Settled", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "$settledCount/${group.splits.size}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (allSettled) MaterialTheme.colorScheme.primary else warningColor()
                        )
                    }
                }

                // Per-split detail rows
                group.splits.forEach { split ->
                    val accent = accountAccent(split.accountKind)
                    val displayName = if (split.accountKind == AccountKind.PERSON && split.personName.isNotBlank())
                        split.personName else split.accountName
                    val splitDue = if (split.isSettled) 0.0
                                   else (split.amount - split.partialPaidAmount).coerceAtLeast(0.0)
                    var showSplitSettleConfirm by remember(split.id) { mutableStateOf<Boolean?>(null) }
                    var showPartialDialog by remember(split.id) { mutableStateOf(false) }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
                            .border(1.dp, accent.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(accent)
                                )
                                Column {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = split.accountKind.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accent
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = formatMoney(split.amount),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = accent
                                )
                                Text(
                                    text = if (split.isSettled) "Settled"
                                           else if (split.partialPaidAmount > 0.0) "Partial • Due ${formatMoney(splitDue)}"
                                           else "Due ${formatMoney(splitDue)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (split.isSettled) MaterialTheme.colorScheme.primary
                                            else warningColor()
                                )
                                if (onEditSplit != null) {
                                    TextButton(
                                        onClick = {
                                            onDismiss()
                                            onEditSplit(split)
                                        },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                                        modifier = Modifier.height(24.dp)
                                    ) {
                                        Text(
                                            "Edit",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                        if (split.partialPaidAmount > 0.0 && !split.isSettled) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Partial paid: ${formatMoney(split.partialPaidAmount)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = "Remaining: ${formatMoney(splitDue)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = warningColor()
                                )
                            }
                        }
                        // Per-entry action buttons
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showSplitSettleConfirm = !split.isSettled },
                                modifier = Modifier.height(30.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = if (split.isSettled) MaterialTheme.colorScheme.primary else warningColor()
                                ),
                                border = BorderStroke(1.dp, if (split.isSettled) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else warningColor().copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = if (split.isSettled) "✓ Paid" else "Mark Paid",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (!split.isSettled) {
                                OutlinedButton(
                                    onClick = { showPartialDialog = true },
                                    modifier = Modifier.height(30.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.secondary
                                    ),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                                ) {
                                    Text("+ Partial", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    // Per-split settle confirmation
                    showSplitSettleConfirm?.let { markingAsPaid ->
                        AlertDialog(
                            onDismissRequest = { showSplitSettleConfirm = null },
                            title = { Text(if (markingAsPaid) "Mark as Paid?" else "Mark as Unpaid?") },
                            text = {
                                Text(
                                    if (markingAsPaid)
                                        "Mark \"$displayName\" (${formatMoney(split.amount)}) as fully paid?"
                                    else
                                        "Mark \"$displayName\" as unpaid? This will restore it to outstanding."
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    showSplitSettleConfirm = null
                                    onSettledChange(split.id, markingAsPaid)
                                }) {
                                    Text(
                                        if (markingAsPaid) "Yes, Mark Paid" else "Yes, Mark Unpaid",
                                        color = if (markingAsPaid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showSplitSettleConfirm = null }) { Text("Cancel") }
                            }
                        )
                    }

                    if (showPartialDialog) {
                        PartialPaymentDialog(
                            transaction = split,
                            onDismiss = { showPartialDialog = false },
                            onSave = { amount ->
                                onPartialPayment(split.id, amount)
                                showPartialDialog = false
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun SplitEntryRow(
    index: Int,
    entry: SplitEntry,
    selectedAccountIds: Set<String>,
    transactions: List<CustomerTransaction> = emptyList(),
    accountUsage: Map<String, Int> = emptyMap(),
    onEntryChange: (SplitEntry) -> Unit,
    onRemove: (() -> Unit)?
) {
    val availableKinds = remember(selectedAccountIds) {
        selectedAccountKinds(selectedAccountIds, null)
    }
    val accountOptions = remember(entry.accountKind, entry.accountId, selectedAccountIds, transactions) {
        selectedAccountOptions(
            entry.accountKind, selectedAccountIds,
            pinnedAccountId = entry.accountId.ifBlank { null },
            transactions = transactions
        )
    }
    val selectedAccount = accountOptions.firstOrNull { it.id == entry.accountId }
        ?: accountOptions.firstOrNull()

    // Auto-sync the displayed account into entry state so accountId is never blank on save
    LaunchedEffect(selectedAccount?.id, entry.accountId) {
        if (entry.accountKind != AccountKind.PERSON &&
            selectedAccount != null &&
            entry.accountId != selectedAccount.id
        ) {
            onEntryChange(entry.copy(accountId = selectedAccount.id, accountName = selectedAccount.name))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Split ${index + 1}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            if (onRemove != null) {
                IconButton(onClick = onRemove, modifier = Modifier.size(24.dp)) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Remove",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        AccountKindDropdown(
            options = availableKinds,
            selectedKind = entry.accountKind,
            onKindSelected = { kind ->
                onEntryChange(entry.copy(accountKind = kind, accountId = "", accountName = "", personName = ""))
            },
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
        )

        if (entry.accountKind == AccountKind.PERSON) {
            OutlinedTextField(
                value = entry.personName,
                onValueChange = { onEntryChange(entry.copy(personName = it, accountName = it)) },
                label = { Text("Person Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
        } else {
            val acct = selectedAccount
            if (acct != null) {
                AccountOptionDropdown(
                    label = if (entry.accountKind == AccountKind.BANK_ACCOUNT) "Bank Account" else "Credit Card",
                    selectedOption = acct,
                    options = accountOptions,
                    onOptionSelected = { opt ->
                        onEntryChange(entry.copy(accountId = opt.id, accountName = opt.name))
                    },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    accountUsage = accountUsage
                )
            }
        }

        OutlinedTextField(
            value = entry.amount,
            onValueChange = { onEntryChange(entry.copy(amount = it)) },
            label = { Text("Amount") },
            leadingIcon = { Text("₹") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransactionTypeDropdown(
    selectedFilter: TransactionTypeFilter,
    onFilterSelected: (TransactionTypeFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedFilter.label,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Transaction Type") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(type = MenuAnchorType.PrimaryNotEditable, enabled = true)
                .fillMaxWidth()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            TransactionTypeFilter.values().forEach { filter ->
                DropdownMenuItem(
                    text = { Text(filter.label) },
                    onClick = {
                        expanded = false
                        onFilterSelected(filter)
                    }
                )
            }
        }
    }
}

private fun validSplitEntries(entries: List<SplitEntry>, minimum: Int): Boolean {
    val funded = entries.filter { it.amount.isNotBlank() }
    return funded.size >= minimum && funded.all { entry ->
        val amount = entry.amount.toDoubleOrNull()
        amount != null && amount.isFinite() && amount >= 0.01 &&
            if (entry.accountKind == AccountKind.PERSON) entry.personName.isNotBlank()
            else entry.accountId.isNotBlank() && entry.accountName.isNotBlank()
    }
}

internal fun trimAmount(value: Double): String {
    return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
}

private fun formatMonthYear(isoDate: String): String {
    return runCatching {
        java.time.LocalDate.parse(isoDate).format(java.time.format.DateTimeFormatter.ofPattern("MMM yyyy"))
    }.getOrDefault(isoDate)
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun DatePickerDialog(
    initialDateIso: String,
    onDateSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val initialMillis = remember(initialDateIso) {
        runCatching {
            java.time.LocalDate.parse(initialDateIso)
                .atStartOfDay(java.time.ZoneOffset.UTC)
                .toInstant().toEpochMilli()
        }.getOrDefault(System.currentTimeMillis())
    }
    val state = androidx.compose.material3.rememberDatePickerState(
        initialSelectedDateMillis = initialMillis
    )

    androidx.compose.material3.DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                val millis = state.selectedDateMillis
                if (millis != null) {
                    val iso = java.time.Instant.ofEpochMilli(millis)
                        .atZone(java.time.ZoneOffset.UTC)
                        .toLocalDate()
                        .toString()
                    onDateSelected(iso)
                } else onDismiss()
            }) { Text("OK") }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    ) {
        androidx.compose.material3.DatePicker(state = state)
    }
}

internal data class AmountEvaluation(val value: Double? = null, val error: String? = null)

internal fun evaluateAmountExpression(expression: String): AmountEvaluation {
    if ("++" in expression.filterNot(Char::isWhitespace)) {
        return AmountEvaluation(error = "Invalid amount. Use a single + between amounts.")
    }
    return AmountEvaluation(value = AmountExpressionParser(expression).parse())
}

private class AmountExpressionParser(
    private val source: String
) {
    private var index = 0

    fun parse(): Double? {
        return try {
            val value = parseExpression()
            skipSpaces()
            if (index == source.length && value.isFinite()) value else null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun parseExpression(): Double {
        var value = parseTerm()
        while (true) {
            skipSpaces()
            value = when {
                consume('+') -> value + parseTerm()
                consume('-') -> value - parseTerm()
                else -> return value
            }
        }
    }

    private fun parseTerm(): Double {
        var value = parseFactor()
        while (true) {
            skipSpaces()
            value = when {
                consume('*') -> value * parseFactor()
                consume('/') -> {
                    val divisor = parseFactor()
                    if (divisor == 0.0) throw IllegalArgumentException()
                    value / divisor
                }
                else -> return value
            }
        }
    }

    private fun parseFactor(): Double {
        skipSpaces()
        if (consume('+')) return parseFactor()
        if (consume('-')) return -parseFactor()

        if (consume('(')) {
            val value = parseExpression()
            if (!consume(')')) throw IllegalArgumentException()
            return value
        }

        return parseNumber()
    }

    private fun parseNumber(): Double {
        skipSpaces()
        val start = index
        while (index < source.length && (source[index].isDigit() || source[index] == '.')) {
            index++
        }
        if (start == index) throw IllegalArgumentException()
        return source.substring(start, index).toDoubleOrNull()
            ?: throw IllegalArgumentException()
    }

    private fun consume(char: Char): Boolean {
        skipSpaces()
        return if (index < source.length && source[index] == char) {
            index++
            true
        } else {
            false
        }
    }

    private fun skipSpaces() {
        while (index < source.length && source[index].isWhitespace()) {
            index++
        }
    }
}
@Composable
internal fun currentStatementStyle(): StatementStyle {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val resolver = LocalFontFamilyResolver.current
    fun resolveTypeface(textStyle: TextStyle): Typeface = resolver.resolve(
        fontFamily = textStyle.fontFamily,
        fontWeight = textStyle.fontWeight ?: FontWeight.Normal,
        fontStyle = textStyle.fontStyle ?: FontStyle.Normal,
        fontSynthesis = textStyle.fontSynthesis ?: FontSynthesis.All
    ).value as Typeface

    return StatementStyle(
        background = colors.background.toArgb(),
        surface = colors.surface.toArgb(),
        raisedSurface = colors.surfaceContainer.toArgb(),
        text = colors.onSurface.toArgb(),
        mutedText = colors.onSurfaceVariant.toArgb(),
        outline = colors.outlineVariant.toArgb(),
        primary = colors.primary.toArgb(),
        secondary = colors.secondary.toArgb(),
        warning = colors.tertiary.toArgb(),
        error = colors.error.toArgb(),
        body = resolveTypeface(typography.bodyMedium),
        emphasis = resolveTypeface(typography.titleMedium),
        headline = resolveTypeface(typography.headlineSmall)
    )
}

internal fun statementShareIntent(format: StatementFormat, pages: List<Uri>): Intent {
    require(pages.isNotEmpty())
    return Intent(if (pages.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = format.mimeType
        if (pages.size == 1) putExtra(Intent.EXTRA_STREAM, pages.first())
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(pages))
        clipData = ClipData("Radafiq statement", arrayOf(format.mimeType), ClipData.Item(pages.first())).apply {
            pages.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareStatementDialog(
    customer: CustomerSummary,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var exportingFormat by remember { mutableStateOf<StatementFormat?>(null) }
    var errorMessage by remember { mutableStateOf("") }
    var includeSettled by remember { mutableStateOf(true) }
    var includeEmiDetails by remember { mutableStateOf(true) }
    var includeSettlementHistory by remember { mutableStateOf(true) }
    var includeSavingsDetails by remember { mutableStateOf(true) }
    val profileRepository = remember { com.radafiq.data.profile.UserProfileRepository() }
    val profileState by profileRepository.state.collectAsState()
    val userName = profileState.profile?.displayName?.takeIf { it.isNotBlank() }
        ?: profileState.profile?.email?.takeIf { it.isNotBlank() }
        ?: "Radafiq User"
    val statementStyle = currentStatementStyle()

    // Start observing profile as soon as dialog opens
    LaunchedEffect(Unit) {
        profileRepository.observeCurrentUserProfile()
    }

    val format = exportingFormat
    LaunchedEffect(format) {
        if (format != null) {
            try {
                val generator = StatementGenerator(context, statementStyle)
                // Load settlement history
                val history = if (includeSettlementHistory) {
                    try {
                        val repo = com.radafiq.data.repository.FirebaseRepository()
                        val txnPairs = customer.transactions.map { it.id to it.name }
                        repo.getAllSettlementHistory(txnPairs)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                } else emptyList()
                val pages = generator.generateStatement(
                    customer, userName,
                    format = format,
                    includeSettled = includeSettled,
                    includeEmiDetails = includeEmiDetails,
                    includeSettlementHistory = includeSettlementHistory,
                    includeSavingsDetails = includeSavingsDetails,
                    settlementHistory = history,
                    savingsEntries = customer.savingsEntries
                ).getOrThrow()

                context.startActivity(
                    Intent.createChooser(statementShareIntent(format, pages), "Share Statement")
                )
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                exportingFormat = null
                errorMessage = "Failed to generate statement: ${e.localizedMessage ?: "Unknown error"}"
            }
        }
    }

    if (format != null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Generating Statement") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.padding(16.dp)
                    )
                    Text(
                        if (format == StatementFormat.PDF) "Creating PDF statement…" else "Creating HD statement images…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {}
        )
    } else if (errorMessage.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { errorMessage = "" },
            title = { Text("Error") },
            text = { Text(errorMessage) },
            confirmButton = {
                Button(onClick = { errorMessage = "" }) {
                    Text("OK")
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Share Statement") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "This statement can include private customer and financial details. Confirm before sharing it outside Radafiq.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FlowCard(
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Customer",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    customer.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Total Used",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    formatMoney(customer.totalAmount),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Balance",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    formatMoney(customer.balance),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (customer.balance > 0.0) warningColor()
                                            else MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                "${customer.transactions.filter { it.isVisibleInTransactions() }.countLogicalTransactions()} transaction(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Include settled transactions",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        if (includeSettled) "Full statement with all transactions"
                                        else "Only unsettled transactions",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = includeSettled,
                                    colors = radafiqSwitchColors(),
                                    onCheckedChange = { includeSettled = it }
                                )
                            }
                            // -- EMI details toggle --
                            if (customer.transactions.any { it.isEmi }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Include EMI details",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            if (includeEmiDetails) "EMI instalment schedule included"
                                            else "EMI schedule excluded",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = includeEmiDetails,
                                        colors = radafiqSwitchColors(),
                                        onCheckedChange = { includeEmiDetails = it }
                                    )
                                }
                            }
                            // -- Settlement history toggle --
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Include settlement history",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        if (includeSettlementHistory) "Past settlements included"
                                        else "Settlement history excluded",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = includeSettlementHistory,
                                    colors = radafiqSwitchColors(),
                                    onCheckedChange = { includeSettlementHistory = it }
                                )
                            }
                            // -- Savings details toggle --
                            val hasSavings = customer.savingsEntries.isNotEmpty()
                            if (hasSavings) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Include savings details",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            if (includeSavingsDetails) "Savings deposits & withdrawals included"
                                            else "Savings details excluded",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = includeSavingsDetails,
                                        colors = radafiqSwitchColors(),
                                        onCheckedChange = { includeSavingsDetails = it }
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Generated by",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    userName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
                    TextButton(onClick = { exportingFormat = StatementFormat.PDF }) {
                        Text("Share PDF")
                    }
                    Button(onClick = { exportingFormat = StatementFormat.PNG }) {
                        Text("Share as image")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun PaidBreakdownDialog(
    customer: CustomerSummary,
    history: List<com.radafiq.data.models.CustomerSettlementEntry>,
    historyLoading: Boolean,
    onDismiss: () -> Unit
) {
    val today = LocalDate.now()

    data class PaidEntry(
        val transactionName: String,
        val accountName: String,
        val accountKind: AccountKind,
        val paidAmount: Double,
        val totalAmount: Double,
        val isFullyPaid: Boolean,
        val date: String
    )

    val paidEntries = remember(customer.snapshotVersion, history, today) {
        val historyByTransaction = history.filter { it.type == "partial" && it.amount > 0.0 }
            .sortedByDescending { it.timestamp }.groupBy { it.base.transactionId }
        buildList {
            customer.transactions.filter { it.isVisibleInTransactions(today) }.forEach { transaction ->
                val partialPaid = transaction.partialPaidAmount.coerceIn(0.0, transaction.amount)
                var unallocatedPayment = partialPaid
                val partialEvents = historyByTransaction[transaction.id].orEmpty()
                for (event in partialEvents) {
                    val applied = minOf(unallocatedPayment, event.amount)
                    if (applied <= 0.005) break
                    add(PaidEntry(transaction.name, transaction.accountName, transaction.accountKind,
                        applied, transaction.amount, false, event.date.ifBlank { "Unknown date" }))
                    unallocatedPayment -= applied
                }
                if (unallocatedPayment > 0.005) {
                    val paymentDate = if (partialEvents.isEmpty()) transaction.lastPartialPaymentDate else ""
                    add(PaidEntry(transaction.name, transaction.accountName, transaction.accountKind,
                        unallocatedPayment, transaction.amount, false, paymentDate.ifBlank { "Unknown date" }))
                }
                val finalPayment = transaction.amount - partialPaid
                if (transaction.isSettled && finalPayment > 0.005) {
                    add(PaidEntry(transaction.name, transaction.accountName, transaction.accountKind,
                        finalPayment, transaction.amount, true, transaction.settledDate.ifBlank { "Unknown date" }))
                }
            }
        }.sortedByDescending { it.date }
    }

    val groupedByAccount = remember(paidEntries) {
        paidEntries.groupBy { it.accountName }
    }

    val totalPaidFromTxns = remember(paidEntries) {
        paidEntries.sumOf { it.paidAmount }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Column {
                Text(
                    text = "Payment Breakdown",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (customer.manualPaidAmount > 0.0) {
                    Text(
                        text = "Includes manual adjustment: ${formatMoney(customer.manualPaidAmount)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (historyLoading) {
                    androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (paidEntries.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Paid via transactions",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatMoney(totalPaidFromTxns),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                if (paidEntries.isEmpty() && customer.manualPaidAmount <= 0.0) {
                    Text(
                        text = "No payment records found.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                if (paidEntries.isNotEmpty()) {
                    val byDateOverall = paidEntries.groupBy { it.date }
                    Text(
                        text = "Daily Total",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        byDateOverall.toSortedMap(compareByDescending { it }).forEach { (date, dateEntries) ->
                            val dayTotal = dateEntries.sumOf { it.paidAmount }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = date,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatMoney(dayTotal),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                groupedByAccount.forEach { (accountName, entries) ->
                    val accent = accountAccent(entries.first().accountKind)
                    val groupedByDate = entries.groupBy { it.date }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = 0.07f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = accountName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )

                        groupedByDate.forEach { (date, dateEntries) ->
                            val dateTotal = dateEntries.sumOf { it.paidAmount }
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = date,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = formatMoney(dateTotal),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }

                                dateEntries.forEach { entry ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = entry.transactionName,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = formatMoney(entry.paidAmount),
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (entry.isFullyPaid) MaterialTheme.colorScheme.secondary
                                                        else MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = if (entry.isFullyPaid) "✓ Fully Paid"
                                                        else "Partial — Due ${formatMoney(entry.totalAmount - entry.paidAmount)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (entry.isFullyPaid) MaterialTheme.colorScheme.secondary
                                                        else warningColor()
                                            )
                                        }
                                    }
                                }
                            }
                            if (dateEntries != groupedByDate.entries.last().value) {
                                Spacer(modifier = Modifier.height(2.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

// -- Customer Picker Dialog -----------------------------------------------------
// Shows a searchable customer list and confirmation for transferring transaction(s).
@Composable
private fun CustomerPickerDialog(
    transactions: List<CustomerTransaction>?,
    currentCustomerName: String,
    customers: List<CustomerSummary>,
    onTransfer: (newCustomerId: String, newCustomerName: String) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedCustomer by remember { mutableStateOf<CustomerSummary?>(null) }
    var showConfirm by remember { mutableStateOf(false) }
    val isBulk = transactions != null && transactions.size > 1
    val count = transactions?.size ?: 1
    val firstTxn = transactions?.firstOrNull() ?: return
    val isSplitGroup = firstTxn.splitGroupId.isNotBlank()
    val isEmiPlan = firstTxn.emiGroupId.isNotBlank()

    val filtered = remember(customers, search) {
        if (search.isBlank()) customers
        else customers.filter { it.name.contains(search, ignoreCase = true) }
    }

    // Step 1: Select customer
    if (!showConfirm) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (isBulk) "Transfer $count Transactions" else "Transfer Transaction") },
            text = {
                Column {
                    if (isBulk) {
                        Text(
                            "Move $count transactions from $currentCustomerName to:",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text(
                            "Move \"${firstTxn.name}\" (${formatMoney(firstTxn.amount)}) from $currentCustomerName to:",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    SplitOrEmiWarnings(
                        isSplitGroup = isSplitGroup,
                        isEmiPlan = isEmiPlan,
                        isBulk = isBulk,
                        withWarningIcons = true
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search customers…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 250.dp)) {
                        if (filtered.isEmpty()) {
                            item {
                                Text(
                                    if (search.isNotBlank()) "No customers match your search"
                                    else "No other customers found",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 12.dp)
                                )
                            }
                        } else {
                            items(filtered) { c ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (selectedCustomer?.id == c.id)
                                                MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surface
                                        )
                                        .clickable {
                                            selectedCustomer = c
                                            showConfirm = true
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            c.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            "Bal. ${formatMoney(c.balance)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        )
    } else {
        // Step 2: Confirmation
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Confirm Transfer") },
            text = {
                Column {
                    if (isBulk) {
                        Text(
                            "Transfer $count transactions from $currentCustomerName to ${selectedCustomer?.name}?",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text(
                            "Transfer \"${firstTxn.name}\" (${formatMoney(firstTxn.amount)}) from $currentCustomerName to ${selectedCustomer?.name}?",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    SplitOrEmiWarnings(
                        isSplitGroup = isSplitGroup,
                        isEmiPlan = isEmiPlan,
                        isBulk = isBulk,
                        withWarningIcons = false
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        if (isBulk) "Dates, amounts, accounts, and settlement statuses will be preserved."
                        else "The transaction date, amount, account, and settlement status will be preserved.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    selectedCustomer?.let { c ->
                        onTransfer(c.id, c.name)
                    }
                    showConfirm = false
                }) {
                    Text("Transfer", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text("Back")
                }
            }
        )
    }
}

@Composable
private fun SplitOrEmiWarnings(
    isSplitGroup: Boolean,
    isEmiPlan: Boolean,
    isBulk: Boolean,
    withWarningIcons: Boolean
) {
    if (isSplitGroup && !isBulk) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (withWarningIcons) "⚠ This will move all split entries in this group together."
            else "All split entries in this group will move together.",
            style = MaterialTheme.typography.bodySmall,
            color = warningColor()
        )
    }
    if (isEmiPlan && !isBulk) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (withWarningIcons) "⚠ This will move all EMI installments in this plan together."
            else "All EMI installments in this plan will move together.",
            style = MaterialTheme.typography.bodySmall,
            color = warningColor()
        )
    }
}
