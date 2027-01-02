package com.radafiq.ui


import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import com.radafiq.viewmodel.CardTotals
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.SouthWest
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.CardSummary
import com.radafiq.data.profile.UserProfile
import com.radafiq.data.security.AppSecurityState
import com.radafiq.data.settings.AppSettingsState
import com.radafiq.data.settings.AppThemeMode
import com.radafiq.viewmodel.MainViewModel
import com.radafiq.data.repository.LedgerCloudState
import com.radafiq.viewmodel.PersonSummary
import java.time.LocalDate

enum class DashboardTab {
    HOME, ACCOUNTS, CUSTOMERS, EMI_SCHEDULE, SETTINGS
}

private data class DashboardTabItem(
    val tab: DashboardTab,
    val label: String,
    val icon: ImageVector
)

private val DashboardTabs = listOf(
    DashboardTabItem(DashboardTab.HOME, "Home", Icons.Outlined.Home),
    DashboardTabItem(DashboardTab.ACCOUNTS, "Accounts", Icons.Outlined.CreditCard),
    DashboardTabItem(DashboardTab.CUSTOMERS, "Customers", Icons.Outlined.PeopleOutline),
    DashboardTabItem(DashboardTab.EMI_SCHEDULE, "EMI", Icons.Outlined.CalendarMonth),
    DashboardTabItem(DashboardTab.SETTINGS, "Settings", Icons.Outlined.Settings)
)

