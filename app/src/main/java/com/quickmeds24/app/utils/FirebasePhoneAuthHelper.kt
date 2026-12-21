package com.quickmeds24.app.utils

import android.app.Activity
import android.util.Log
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthMissingActivityForRecaptchaException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit

/**
 * Firebase Phone Auth wrapper supporting:
 * - Automatic SMS retrieval / Play Integrity instant verification ([onAutoVerified])
 * - Manual 6-digit OTP entry ([verifyCode])
 * - Resend OTP using [PhoneAuthProvider.ForceResendingToken]
 */
object FirebasePhoneAuthHelper {
    private const val TAG = "QuickMedsAuth"
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }

    private var storedVerificationId: String? = null
    private var storedResendToken: PhoneAuthProvider.ForceResendingToken? = null

    fun sendOtp(
        activity: Activity,
        e164Phone: String,
        isResend: Boolean = false,
        onCodeSent: (verificationId: String) -> Unit,
        onAutoVerified: (firebaseIdToken: String, smsCode: String?) -> Unit,
        onError: (message: String) -> Unit
    ) {
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                Log.i(TAG, "Firebase Phone Auth auto-verified SMS (code=${credential.smsCode != null})")
                signInWithCredential(
                    credential = credential,
                    onSuccess = { idToken -> onAutoVerified(idToken, credential.smsCode) },
                    onError = onError
                )
            }

            override fun onVerificationFailed(e: FirebaseException) {
                Log.e(TAG, "Firebase Phone Auth failed: ${e.message}", e)
                val friendly = when (e) {
                    is FirebaseAuthInvalidCredentialsException ->
                        "Invalid phone number or Firebase app SHA fingerprint missing."
                    is FirebaseTooManyRequestsException ->
                        "Too many OTP attempts. Please try again after a few minutes."
                    is FirebaseAuthMissingActivityForRecaptchaException ->
                        "Verification requires an active screen. Please retry."
                    else -> e.localizedMessage ?: "Failed to send OTP. Check internet & SHA-1/SHA-256 in Firebase Console."
                }
                onError(friendly)
            }

            override fun onCodeSent(
                verificationId: String,
                token: PhoneAuthProvider.ForceResendingToken
            ) {
                Log.i(TAG, "Firebase OTP SMS sent (verificationId len=${verificationId.length})")
                storedVerificationId = verificationId
                storedResendToken = token
                onCodeSent(verificationId)
            }
        }

        val builder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(e164Phone)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)

        if (isResend && storedResendToken != null) {
            builder.setForceResendingToken(storedResendToken!!)
        }

        PhoneAuthProvider.verifyPhoneNumber(builder.build())
    }

    fun verifyCode(
        otpCode: String,
        verificationIdOverride: String? = null,
        onSuccess: (firebaseIdToken: String) -> Unit,
        onError: (message: String) -> Unit
    ) {
        val vId = verificationIdOverride ?: storedVerificationId
        if (vId.isNullOrBlank()) {
            onError("OTP session expired. Please request a new OTP.")
            return
        }
        val clean = otpCode.filter { it.isDigit() }
        if (clean.length != 6) {
            onError("Please enter the complete 6-digit OTP.")
            return
        }

        val credential = PhoneAuthProvider.getCredential(vId, clean)
        signInWithCredential(credential, onSuccess, onError)
    }

    private fun signInWithCredential(
        credential: PhoneAuthCredential,
        onSuccess: (firebaseIdToken: String) -> Unit,
        onError: (message: String) -> Unit
    ) {
        auth.signInWithCredential(credential)
            .addOnCompleteListener { task ->
                if (!task.isSuccessful) {
                    val ex = task.exception
                    val msg = when (ex) {
                        is FirebaseAuthInvalidCredentialsException -> "Incorrect OTP. Please try again."
                        else -> ex?.localizedMessage ?: "OTP verification failed."
                    }
                    onError(msg)
                    return@addOnCompleteListener
                }

                val user = auth.currentUser
                if (user == null) {
                    onError("Firebase sign-in returned no user.")
                    return@addOnCompleteListener
                }

                user.getIdToken(true)
                    .addOnSuccessListener { result ->
                        val token = result.token
                        if (token.isNullOrBlank()) {
                            onError("Could not obtain Firebase ID token.")
                        } else {
                            onSuccess(token)
                        }
                    }
                    .addOnFailureListener { e ->
                        onError(e.localizedMessage ?: "Failed to retrieve Firebase ID token.")
                    }
            }
    }

    fun signOut() {
        storedVerificationId = null
        storedResendToken = null
        try {
            auth.signOut()
        } catch (_: Exception) {
        }
    }
}

