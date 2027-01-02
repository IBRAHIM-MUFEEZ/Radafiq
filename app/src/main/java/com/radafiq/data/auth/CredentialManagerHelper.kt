package com.radafiq.data.auth

import android.accounts.Account
import android.content.Context
import android.content.Intent
import androidx.credentials.CredentialManager
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

object CredentialManagerHelper {

    private const val WEB_CLIENT_ID =
        "1036438568871-h04rt7h9gqqcmfiodi3liku0bjll1gm7.apps.googleusercontent.com"

    private val driveScope = Scope("https://www.googleapis.com/auth/drive.appdata")

    data class SignInResult(
        val idToken: String,
        val displayName: String,
        val email: String,
        val photoUrl: String,
        val firebaseUid: String?
    )

    /** Signs in via Credential Manager, signs into Firebase Auth, returns combined result. */
    suspend fun signIn(context: Context): Result<SignInResult> = runCatching {
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(WEB_CLIENT_ID).build())
            .build()
        val result = CredentialManager.create(context).getCredential(context, request)
        val credential = GoogleIdTokenCredential.createFrom(result.credential.data)
        val firebaseCredential = GoogleAuthProvider.getCredential(credential.idToken, null)
        val firebaseUid = FirebaseAuth.getInstance().signInWithCredential(firebaseCredential).await().user?.uid
        SignInResult(
            idToken = credential.idToken,
            displayName = credential.displayName ?: "",
            email = credential.id,
            photoUrl = credential.profilePictureUri?.toString() ?: "",
            firebaseUid = firebaseUid
        )
    }

    suspend fun reauthenticate(context: Context, expectedUid: String) {
        val user = checkNotNull(FirebaseAuth.getInstance().currentUser?.takeIf { it.uid == expectedUid })
        val credential = googleCredential(context)
        user.reauthenticate(GoogleAuthProvider.getCredential(credential.idToken, null)).await()
        check(FirebaseAuth.getInstance().currentUser?.uid == expectedUid)
    }

    private suspend fun googleCredential(context: Context): GoogleIdTokenCredential {
        val credentialManager = CredentialManager.create(context)

        fun request(authorizedOnly: Boolean): GetCredentialRequest =
            GetCredentialRequest.Builder()
                .addCredentialOption(
                    GetGoogleIdOption.Builder()
                        .setServerClientId(WEB_CLIENT_ID)
                        .setFilterByAuthorizedAccounts(authorizedOnly)
                        .setAutoSelectEnabled(false)
                        .build()
                )
                .build()

        val result = try {
            credentialManager.getCredential(context, request(authorizedOnly = true))
        } catch (_: NoCredentialException) {
            credentialManager.getCredential(context, request(authorizedOnly = false))
        }
        return GoogleIdTokenCredential.createFrom(result.credential.data)
    }

    suspend fun requestDriveAccess(context: Context, accountEmail: String): AuthorizationResult {
        val request = AuthorizationRequest.builder()
            .setAccount(Account(accountEmail, "com.google"))
            .setRequestedScopes(listOf(driveScope))
            .build()
        return Identity.getAuthorizationClient(context).authorize(request).await()
    }

    fun readDriveAccessResult(context: Context, data: Intent?): AuthorizationResult =
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)

    fun driveToken(result: AuthorizationResult): String? =
        result.accessToken?.takeIf {
            it.isNotBlank() && !result.hasResolution() && driveScope.scopeUri in result.grantedScopes
        }

    // Automatic backup and customer sync can use existing permission.
    suspend fun fetchDriveToken(context: Context, accountEmail: String? = null): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        val email = user.email?.takeIf { it.isNotBlank() } ?: return null
        if (accountEmail != null && !email.equals(accountEmail, ignoreCase = true)) return null

        return try {
            val result = requestDriveAccess(context, email)
            if (FirebaseAuth.getInstance().currentUser?.uid == user.uid) driveToken(result) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.statusCode == CommonStatusCodes.SIGN_IN_REQUIRED) null else throw e
        }
    }

    suspend fun clearGoogleSession(context: Context) {
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (error: CancellationException) {
            throw error
        } catch (_: androidx.credentials.exceptions.ClearCredentialException) {
            // Firebase is already signed out. Some credential providers do not support clearing state.
        }
    }
}
