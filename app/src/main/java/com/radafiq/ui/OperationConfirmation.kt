package com.radafiq.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

internal class OperationConfirmation {
    private data class PendingAction(
        val title: String,
        val message: String,
        val confirmLabel: String,
        val destructive: Boolean,
        val execute: () -> Unit
    )

    private var pending by mutableStateOf<PendingAction?>(null)

    fun request(
        title: String,
        message: String,
        confirmLabel: String,
        destructive: Boolean = false,
        execute: () -> Unit
    ) {
        if (pending == null) pending = PendingAction(title, message, confirmLabel, destructive, execute)
    }

    @Composable
    fun Dialog() {
        val action = pending ?: return
        AlertDialog(
            onDismissRequest = { pending = null },
            icon = { Icon(Icons.Outlined.WarningAmber, contentDescription = null) },
            title = { Text(action.title) },
            text = { Text(action.message) },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text("Cancel") }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (pending === action) {
                            pending = null
                            action.execute()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = if (action.destructive) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary
                    )
                ) { Text(action.confirmLabel) }
            }
        )
    }
}

@Composable
internal fun rememberOperationConfirmation(): OperationConfirmation {
    val confirmation = remember { OperationConfirmation() }
    confirmation.Dialog()
    return confirmation
}