@Composable
fun DashboardScreen(
    navController: NavController,
    selectedAccountIds: Set<String>,
    profileName: String,
    vm: MainViewModel = viewModel(),
    settingsState: AppSettingsState,
    profile: UserProfile?,
    securityState: AppSecurityState,
    lockedAccountIds: Set<String>,
    backupStatusMessage: String,
    isBackupOperationInProgress: Boolean,
    lastDriveBackupTime: String?,
    lastDriveRestoreTime: String?,
    onThemeModeSelected: (AppThemeMode) -> Unit,
    onAccountSelectionChanged: (String, Boolean) -> Unit,
    onLockEnabledChanged: (Boolean) -> Unit,
    onBiometricEnabledChanged: (Boolean) -> Unit,
    onEditProfile: () -> Unit,
    onOpenSecuritySetup: () -> Unit,
    onOpenActivityLog: () -> Unit,
    onBackupToDrive: () -> Unit,
    onRestoreFromDrive: () -> Unit,
    onDriveBackup: () -> Unit,
    onDriveRestore: () -> Unit,
    isDriveOperationInProgress: Boolean,
    driveBackupStatusMessage: String,
    onLogout: () -> Unit,
    isOnline: Boolean,
    onLock: () -> Unit = {},
    onOpenCustomer: (String) -> Unit = {},
    onOpenAccount: (String) -> Unit = {}
) {
    var currentScreen by rememberSaveable { mutableStateOf(DashboardTab.HOME) }
    val tabState = rememberSaveableStateHolder()

    RadafiqBackground {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                DashboardBottomBar(
                    currentScreen = currentScreen,
                    onTabSelected = { currentScreen = it }
                )
            }
        ) { padding ->
            AnimatedContent(
                targetState = currentScreen,
                transitionSpec = {
                    fadeIn(tween(durationMillis = 180, delayMillis = 45)) togetherWith fadeOut(tween(105))
                },
                label = "dashboard_tab"
            ) { tab ->
                tabState.SaveableStateProvider(tab.name) {
                    when (tab) {
                        DashboardTab.HOME -> HomeScreen(
                            vm = vm,
                            profileName = profileName,
                            onAddCustomer = { navController.navigate("addTransaction") },
                            onOpenAccounts = { currentScreen = DashboardTab.ACCOUNTS },
                            isOnline = isOnline,
                            modifier = Modifier.padding(padding)
                        )

                        DashboardTab.ACCOUNTS -> AccountsScreen(
                            vm = vm,
                            modifier = Modifier.padding(padding),
                            onOpenAccount = onOpenAccount
                        )

                        DashboardTab.CUSTOMERS -> CustomersScreen(
                            selectedAccountIds = selectedAccountIds,
                            vm = vm,
                            modifier = Modifier.padding(padding),
                            onOpenCustomer = onOpenCustomer,
                            onAddCustomer = { navController.navigate("addTransaction") }
                        )

                        DashboardTab.EMI_SCHEDULE -> EmiScheduleScreen(
                            vm = vm,
                            modifier = Modifier.padding(padding)
                        )

                        DashboardTab.SETTINGS -> SettingsContent(
                            settingsState = settingsState,
                            profile = profile,
                            securityState = securityState,
                            lockedAccountIds = lockedAccountIds,
                            backupStatusMessage = backupStatusMessage,
                            isBackupOperationInProgress = isBackupOperationInProgress,
                            lastDriveBackupTime = lastDriveBackupTime,
                            lastDriveRestoreTime = lastDriveRestoreTime,
                            onThemeModeSelected = onThemeModeSelected,
                            onAccountSelectionChanged = onAccountSelectionChanged,
                            onLockEnabledChanged = onLockEnabledChanged,
                            onBiometricEnabledChanged = onBiometricEnabledChanged,
                            onEditProfile = onEditProfile,
                            onOpenSecuritySetup = onOpenSecuritySetup,
                            onOpenActivityLog = onOpenActivityLog,
                            onBackupToDrive = onBackupToDrive,
                            onRestoreFromDrive = onRestoreFromDrive,
                            onDriveBackup = onDriveBackup,
                            onDriveRestore = onDriveRestore,
                            isDriveOperationInProgress = isDriveOperationInProgress,
                            driveBackupStatusMessage = driveBackupStatusMessage,
                            onLogout = onLogout,
                            onLock = onLock,
                            modifier = Modifier.padding(padding)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardBottomBar(
    currentScreen: DashboardTab,
    onTabSelected: (DashboardTab) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.background) {
        Column {
            HorizontalDivider(color = colors.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                DashboardTabs.forEach { item ->
                    val selected = item.tab == currentScreen
                    val tint by animateColorAsState(
                        if (selected) colors.primary else colors.onSurfaceVariant,
                        label = "tab color"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 62.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .selectable(selected, role = Role.Tab, onClick = { onTabSelected(item.tab) })
                            .padding(horizontal = 2.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 34.dp, height = 28.dp)
                                .background(
                                    color = if (selected) colors.primary else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(item.icon, null, tint = if (selected) colors.onPrimary else tint, modifier = Modifier.size(19.dp))
                        }
                        Text(
                            item.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HomeScreen(
    vm: MainViewModel,
    profileName: String,
    onAddCustomer: () -> Unit,
    onOpenAccounts: () -> Unit,
    isOnline: Boolean,
    modifier: Modifier = Modifier
) {
    val aggregates by vm.aggregates.collectAsState()
    val driveOperationMessage by vm.driveOperationMessage.collectAsState()
    if (aggregates.snapshotVersion == 0L) {
        val cloudState by vm.ledgerCloudState.collectAsState()
        val syncStatus by vm.syncStatus.collectAsState()
        val unavailable = cloudState == LedgerCloudState.ERROR || syncStatus.state == MainViewModel.SyncState.ERROR
        if (isOnline && !unavailable) {
            LedgerLoadingSkeleton(modifier.radafiqScrollBackground())
        } else {
            Column(
                modifier = modifier.fillMaxSize().radafiqScrollBackground().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)
            ) {
                Text(
                    if (isOnline) "Could not load your ledger." else "No saved ledger is available offline.",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (isOnline) OutlinedButton(onClick = vm::triggerSync) { Text("Retry") }
            }
        }
        return
    }

    val visibleCards = aggregates.visibleCards
    val cardTotals = aggregates.cardTotals
    val customerAgg = aggregates.customerAgg
    val availableKinds = aggregates.availableKinds
    val savingsCustomers = aggregates.savingsCustomers

    var selectedActivityKindName by rememberSaveable { mutableStateOf("ALL") }
    var isFilterOpen by rememberSaveable { mutableStateOf(false) }

    val activityKind = selectedActivityKindName.takeIf { name -> availableKinds.any { it.name == name } } ?: "ALL"
    val activityCards = when (activityKind) {
        "ALL" -> visibleCards
        AccountKind.PERSON.name -> emptyList()
        else -> visibleCards.filter { it.accountKind.name == activityKind }
    }
    val activityPersons = when (activityKind) {
        "ALL", AccountKind.PERSON.name -> customerAgg.personSummaries
        else -> emptyList()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .radafiqScrollBackground(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            HomeGreetingHeader(
                profileName = profileName
            )
        }

        val driveMsg = driveOperationMessage
        if (!driveMsg.isNullOrBlank()) {
            item {
                DriveOperationCard(message = driveMsg)
            }
        }

        item {
            HomeBalanceSheet(cardTotals, visibleCards.size)
        }

        item {
            OutlinedButton(
                onClick = onAddCustomer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
            ) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(9.dp))
                Text("Add customer", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, modifier = Modifier.size(17.dp))
            }
        }

        item {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Account activity",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f).semantics { heading() },
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Box {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f))
                                .bounceClick { isFilterOpen = true }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = when (activityKind) {
                                    "ALL" -> "All Accounts"
                                    else -> availableKinds.firstOrNull { it.name == activityKind }?.label
                                        ?: "All Accounts"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Select account filter",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        DropdownMenu(
                            expanded = isFilterOpen,
                            onDismissRequest = { isFilterOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("All Accounts") },
                                onClick = {
                                    selectedActivityKindName = "ALL"
                                    isFilterOpen = false
                                }
                            )
                            availableKinds.forEach { kind ->
                                DropdownMenuItem(
                                    text = { Text(kind.label) },
                                    onClick = {
                                        selectedActivityKindName = kind.name
                                        isFilterOpen = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (activityCards.isEmpty() && activityPersons.isEmpty()) {
            item {
                EmptyState(
                    title = "No activity yet",
                    subtitle = "Recorded transactions and payments will appear here."
                )
            }
        } else {
            items(activityCards.sortedByDescending { it.payable }.take(6), key = { it.id }) { card ->
                val isCreditCard = card.accountKind == AccountKind.CREDIT_CARD
                // For credit cards: show customer receivables (payable) as "Customer Due"
                // For bank accounts: show non-EMI due (what customer owes)
                val customerDue = if (isCreditCard) card.payable else (customerAgg.nonEmiDueByAccount[card.id] ?: 0.0)
                val emiOutstanding = customerAgg.emiOutstandingByAccount[card.id] ?: 0.0
                HomeActivityCard(
                    card = card,
                    currentDue = customerDue,
                    emiOutstanding = emiOutstanding,
                    isCreditCard = isCreditCard,
                    cardDueAmount = if (isCreditCard) card.dueAmount else 0.0
                )
            }
            // FIX-20: Show "Show all" link when list is truncated
            if (activityCards.size > 6) {
                item {
                    androidx.compose.material3.TextButton(
                        onClick = onOpenAccounts,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "View all ${activityCards.size} accounts",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            items(activityPersons.take(6), key = { "person_${it.personId}" }) { person ->
                HomePersonCard(person = person)
            }
            if (activityPersons.size > 6) {
                item {
                    androidx.compose.material3.TextButton(
                        onClick = onOpenAccounts,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "View all ${activityPersons.size} people",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // ── Savings summary section ───────────────────────────────────────────
        if (savingsCustomers.isNotEmpty()) {
            item {
                Text(
                    text = "Savings",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Text(
                    text = "Customer savings held in bank accounts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            items(savingsCustomers, key = { "savings_home_${it.id}" }) { c ->
                HomeSavingsCard(customer = c)
            }
        }
    }
}

@Composable
private fun HomeSavingsCard(customer: com.radafiq.data.models.CustomerSummary) {
    val accent = MaterialTheme.colorScheme.secondary
    FlowCard(accentColor = accent, modifier = Modifier.bounceClick { }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = customer.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                // Show the latest bank account name if available
                val latestBankName = customer.savingsEntries
                    .filter { it.bankAccountName.isNotBlank() }
                    .maxByOrNull { it.date }?.bankAccountName
                if (latestBankName != null) {
                    Text(
                        text = latestBankName,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                AnimatedMoney(
                    value = customer.savingsBalance,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
                Text(
                    text = "Savings Balance",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DriveOperationCard(message: String) {
    FlowCard(accentColor = MaterialTheme.colorScheme.primary) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Google Drive Sync",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            StatusBadge(
                text = "In Progress",
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
    }
}

@Composable
private fun rememberDeviceTime(): LocalDateTime {
    val context = LocalContext.current
    var homeTime by remember { mutableStateOf(LocalDateTime.now()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                homeTime = LocalDateTime.now()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        homeTime = LocalDateTime.now()
        onDispose { context.unregisterReceiver(receiver) }
    }

    return homeTime
}

@Composable
private fun HomeGreetingHeader(profileName: String) {
    val homeTime = rememberDeviceTime()
    val greeting = when (homeTime.hour) {
        in 0..11 -> "Good Morning"
        in 12..16 -> "Good Afternoon"
        else -> "Good Evening"
    }
    val name = profileName.trim()
    val date = homeTime.toLocalDate()
    val dateLabel = remember(date) { date.format(DateTimeFormatter.ofPattern("EEE, d MMM")) }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            RadafiqLogo()
            Text("Radafiq", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(dateLabel, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        HorizontalDivider(color = colors.outlineVariant)
        PageHeader(title = greeting, subtitle = name)
    }
}

@Composable
private fun HomeBalanceSheet(totals: CardTotals, accountCount: Int) {
    val colors = MaterialTheme.colorScheme
    val foreground = if (LocalRadafiqDarkTheme.current) Color.White else Color.Black
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.background,
        contentColor = foreground,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 21.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Outstanding balance", style = MaterialTheme.typography.labelLarge)
                AnimatedMoney(
                    value = totals.balance,
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = 43.sp, lineHeight = 48.sp, letterSpacing = (-2).sp
                    ),
                    color = foreground,
                    maxLines = 2,
                    animateChanges = true
                )
                Text(
                    if (accountCount == 1) "1 active account" else "$accountCount active accounts",
                    style = MaterialTheme.typography.labelMedium
                )
            }
            HorizontalDivider(color = colors.outlineVariant)
            ResponsiveTwoPane(
                breakpoint = 270.dp,
                spacing = 16.dp,
                first = { BalanceSheetAmount("Total used", totals.used, foreground, it) },
                second = { BalanceSheetAmount("Total paid", totals.paid, foreground, it) }
            )
        }
    }
}

@Composable
private fun BalanceSheetAmount(label: String, amount: Double, detailColor: Color, modifier: Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = detailColor)
        Text(formatMoney(amount), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
    }
}

@Composable
private fun HomeActivityCard(
    card: CardSummary,
    currentDue: Double = 0.0,
    emiOutstanding: Double = 0.0,
    isCreditCard: Boolean = false,
    cardDueAmount: Double = 0.0
) {
    val isOutgoing = card.accountKind == AccountKind.CREDIT_CARD
    val accentColor = if (isOutgoing) warningColor() else MaterialTheme.colorScheme.secondary
    val darkTheme = LocalRadafiqDarkTheme.current
    val arrowColor = when {
        isOutgoing && darkTheme -> Color(0xFFFF8A80)
        isOutgoing -> Color(0xFFB42318)
        darkTheme -> Color(0xFF78DCA4)
        else -> Color(0xFF067647)
    }
    val supportingText = buildString {
        append(card.accountKind.label)
        if (card.dueDate.isNotBlank()) {
            append(" • Due ")
            append(card.dueDate)
        }
    }

    FlowCard(accentColor = accountAccent(card.accountKind), modifier = Modifier.bounceClick { }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isOutgoing) Icons.Default.NorthEast else Icons.Default.SouthWest,
                        contentDescription = if (isOutgoing) "Outgoing transaction" else "Incoming transaction",
                        tint = arrowColor
                    )
                }

                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text(
                        text = card.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Credit card: show Customer Due (what customers owe) + EMI outstanding + Card Due (if set)
                    if (isOutgoing) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Customer Due pill — what customers owe on this card (non-EMI unpaid)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "CUSTOMER DUE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                                AnimatedMoney(
                                    value = currentDue,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = warningColor(),
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            // EMI Outstanding pill — all unpaid EMI installments
                            if (emiOutstanding > 0.0) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f))
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "EMI OUTSTANDING",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Bold
                                    )
                                    AnimatedMoney(
                                        value = emiOutstanding,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                        }
                        // Card Due pill — actual credit card bill due (from account document)
                        if (cardDueAmount > 0.0) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "CARD DUE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                AnimatedMoney(
                                    value = cardDueAmount,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Bank account: show single amount on the right (customer payable)
            if (!isOutgoing) {
                AnimatedMoney(
                    value = card.payable,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    modifier = Modifier
                )
            }
        }
    }
}

@Composable
private fun HomePersonCard(person: PersonSummary) {
    val personAccent = MaterialTheme.colorScheme.primary

    FlowCard(accentColor = personAccent, modifier = Modifier.bounceClick { }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(personAccent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    val initials = person.personName
                        .trim()
                        .split(Regex("\\s+"))
                        .filter { it.isNotBlank() }
                        .take(2)
                        .joinToString("") { it.first().uppercaseChar().toString() }
                        .ifBlank { "P" }
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = personAccent
                    )
                }
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text(
                        text = person.personName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Person • Used ${formatMoney(person.totalUsed)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                AnimatedMoney(
                    value = person.totalDue,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (person.totalDue > 0.0) warningColor() else personAccent
                )
                Text(
                    text = if (person.totalDue > 0.0) "Due" else "Settled",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ── EMI Schedule Tab ─────────────────────────────────────────────────────────

private data class EmiGroupRow(
    val groupId: String,
    val transactionIds: List<String>,  // all doc IDs for this installment (>1 if split)
    val customerName: String,
    val planName: String,
    val accountName: String,           // joined account names if split
    val emiIndex: Int,
    val emiTotal: Int,
    val amount: Double,
    val paidAmount: Double,
    val transactionDate: String,
    val dueDate: String,
    val isSettled: Boolean,            // true only if ALL parts settled
    val isPast: Boolean,
    val isCurrent: Boolean,
    val isSplitInstallment: Boolean
) {
    val remaining: Double get() = (amount - paidAmount).coerceAtLeast(0.0)
    val installmentNumber: Int get() = emiIndex + 1
}

@Composable
fun EmiScheduleScreen(
    modifier: Modifier = Modifier,
    vm: MainViewModel = viewModel()
) {
    val customers by vm.customers.collectAsState()
    val today = rememberDeviceTime().toLocalDate()

    // Collect every EMI instalment across all customers, only from groups
    // Collect every EMI instalment across all customers, grouped by plan.
    // Shows all EMI groups that have at least one instalment recorded.
    val allRows: List<EmiGroupRow> = remember(customers.sumOf { it.snapshotVersion }, today) {
        val result = mutableListOf<EmiGroupRow>()

        customers.forEach { customer ->
            val emiGroups = customer.transactions
                .filter { it.isEmi }
                .groupBy { "${customer.id}:${it.emiGroupId}" }

            emiGroups.forEach { (groupKey, instalments) ->
                // Group by emiIndex — split installments share the same emiIndex
                val byIndex = instalments.groupBy { it.emiIndex }

                byIndex.forEach { (emiIndex, parts) ->
                    val first = parts.first()
                    // Use dueDate for past/current classification when available;
                    // fall back to transactionDate for legacy records without a dueDate.
                    val dueDateStr = first.dueDate.ifBlank { first.transactionDate }
                    val dueLocalDate = runCatching { LocalDate.parse(dueDateStr) }.getOrNull()
                    val isPast = dueLocalDate?.isBefore(today) == true
                    val isCurrent = dueLocalDate == today
                    val planName = first.name.substringBefore(" — EMI").trim()
                    val combinedAmount = parts.sumOf { it.amount }
                    val allSettled = parts.all { it.isSettled }
                    val isSplit = parts.size > 1
                    val accountName = if (isSplit)
                        parts.mapNotNull { it.accountName.ifBlank { null } }.distinct().joinToString(", ")
                    else
                        first.accountName

                    result.add(
                        EmiGroupRow(
                            groupId = groupKey,
                            transactionIds = parts.map { it.id },
                            customerName = customer.name,
                            planName = planName,
                            accountName = accountName,
                            emiIndex = emiIndex,
                            emiTotal = first.emiTotal,
                            amount = combinedAmount,
                            paidAmount = parts.sumOf { part ->
                                if (part.isSettled) part.amount else part.partialPaidAmount.coerceIn(0.0, part.amount)
                            },
                            transactionDate = first.transactionDate,
                            dueDate = dueDateStr,
                            isSettled = allSettled,
                            isPast = isPast,
                            isCurrent = isCurrent,
                            isSplitInstallment = isSplit
                        )
                    )
                }
            }
        }

        result.sortWith(
            compareBy<EmiGroupRow> { if (it.isCurrent) 0 else if (!it.isPast) 1 else 2 }
                .thenBy { it.transactionDate }
                .thenBy { it.customerName }
        )
        result
    }

    // Group rows by EMI group for the amortization table view
    val groupedByPlan: List<Pair<String, List<EmiGroupRow>>> = remember(customers.sumOf { it.snapshotVersion }, today) {
        allRows
            .groupBy { it.groupId }
            .entries
            .sortedBy { (_, rows) -> rows.first().transactionDate }
            .map { (groupId, rows) -> groupId to rows }
    }

    val totalUpcoming = allRows.filterNot { it.isPast }.sumOf { it.remaining }
    val totalPaid = allRows.sumOf { it.paidAmount }
    val totalPending = allRows.filter { it.isPast }.sumOf { it.remaining }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .radafiqScrollBackground()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            PageHeader(
                title = "EMI schedule",
                subtitle = if (groupedByPlan.size == 1) "1 installment plan" else "${groupedByPlan.size} installment plans"
            )
        }

        if (allRows.isEmpty()) {
            item {
                EmptyState(
                    title = "No installment plans",
                    subtitle = "Payments will be scheduled here when you add an EMI transaction."
                )
            }
            return@LazyColumn
        }

        item {
            val colors = MaterialTheme.colorScheme
            val nextDue = allRows.asSequence()
                .filter { !it.isPast && it.remaining > 0.0 }
                .map { it.dueDate }
                .filter { date -> runCatching { LocalDate.parse(date) }.isSuccess }
                .minOrNull()
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surfaceContainerLow,
                shape = MaterialTheme.shapes.extraLarge,
                border = BorderStroke(1.dp, colors.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(19.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LedgerIconTile(Icons.Outlined.CalendarMonth)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Upcoming payments", style = MaterialTheme.typography.labelLarge)
                            if (nextDue != null) {
                                Text(
                                    "Next due ${formatDisplayDate(nextDue)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                    AnimatedMoney(
                        totalUpcoming, style = MaterialTheme.typography.displaySmall,
                        maxLines = 2
                    )
                    HorizontalDivider(color = colors.outlineVariant)
                    ResponsiveTwoPane(
                        breakpoint = 260.dp,
                        spacing = 16.dp,
                        first = { BalanceSheetAmount("Overdue", totalPending, colors.onSurfaceVariant, it) },
                        second = { BalanceSheetAmount("Settled", totalPaid, colors.onSurfaceVariant, it) }
                    )
                }
            }
        }

        item { LedgerSectionHeading("Payment plans") }

        // One amortization card per EMI group
        groupedByPlan.forEachIndexed { index, (_, rows) ->
            val first = rows.first()
            val groupTotal = rows.sumOf { it.amount }
            // Settled = any installment marked as settled (regardless of past/future)
            val groupPaid = rows.sumOf { it.paidAmount }
            // Pending = past and NOT settled (overdue)
            val groupPending = rows.filter { it.isPast }.sumOf { it.remaining }
            // Upcoming = future and NOT settled
            val groupUpcoming = rows.filterNot { it.isPast }.sumOf { it.remaining }

            item(key = first.groupId.ifBlank { "emi_plan_$index" }) {
                EmiAmortizationCard(
                    customerName = first.customerName,
                    planName = first.planName,
                    accountName = first.accountName,
                    rows = rows,
                    groupTotal = groupTotal,
                    groupPaid = groupPaid,
                    groupPending = groupPending,
                    groupUpcoming = groupUpcoming,
                    today = today,
                    vm = vm,
                    onDeleteGroup = { vm.deleteTransactions(rows.flatMap { it.transactionIds }) }
                )
            }
        }
    }
}

@Composable
private fun EmiAmortizationCard(
    customerName: String,
    planName: String,
    accountName: String,
    rows: List<EmiGroupRow>,
    groupTotal: Double,
    groupPaid: Double,
    groupPending: Double,
    groupUpcoming: Double,
    today: LocalDate,
    vm: MainViewModel,
    onDeleteGroup: () -> Unit
) {
    val groupId = rows.firstOrNull()?.groupId ?: planName
    var expanded by rememberSaveable(groupId) { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    // Progress = settled / total (by count, not amount)
    val settledCount = rows.count { it.isSettled }
    val totalCount = rows.size
    val progress = if (totalCount > 0) settledCount.toFloat() / totalCount.toFloat() else 0f
    val allSettled = totalCount > 0 && settledCount == totalCount
    FlowCard(accentColor = MaterialTheme.colorScheme.primary) {
        // Header
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .fillMaxWidth()
                .bounceClick { expanded = !expanded }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
        Text(
            text = planName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (allSettled) TextDecoration.LineThrough else TextDecoration.None
        )
        if (allSettled) {
            Text(
                text = "✓ Fully Paid",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
                    Text(
                        text = customerName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Text(
                        text = accountName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 1.dp)
                    )
                }
                Row(verticalAlignment = Alignment.Top) {
                    Column(horizontalAlignment = Alignment.End) {
                        AnimatedMoney(
                            value = groupTotal,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "$settledCount / $totalCount done",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .size(32.dp)
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete EMI plan",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Progress bar
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Mini summary row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EmiMiniStat("Pending", groupPending, warningColor(), Modifier.weight(1f))
                EmiMiniStat("Upcoming", groupUpcoming, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                EmiMiniStat("Settled", groupPaid, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
            }

            // Expand/collapse chevron
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val chevronRotation by animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    label = "chevronRotation"
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = if (expanded) "Collapse schedule" else "Expand schedule",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(chevronRotation)
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(250)),
            exit = fadeOut(tween(150))
        ) {
            Column(modifier = Modifier.animateContentSize()) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                Spacer(modifier = Modifier.height(8.dp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val tableWidth = maxOf(maxWidth, (420 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp)
                    Column(Modifier.horizontalScroll(rememberScrollState()).width(tableWidth)) {
                        EmiTableHeader()

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                        )

                        rows.forEachIndexed { idx, row ->
                            EmiTableRow(row = row, today = today, vm = vm)
                            if (idx != rows.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 2.dp),
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete EMI plan?") },
            text = {
                Text(
                    "This will permanently delete all ${rows.size} instalments of \"$planName\" for $customerName. This cannot be undone."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        onDeleteGroup()
                        showDeleteConfirm = false
                    }
                ) {
                    Text("Delete all", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun EmiTableHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "#",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(24.dp)
        )
        Text(
            text = "Txn Date",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.3f)
        )
        Text(
            text = "Due Date",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.3f)
        )
        Text(
            text = "Amount",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.2f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
        Text(
            text = "Status",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun EmiTableRow(row: EmiGroupRow, today: LocalDate, vm: MainViewModel) {
    val confirmation = rememberOperationConfirmation()
    val statusColor = when {
        row.isSettled -> MaterialTheme.colorScheme.secondary
        row.isCurrent -> warningColor()
        row.isPast -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    val statusLabel = when {
        row.isSettled -> "Paid"
        row.isCurrent -> "Due today"
        row.isPast -> "Overdue"
        else -> "Upcoming"
    }
    val rowBg = when {
        row.isCurrent && !row.isSettled -> warningColor().copy(alpha = 0.07f)
        row.isPast && !row.isSettled -> MaterialTheme.colorScheme.error.copy(alpha = 0.05f)
        else -> Color.Transparent
    }

    var showDueDatePicker by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg, RoundedCornerShape(8.dp))
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${row.installmentNumber}",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (row.isCurrent) FontWeight.Bold else FontWeight.Normal,
            color = statusColor,
            modifier = Modifier.width(24.dp)
        )
        // Txn Date column — computed as dueDate - 20 days, read-only
        Column(modifier = Modifier.weight(1.3f)) {
            Text(
                text = formatDisplayDate(row.transactionDate),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (row.isSplitInstallment) {
                Text(
                    text = "Split",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
        // Due Date column — tappable to edit; saving updates Firestore and
        // automatically recalculates transactionDate (dueDate - 20 days) at read time
        val dueDateDisplay = if (row.dueDate.isNotBlank()) formatDisplayDate(row.dueDate)
                             else formatDisplayDate(row.transactionDate)
        Text(
            text = dueDateDisplay,
            style = MaterialTheme.typography.bodySmall,
            color = statusColor,
            fontWeight = if (row.isCurrent || (row.isPast && !row.isSettled)) FontWeight.SemiBold
                         else FontWeight.Normal,
            modifier = Modifier
                .weight(1.3f)
                .clip(RoundedCornerShape(4.dp))
                .clickable { showDueDatePicker = true }
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f))
                .padding(horizontal = 4.dp, vertical = 2.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = formatMoney(row.amount),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1.2f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
        // Status badge — tappable to toggle settled for ALL parts of this installment
        Box(
            modifier = Modifier
                .width(64.dp)
                .padding(start = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f))
                    .clickable {
                        val markPaid = !row.isSettled
                        confirmation.request(
                            if (markPaid) "Mark installment as paid?" else "Mark installment as unpaid?",
                            "This updates all entries for installment ${row.installmentNumber} of ${row.planName}.",
                            if (markPaid) "Mark paid" else "Mark unpaid"
                        ) {
                            vm.setTransactionsSettled(row.transactionIds, markPaid)
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }

    if (showDueDatePicker) {
        val initialDate = row.dueDate.ifBlank { row.transactionDate }
        EmiDueDatePickerDialog(
            initialDateIso = initialDate,
            onDateSelected = { iso ->
                confirmation.request(
                    "Change installment due date?",
                    "Installment ${row.installmentNumber} of ${row.planName} will be due on ${formatDisplayDate(iso)}.",
                    "Change due date"
                ) {
                    vm.updateEmiDueDate(row.transactionIds, iso)
                    showDueDatePicker = false
                }
            },
            onDismiss = { showDueDatePicker = false }
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun EmiDueDatePickerDialog(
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

@Composable
private fun EmiMiniStat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EmiMiniStat(label: String, amountValue: Double, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedMoney(
            value = amountValue,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
