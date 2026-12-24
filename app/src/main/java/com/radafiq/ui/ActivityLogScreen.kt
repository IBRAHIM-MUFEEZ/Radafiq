package com.radafiq.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.radafiq.data.backup.StatementFormat
import com.radafiq.data.backup.StatementGenerator
import com.radafiq.data.models.LedgerActivity
import com.radafiq.viewmodel.MainViewModel
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityLogScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val style = currentStatementStyle()
    val timeZone = ZoneId.systemDefault()
    var entries by remember { mutableStateOf<List<LedgerActivity>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var exporting by remember { mutableStateOf(false) }
    var exportFailed by remember { mutableStateOf(false) }

    LaunchedEffect(vm, refresh) {
        loadFailed = false
        entries = try {
            vm.getActivityLog()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
            null
        }
    }

    RadafiqBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = { LedgerBackBar(title = "Activity log", onBack = onBack) }
        ) { padding ->
            val log = entries
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    loadFailed -> item {
                        Text("Could not load the activity log. Check your connection and try again.")
                        TextButton(onClick = { refresh++ }) { Text("Retry") }
                    }
                    log == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    log.isEmpty() -> item {
                        Text("New customer and transaction activity will appear here.")
                    }
                    else -> {
                        item {
                            Button(
                                enabled = !exporting,
                                onClick = {
                                    exporting = true
                                    exportFailed = false
                                    scope.launch {
                                        try {
                                            val pages = StatementGenerator(context, style)
                                                .generateActivityLog(log, timeZone).getOrThrow()
                                            context.startActivity(Intent.createChooser(
                                                statementShareIntent(StatementFormat.PDF, pages), "Share Activity Log"
                                            ))
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            exportFailed = true
                                        } finally {
                                            exporting = false
                                        }
                                    }
                                }
                            ) { Text(if (exporting) "Exporting…" else "Export log as PDF") }
                            if (exportFailed) {
                                Text("Could not export the activity log.", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        items(log, key = { it.id }) { entry ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(entry.action.label, style = MaterialTheme.typography.titleMedium)
                                entry.detailLines(::formatMoney).forEach { Text(it) }
                                Text(
                                    text = entry.formattedTime(timeZone),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            HorizontalDivider(modifier = Modifier.padding(top = 12.dp))
                        }
                    }
                }
            }
        }
    }
}
