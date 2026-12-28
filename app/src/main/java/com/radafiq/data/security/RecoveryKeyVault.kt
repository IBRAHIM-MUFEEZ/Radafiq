package com.radafiq.data.security

import android.content.Context
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialException
import com.google.firebase.auth.FirebaseAuth

/** The user chooses the credential provider. The ledger backup never receives its own decryption key. */
internal class RecoveryKeyVault(private val uid: String) {
    private val entryId = "Radafiq recovery/$uid"

    fun saveRequest(key: String) = CreatePasswordRequest(id = entryId, password = key)

    fun restoreRequest() = GetCredentialRequest(listOf(GetPasswordOption(
        allowedUserIds = setOf(entryId), isAutoSelectAllowed = false
    )))

    fun keyFrom(credential: Credential): String {
        if (credential !is PasswordCredential || credential.id != entryId) {
            throw SecurityFlowException("Choose the saved recovery key for this account.")
        }
        return credential.password
    }

    suspend fun save(context: Context, key: String) {
        requireCurrentAccount()
        try {
            CredentialManager.create(context).createCredential(context, saveRequest(key))
        } catch (_: CreateCredentialException) {
            throw SecurityFlowException("The key was not saved. Try again or save it manually.")
        }
        requireCurrentAccount()
    }

    suspend fun restore(context: Context): String {
        requireCurrentAccount()
        val credential = try {
            CredentialManager.create(context).getCredential(context, restoreRequest()).credential
        } catch (_: GetCredentialException) {
            throw SecurityFlowException("No recovery key was selected. Choose it again or enter your saved key.")
        }
        requireCurrentAccount()
        return keyFrom(credential)
    }

    private fun requireCurrentAccount() {
        if (FirebaseAuth.getInstance().currentUser?.uid != uid) throw SecurityFlowException("The signed-in account changed.")
    }
}
