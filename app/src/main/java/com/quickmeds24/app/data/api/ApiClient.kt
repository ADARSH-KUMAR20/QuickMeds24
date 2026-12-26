package com.quickmeds24.app.data.api

import android.util.Log
import com.google.gson.Gson
import com.quickmeds24.app.BuildConfig
import com.quickmeds24.app.data.local.TokenManager
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object ApiClient {
    private const val TAG = "QuickMedsAuth"
    private val gson = Gson()
    private val refreshLock = Any()

    // Dedicated client WITHOUT Authenticator to avoid infinite refresh recursion
    private val bareClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    private val authInterceptor = Interceptor { chain ->
        val original = chain.request()
        val path = original.url.encodedPath
        val isPublicAuthCall = path.endsWith("/auth/firebase-phone") ||
            path.endsWith("/auth/email/send-otp") ||
            path.endsWith("/auth/email/verify-otp") ||
            path.endsWith("/auth/refresh") ||
            path.endsWith("/auth/logout")

        val token = if (!isPublicAuthCall) TokenManager.accessToken else null
        val request = if (!token.isNullOrBlank()) {
            original.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }
        chain.proceed(request)
    }

    private val tokenAuthenticator = Authenticator { _: Route?, response: Response ->
        val path = response.request.url.encodedPath
        if (path.endsWith("/auth/firebase-phone") ||
            path.endsWith("/auth/email/send-otp") ||
            path.endsWith("/auth/email/verify-otp") ||
            path.endsWith("/auth/refresh")
        ) {
            return@Authenticator null
        }

        // Guard against retry loops
        if (responseCount(response) >= 2) {
            TokenManager.clearSession(notifyExpired = true)
            return@Authenticator null
        }

        synchronized(refreshLock) {
            val currentAccess = TokenManager.accessToken
            val failedHeader = response.request.header("Authorization")

            // Another concurrent request already refreshed the token — retry immediately
            if (!currentAccess.isNullOrBlank() && failedHeader != "Bearer $currentAccess") {
                return@Authenticator response.request.newBuilder()
                    .header("Authorization", "Bearer $currentAccess")
                    .build()
            }

            val refreshToken = TokenManager.refreshToken
            if (refreshToken.isNullOrBlank()) {
                TokenManager.clearSession(notifyExpired = true)
                return@Authenticator null
            }

            val newTokens = performSyncRefresh(refreshToken)
            if (newTokens == null) {
                Log.w(TAG, "Refresh token rejected/expired; clearing session.")
                TokenManager.clearSession(notifyExpired = true)
                return@Authenticator null
            }

            TokenManager.saveSession(
                accessToken = newTokens.accessToken,
                refreshToken = newTokens.refreshToken,
                expiresInSeconds = newTokens.expiresInSeconds,
                userId = newTokens.user.id,
                userPhone = newTokens.user.phone,
                userName = newTokens.user.fullName
            )

            return@Authenticator response.request.newBuilder()
                .header("Authorization", "Bearer ${newTokens.accessToken}")
                .build()
        }
    }

    private fun performSyncRefresh(refreshToken: String): AuthTokensResponseDto? {
        return try {
            val payload = gson.toJson(RefreshTokenRequestDto(refreshToken = refreshToken))
            val req = Request.Builder()
                .url("${ApiConfig.apiBaseUrl}api/v1/auth/refresh")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            bareClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = res.body?.string() ?: return null
                gson.fromJson(body, AuthTokensResponseDto::class.java)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Sync refresh failed: ${e.message}")
            null
        }
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }

    private val okHttpClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }
        OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .authenticator(tokenAuthenticator)
            .addInterceptor(logging)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    val retrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(ApiConfig.apiBaseUrl)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    val nearbyPharmaciesApi: NearbyPharmaciesApi by lazy {
        retrofit.create(NearbyPharmaciesApi::class.java)
    }
}
