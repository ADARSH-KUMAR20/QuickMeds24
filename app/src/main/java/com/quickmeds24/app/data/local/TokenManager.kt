package com.quickmeds24.app.data.local

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Hardware Keystore-backed EncryptedSharedPreferences for JWT Access Token & Refresh Token.
 * Automatically notifies UI via [sessionExpiredEvents] when a refresh token is rejected/expired.
 */
object TokenManager {
    private const val TAG = "QuickMedsAuth"
    private const val PREFS_FILE = "quickmeds_secure_auth"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_ACCESS_EXPIRES_AT = "access_expires_at_ms"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_USER_PHONE = "user_phone"
    private const val KEY_USER_NAME = "user_name"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _sessionExpiredEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sessionExpiredEvents: SharedFlow<Unit> = _sessionExpiredEvents.asSharedFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val appContext = context.applicationContext
        prefs = try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.w(TAG, "EncryptedSharedPreferences fallback to MODE_PRIVATE: ${e.message}")
            appContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        }
    }

    var accessToken: String?
        get() = prefs?.getString(KEY_ACCESS_TOKEN, null)
        private set(value) {
            prefs?.edit()?.putString(KEY_ACCESS_TOKEN, value)?.apply()
        }

    var refreshToken: String?
        get() = prefs?.getString(KEY_REFRESH_TOKEN, null)
        private set(value) {
            prefs?.edit()?.putString(KEY_REFRESH_TOKEN, value)?.apply()
        }

    var accessExpiresAtMs: Long
        get() = prefs?.getLong(KEY_ACCESS_EXPIRES_AT, 0L) ?: 0L
        private set(value) {
            prefs?.edit()?.putLong(KEY_ACCESS_EXPIRES_AT, value)?.apply()
        }

    var userId: String?
        get() = prefs?.getString(KEY_USER_ID, null)
        private set(value) {
            prefs?.edit()?.putString(KEY_USER_ID, value)?.apply()
        }

    var userPhone: String?
        get() = prefs?.getString(KEY_USER_PHONE, null)
        private set(value) {
            prefs?.edit()?.putString(KEY_USER_PHONE, value)?.apply()
        }

    var userName: String?
        get() = prefs?.getString(KEY_USER_NAME, null)
        private set(value) {
            prefs?.edit()?.putString(KEY_USER_NAME, value)?.apply()
        }

    fun saveSession(
        accessToken: String,
        refreshToken: String,
        expiresInSeconds: Long,
        userId: String,
        userPhone: String?,
        userName: String?
    ) {
        val expiresAt = System.currentTimeMillis() + (expiresInSeconds * 1000L)
        prefs?.edit()
            ?.putString(KEY_ACCESS_TOKEN, accessToken)
            ?.putString(KEY_REFRESH_TOKEN, refreshToken)
            ?.putLong(KEY_ACCESS_EXPIRES_AT, expiresAt)
            ?.putString(KEY_USER_ID, userId)
            ?.putString(KEY_USER_PHONE, userPhone)
            ?.putString(KEY_USER_NAME, userName)
            ?.apply()
    }

    fun hasValidSession(): Boolean = !refreshToken.isNullOrBlank() && !userId.isNullOrBlank()

    fun isAccessTokenExpiringSoon(): Boolean =
        accessToken.isNullOrBlank() || System.currentTimeMillis() >= (accessExpiresAtMs - 30_000L)

    fun clearSession(notifyExpired: Boolean = false) {
        prefs?.edit()?.clear()?.apply()
        if (notifyExpired) {
            _sessionExpiredEvents.tryEmit(Unit)
        }
    }
}

