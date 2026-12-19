package com.purerust.tube.auth

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.purerust.tube.bridge.RustCoreBridge
import com.purerust.tube.data.YouTubeAccountSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages YouTube session cookies (`SAPISID`, `HSID`, `SSID`, `SID`, `VISITOR_INFO1_LIVE`)
 * encrypted at rest with Android Keystore (`EncryptedSharedPreferences`), validates them via
 * [RustCoreBridge.parseCookies] & [RustCoreBridge.signSapisidHash], and supports 1-tap sign-out.
 */
class AccountSessionManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createEncryptedPrefs(appContext)

    private val _sessionFlow = MutableStateFlow(loadStoredSession())
    val sessionFlow: StateFlow<YouTubeAccountSession> = _sessionFlow.asStateFlow()

    val currentSession: YouTubeAccountSession
        get() = _sessionFlow.value

    /**
     * Parses, validates via Rust `SAPISIDHASH`, and encrypts YouTube session cookies.
     */
    fun saveCookies(
        rawCookieStr: String,
        accountLabel: String = "Tài khoản YouTube đã liên kết",
    ): YouTubeAccountSession {
        val parsed = RustCoreBridge.parseCookies(rawCookieStr)
        val validatedHash = if (parsed.sapisid.isNotBlank()) {
            RustCoreBridge.signSapisidHash(parsed.sapisid)
        } else {
            ""
        }
        val isValid = parsed.isAuthenticated && validatedHash.startsWith("SAPISIDHASH ")

        val session = parsed.copy(
            isAuthenticated = isValid,
            accountLabel = if (isValid) accountLabel else "Cookie chưa hợp lệ (thiếu SAPISID)",
            watchHistorySyncEnabled = _sessionFlow.value.watchHistorySyncEnabled,
        )

        if (isValid) {
            prefs.edit()
                .putString(KEY_RAW_COOKIE, session.rawCookieHeader)
                .putString(KEY_SAPISID, session.sapisid)
                .putString(KEY_HSID, session.hsid)
                .putString(KEY_SSID, session.ssid)
                .putString(KEY_SID, session.sid)
                .putString(KEY_APISID, session.apisid)
                .putString(KEY_VISITOR_INFO, session.visitorInfo)
                .putString(KEY_LOGIN_INFO, session.loginInfo)
                .putInt(KEY_AUTH_USER_INDEX, session.authUserIndex)
                .putString(KEY_ACCOUNT_LABEL, session.accountLabel)
                .putBoolean(KEY_WATCH_HISTORY_SYNC, session.watchHistorySyncEnabled)
                .apply()
        }

        _sessionFlow.value = session
        return session
    }

    /**
     * Imports a raw `Cookie` header pasted manually by the user.
     */
    fun importManualCookies(rawCookieInput: String): Result<YouTubeAccountSession> {
        val trimmed = rawCookieInput
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()
            .removePrefix("Cookie:")
            .removePrefix("cookie:")
            .trim()

        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng dán chuỗi Cookie hợp lệ"))
        }

        val session = saveCookies(trimmed, accountLabel = "YouTube (Nhập Cookie thủ công)")
        return if (session.isAuthenticated) {
            Result.success(session)
        } else {
            Result.failure(
                IllegalArgumentException("Không tìm thấy SAPISID hoặc __Secure-3PAPISID trong chuỗi Cookie"),
            )
        }
    }

    /**
     * Generates a fresh RFC 3174 SHA-1 `SAPISIDHASH` Authorization header for InnerTube requests.
     */
    fun generateAuthHeader(origin: String = "https://www.youtube.com"): String? {
        val session = _sessionFlow.value
        if (!session.isAuthenticated || session.sapisid.isBlank()) return null
        return RustCoreBridge.signSapisidHash(session.sapisid, origin)
    }

    /**
     * Verifies cryptographic `SAPISIDHASH` signing on the current session (for diagnostics).
     */
    fun verifySessionSignature(): Pair<Boolean, String> {
        val session = _sessionFlow.value
        if (!session.isAuthenticated || session.sapisid.isBlank()) {
            return false to "Chưa có SAPISID để ký"
        }
        val header = RustCoreBridge.signSapisidHash(session.sapisid)
        val ok = header.startsWith("SAPISIDHASH ") && header.substringAfter("_").length == 40
        return ok to header
    }

    fun setWatchHistorySyncEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WATCH_HISTORY_SYNC, enabled).apply()
        _sessionFlow.value = _sessionFlow.value.copy(watchHistorySyncEnabled = enabled)
    }

    fun updateProfileInfo(accountName: String, accountEmail: String, avatarUrl: String) {
        prefs.edit()
            .putString(KEY_ACCOUNT_LABEL, accountName)
            .putString(KEY_ACCOUNT_EMAIL, accountEmail)
            .putString(KEY_ACCOUNT_AVATAR, avatarUrl)
            .apply()
        _sessionFlow.value = _sessionFlow.value.copy(
            accountLabel = accountName.ifBlank { _sessionFlow.value.accountLabel },
            accountEmail = accountEmail,
            accountAvatarUrl = avatarUrl,
        )
    }

    /**
     * 1-tap sign-out clearing both Keystore-encrypted preferences and WebView [CookieManager].
     */
    fun signOut() {
        prefs.edit().clear().apply()
        runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
        }.onFailure {
            Log.w(TAG, "Unable to clear WebView CookieManager", it)
        }
        _sessionFlow.value = YouTubeAccountSession()
    }

    private fun loadStoredSession(): YouTubeAccountSession {
        val raw = prefs.getString(KEY_RAW_COOKIE, "").orEmpty()
        val syncEnabled = prefs.getBoolean(KEY_WATCH_HISTORY_SYNC, true)
        if (raw.isBlank()) {
            return YouTubeAccountSession(watchHistorySyncEnabled = syncEnabled)
        }
        val parsed = RustCoreBridge.parseCookies(raw)
        val label = prefs.getString(KEY_ACCOUNT_LABEL, "Tài khoản YouTube")
            ?: "Tài khoản YouTube"
        val email = prefs.getString(KEY_ACCOUNT_EMAIL, "").orEmpty()
        val avatar = prefs.getString(KEY_ACCOUNT_AVATAR, "").orEmpty()
        return parsed.copy(
            accountLabel = if (parsed.isAuthenticated) label else "Chưa liên kết tài khoản",
            accountEmail = email,
            accountAvatarUrl = avatar,
            watchHistorySyncEnabled = syncEnabled,
        )
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse { err ->
            Log.w(TAG, "EncryptedSharedPreferences unavailable, using private SharedPreferences", err)
            context.getSharedPreferences(PREFS_FILE_NAME + "_fallback", Context.MODE_PRIVATE)
        }
    }

    companion object {
        private const val TAG = "AccountSessionManager"
        private const val PREFS_FILE_NAME = "purerust_youtube_secure_session"

        private const val KEY_RAW_COOKIE = "raw_cookie"
        private const val KEY_SAPISID = "sapisid"
        private const val KEY_HSID = "hsid"
        private const val KEY_SSID = "ssid"
        private const val KEY_SID = "sid"
        private const val KEY_APISID = "apisid"
        private const val KEY_VISITOR_INFO = "visitor_info"
        private const val KEY_LOGIN_INFO = "login_info"
        private const val KEY_AUTH_USER_INDEX = "auth_user_index"
        private const val KEY_ACCOUNT_LABEL = "account_label"
        private const val KEY_ACCOUNT_EMAIL = "account_email"
        private const val KEY_ACCOUNT_AVATAR = "account_avatar"
        private const val KEY_WATCH_HISTORY_SYNC = "watch_history_sync"

        @Volatile
        private var instance: AccountSessionManager? = null

        fun getInstance(context: Context): AccountSessionManager =
            instance ?: synchronized(this) {
                instance ?: AccountSessionManager(context).also { instance = it }
            }
    }
}
