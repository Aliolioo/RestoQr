package com.restoqr.app.data

import android.app.Activity
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.UserProfile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/** Steps of a phone verification, in the order Firebase reports them. */
sealed interface PhoneVerification {
    /** An SMS is on its way; the user types the code from it. */
    data class CodeSent(
        val verificationId: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken,
    ) : PhoneVerification

    /** Android read the SMS (or verified the number instantly), so no typing needed. */
    data class AutoVerified(val credential: PhoneAuthCredential) : PhoneVerification
}

enum class PhoneSignInResult {
    /** The guest account now has this phone number; its membership and history are kept. */
    LINKED,
    /** The number already had an account, so the app switched to it. */
    SWITCHED,
}

/**
 * Guests are signed in anonymously the first time they open the app so they can
 * scan and order straight away. Signing in with a phone number upgrades that same
 * account, so membership (and staff access) survive a reinstall or a new phone.
 */
class AuthRepository(
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore,
) {
    private val mutex = Mutex()

    /** The current uid; changes when the user signs in with a phone or signs out. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val uid: Flow<String> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.uid) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }
        .mapLatest { ensureSignedIn() } // signed out: start a fresh guest account
        .distinctUntilChanged()

    /** Signs in if needed, makes sure users/{uid} exists, and returns the uid. */
    suspend fun ensureSignedIn(): String = mutex.withLock {
        val user = auth.currentUser ?: auth.signInAnonymously().await().user
            ?: throw UserFacingException("Could not sign in. Check your connection.")
        ensureProfile(user)
        user.uid
    }

    /**
     * Sends an SMS code to [phoneNumber] (E.164, see [PhoneNumbers]). The flow ends when
     * Firebase stops listening for the SMS. [activity] is needed for the reCAPTCHA
     * fallback on devices without Play Integrity, such as some emulators.
     */
    fun verifyPhone(
        activity: Activity,
        phoneNumber: String,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null,
    ): Flow<PhoneVerification> = callbackFlow {
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) {
                trySend(PhoneVerification.CodeSent(id, token))
            }

            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                trySend(PhoneVerification.AutoVerified(credential))
                close()
            }

            override fun onVerificationFailed(e: FirebaseException) {
                close(UserFacingException(e.phoneMessage()))
            }

            override fun onCodeAutoRetrievalTimeOut(verificationId: String) {
                close() // the typed code still works after this
            }
        }
        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(phoneNumber)
            .setTimeout(CODE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
            .apply { if (resendToken != null) setForceResendingToken(resendToken) }
            .build()
        PhoneAuthProvider.verifyPhoneNumber(options)
        awaitClose()
    }

    fun credential(verificationId: String, code: String): PhoneAuthCredential =
        PhoneAuthProvider.getCredential(verificationId, code)

    suspend fun signInWithPhone(credential: PhoneAuthCredential): PhoneSignInResult = mutex.withLock {
        val current = auth.currentUser
        try {
            val (user, result) = if (current != null && current.isAnonymous) {
                try {
                    current.linkWithCredential(credential).await().user to PhoneSignInResult.LINKED
                } catch (e: FirebaseAuthUserCollisionException) {
                    // The number belongs to an existing account: sign in to that one instead.
                    // Firebase hands back a fresh credential because the SMS code is single-use.
                    val retry = e.updatedCredential ?: credential
                    auth.signInWithCredential(retry).await().user to PhoneSignInResult.SWITCHED
                }
            } else {
                auth.signInWithCredential(credential).await().user to PhoneSignInResult.SWITCHED
            }
            ensureProfile(requireNotNull(user))
            result
        } catch (e: FirebaseException) {
            throw UserFacingException(e.phoneMessage())
        }
    }

    /** Signs out; [uid] then emits a brand-new guest account. */
    fun signOut() = auth.signOut()

    private suspend fun ensureProfile(user: FirebaseUser) {
        val ref = db.collection("users").document(user.uid)
        val snapshot = ref.get().await()
        if (!snapshot.exists()) {
            ref.set(
                mapOf(
                    "displayName" to "Guest",
                    "phoneNumber" to user.phoneNumber,
                    "role" to UserProfile.ROLE_CUSTOMER,
                    "memberTier" to MemberTier.NONE.name,
                    "memberUntil" to null,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        } else if (user.phoneNumber != null && snapshot.getString("phoneNumber") != user.phoneNumber) {
            ref.update("phoneNumber", user.phoneNumber).await()
        }
    }

    private fun FirebaseException.phoneMessage(): String = when (this) {
        is FirebaseAuthInvalidCredentialsException ->
            if (errorCode == "ERROR_INVALID_PHONE_NUMBER") "That phone number doesn't look right."
            else "That code isn't right. Check the SMS and try again."
        is FirebaseTooManyRequestsException -> "Too many attempts. Please try again later."
        is FirebaseNetworkException -> "No connection. Check your internet and try again."
        else -> message ?: "Could not verify your phone number."
    }

    companion object {
        const val CODE_TIMEOUT_SECONDS = 60L
    }
}
