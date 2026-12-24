package com.kharcha.app.sync

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class AuthOutcome {
    data class Token(val accessToken: String, val email: String?) : AuthOutcome()
    /** The user must approve access (first time, or access was revoked). Launch [intent]. */
    data class NeedsConsent(val intent: PendingIntent) : AuthOutcome()
}

/** Access to the user's hidden Drive app folder via Google Play services (no passwords handled by the app). */
object GoogleAuth {
    private val DRIVE = Scope("https://www.googleapis.com/auth/drive.appdata")

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(it) }
    }

    private fun request(email: String?): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(DRIVE)).apply {
            if (!email.isNullOrEmpty()) setAccount(Account(email, "com.google"))
        }.build()

    private fun toOutcome(r: AuthorizationResult, fallbackEmail: String?): AuthOutcome {
        val pi = r.pendingIntent
        if (r.hasResolution() && pi != null) return AuthOutcome.NeedsConsent(pi)
        val token = r.accessToken ?: error("Google did not return an access token")
        val email = runCatching { r.toGoogleSignInAccount()?.email }.getOrNull() ?: fallbackEmail
        return AuthOutcome.Token(token, email)
    }

    /** Returns a token without UI if access was already granted. */
    suspend fun authorize(context: Context, email: String?): AuthOutcome =
        toOutcome(Identity.getAuthorizationClient(context).authorize(request(email)).await(), email)

    /** Completes the consent screen started from [AuthOutcome.NeedsConsent]. */
    fun fromIntent(context: Context, data: Intent?): AuthOutcome =
        toOutcome(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data), null)
}
