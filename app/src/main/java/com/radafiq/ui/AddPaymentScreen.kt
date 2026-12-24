package com.radafiq.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.IndianAccountCatalog
import com.radafiq.viewmodel.MainViewModel
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPaymentScreen(
    selectedAccountIds: Set<String>,
    vm: MainViewModel,
    onNavigateBack: () -> Unit = {}
) {
    val accountUsage by vm.accountUsage.collectAsState()
    val confirmation = rememberOperationConfirmation()
    val availableKinds = remember(selectedAccountIds) {
        IndianAccountCatalog.availableKinds(selectedAccountIds)
    }
    val defaultKind = remember(availableKinds) {
        when {
            availableKinds.contains(AccountKind.CREDIT_CARD) -> AccountKind.CREDIT_CARD
            availableKinds.isNotEmpty() -> availableKinds.first()
            else -> AccountKind.CREDIT_CARD
        }
    }

    var selectedKind by remember(selectedAccountIds) { mutableStateOf(defaultKind) }
    var selectedAccountId by remember {
        mutableStateOf("")
    }
    var amount by remember { mutableStateOf("") }
    // FIX-18: Allow editing the payment date (default to today)
    var paymentDate by remember { mutableStateOf(LocalDate.now().toString()) }

    val accountOptions = remember(selectedKind, selectedAccountIds) {
        IndianAccountCatalog.optionsFor(selectedKind, selectedAccountIds)
    }
    val selectedAccount = accountOptions.firstOrNull { it.id == selectedAccountId }
        ?: accountOptions.firstOrNull()

    LaunchedEffect(availableKinds) {
        if (selectedKind !in availableKinds && availableKinds.isNotEmpty()) {
            selectedKind = defaultKind
        }
    }

    LaunchedEffect(selectedKind, accountOptions) {
        if (accountOptions.isNotEmpty() && selectedAccountId !in accountOptions.map { it.id }) {
            selectedAccountId = accountOptions.first().id
        }
    }

    RadafiqBackground {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.12f),
            topBar = {
                LedgerBackBar(title = "Add payment", onBack = onNavigateBack)
            }
        ) { paddingValues ->

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                PageHeader(
                    title = "Record payment",
                    subtitle = "Apply a payment to a bank account or credit card ledger."
                )

                Spacer(modifier = Modifier.height(16.dp))

                FlowCard(accentColor = MaterialTheme.colorScheme.secondary) {
                    if (availableKinds.isEmpty() || selectedAccount == null) {
                        Text(
                            text = "No accounts are enabled in Settings. Add at least one bank or credit card there to record payments.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        AccountKindDropdown(
                            options = availableKinds,
                            selectedKind = selectedKind,
                            onKindSelected = { selectedKind = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                        )

                        AccountOptionDropdown(
                            label = if (selectedKind == AccountKind.BANK_ACCOUNT) {
                                "Bank Account"
                            } else {
                                "Credit Card"
                            },
                            selectedOption = selectedAccount,
                            options = accountOptions,
                            accountUsage = accountUsage,
                            onOptionSelected = { selectedAccountId = it.id },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                        )

                        OutlinedTextField(
                            value = amount,
                            onValueChange = { amount = it },
                            label = { Text("Payment Amount") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            leadingIcon = { Text("₹") }
                        )

                        OutlinedTextField(
                            value = paymentDate,
                            onValueChange = { paymentDate = it },
                            label = { Text("Payment Date (YYYY-MM-DD)") },
                            singleLine = true,
                            isError = paymentDate.isNotBlank() &&
                                runCatching { LocalDate.parse(paymentDate) }.isFailure,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 20.dp)
                        )

                        Button(
                            onClick = {
                                val safeDate = runCatching { LocalDate.parse(paymentDate) }
                                    .getOrDefault(LocalDate.now()).toString()
                                val paymentAmount = amount
                                val paymentKind = selectedKind
                                confirmation.request(
                                    "Record payment?",
                                    "Record ${formatMoney(paymentAmount.toDouble())} for ${selectedAccount.name} on ${formatDisplayDate(safeDate)}.",
                                    "Record payment"
                                ) {
                                    vm.addPayment(
                                        accountId = selectedAccount.id,
                                        accountName = selectedAccount.name,
                                        accountKind = paymentKind,
                                        amount = paymentAmount,
                                        date = safeDate
                                    )
                                    onNavigateBack()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            enabled = (amount.toDoubleOrNull() ?: 0.0) > 0.0 &&
                                runCatching { LocalDate.parse(paymentDate) }.isSuccess
                        ) {
                            Text("Save Payment")
                        }
                    }
                }
            }
        }
    }
}
