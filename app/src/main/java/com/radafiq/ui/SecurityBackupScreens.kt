package com.radafiq.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.radafiq.data.security.SecurityFlowException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal class SecuritySubmission(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")

    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                withTimeout(60_000L) { action() }
            } catch (error: SecurityFlowException) {
                message = error.message.orEmpty()
            } catch (_: TimeoutCancellationException) {
                message = "The security request timed out. Check your connection and try again."
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                message = "Could not complete the security request. Check your connection and try again."
            } finally {
                busy = false
            }
        }
    }

    @Composable
    fun Error() {
        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun rememberSecuritySubmission(): SecuritySubmission {
    val scope = rememberCoroutineScope()
    return remember(scope) { SecuritySubmission(scope) }
}

@Composable
internal fun RestoreSecurityScreen(
    onRestore: suspend (String) -> Unit,
    onChooseSavedKey: suspend () -> String,
    onRestoreDriveCopy: suspend (String) -> Unit,
    onLogout: () -> Unit
) {
    var key by remember { mutableStateOf("") }
    val submission = rememberSecuritySubmission()
    var verifyDriveCopy by remember { mutableStateOf(false) }
    val restore = if (verifyDriveCopy) onRestoreDriveCopy else onRestore
    RadafiqBackground {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp, androidx.compose.ui.Alignment.CenterVertically)
        ) {
            Text("Restore your app lock", style = MaterialTheme.typography.headlineSmall)
            Text("Enter the backup recovery key you saved when setting up your PIN.")
            OutlinedTextField(
                value = key, onValueChange = { key = it.take(80) },
                label = { Text("Backup recovery key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(), enabled = !submission.busy
            )
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(
                    checked = verifyDriveCopy, onCheckedChange = { verifyDriveCopy = it }, enabled = !submission.busy
                )
                Text("Verify and use my Drive copy")
            }
            submission.Error()
            TextButton(onClick = { submission.run { restore(onChooseSavedKey()) } }, enabled = !submission.busy) {
                Text("Choose from password manager")
            }
            Button(onClick = { submission.run { restore(key) } }, enabled = !submission.busy && key.trim().length == 43) {
                Text(if (submission.busy) "Checking…" else "Restore")
            }
            TextButton(onClick = onLogout, enabled = !submission.busy) { Text("Sign out") }
        }
    }
}

@Composable
internal fun SecurityUnavailableScreen(onRetry: () -> Unit, onLogout: () -> Unit) {
    RadafiqBackground {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, androidx.compose.ui.Alignment.CenterVertically)
        ) {
            Text("Could not verify the app lock", style = MaterialTheme.typography.headlineSmall)
            Text("Check your connection or sign in again with the Google account you use for this ledger.")
            Button(onClick = onRetry) { Text("Try again") }
            TextButton(onClick = onLogout) { Text("Sign out") }
        }
    }
}

@Composable
internal fun RecoveryKeyDialog(
    recoveryKey: String, onConfirm: () -> Unit, initial: Boolean, onSaveKey: suspend (String) -> Unit
) {
    val submission = rememberSecuritySubmission()
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    var copied by remember(recoveryKey) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!initial) onConfirm() },
        properties = DialogProperties(
            securePolicy = SecureFlagPolicy.SecureOn, dismissOnBackPress = !initial, dismissOnClickOutside = !initial
        ),
        title = { Text(if (initial) "Save your backup recovery key" else "Backup recovery key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Keep this key in a password manager. You’ll need it to restore your PIN and recovery question on another device.")
                Text(recoveryKey, style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = {
                    clipboard.setPrimaryClip(sensitiveRecoveryKeyClip(recoveryKey))
                    copied = true
                }) { Text(if (copied) "Key copied" else "Copy key") }
                TextButton(enabled = !submission.busy, onClick = {
                    submission.run {
                        onSaveKey(recoveryKey)
                        onConfirm()
                    }
                }) { Text("Save to password manager") }
                submission.Error()
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = !submission.busy) { Text(if (initial) "I saved this key" else "Done") } }
    )
}

internal fun sensitiveRecoveryKeyClip(key: String): ClipData =
    ClipData.newPlainText("Recovery key", key).apply {
        description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }

@Composable
internal fun VerifyRecoveryKeyAccessDialog(onVerify: suspend (String) -> Unit, onDismiss: () -> Unit) {
    var passcode by remember { mutableStateOf("") }
    val submission = rememberSecuritySubmission()
    AlertDialog(
        onDismissRequest = { if (!submission.busy) onDismiss() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Confirm your PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = passcode, onValueChange = { passcode = it.filter { digit -> digit in '0'..'9' }.take(6) },
                    label = { Text("Current PIN") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    enabled = !submission.busy
                )
                submission.Error()
            }
        },
        confirmButton = {
            TextButton(onClick = { submission.run { onVerify(passcode) } }, enabled = !submission.busy && passcode.length == 6) {
                Text("Show recovery key")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !submission.busy) { Text("Cancel") } }
    )
}
