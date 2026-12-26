package com.example.mssgr

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val username: String,
    val expiresAt: Long
)

data class TurnServerCredentials(
    val urls: List<String>,
    val username: String,
    val credential: String,
    val expiresAt: Long
)

class AuthRepository(context: Context) {
    companion object {
        private val refreshLock = Mutex()
        private val tokenLock = Any()
    }

    private val app = context.applicationContext
    private val preferences: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(app)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            app,
            "mosquito_auth",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private val client = OkHttpClient.Builder()
        .followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun authenticate(
        apiBaseUrl: String,
        username: String,
        password: String,
        register: Boolean
    ): AuthTokens = withContext(Dispatchers.IO) {
        require(username.length >= 4) { "Никнейм должен содержать минимум 4 символа." }
        require(password.length >= 6) { "Пароль должен содержать минимум 6 символов." }

        val path = if (register) "/api/auth/register" else "/api/auth/login"
        val payload = JSONObject()
            .put("username", username)
            .put("password", password)
        val request = Request.Builder()
            .url(apiBaseUrl.trimEnd('/') + path)
            .post(payload.toString().toRequestBody(jsonType))
            .build()

        client.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(responseText).optString("error") }.getOrNull()
                throw IOException(message?.takeIf { it.isNotBlank() } ?: "Ошибка авторизации (${response.code}).")
            }
            synchronized(tokenLock) { saveTokens(JSONObject(responseText), apiBaseUrl) }
        }
    }

    /**
     * Requests short-lived TURN credentials. The permanent Coturn shared secret
     * is never stored in the app or sent to the device.
     */
    suspend fun fetchTurnCredentials(
        apiBaseUrl: String,
        accessToken: String
    ): TurnServerCredentials = withContext(Dispatchers.IO) {
        require(accessToken.isNotBlank()) { "Нет access token для получения TURN credentials." }

        val request = Request.Builder()
            .url(apiBaseUrl.trimEnd('/') + "/api/rtc/turn")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching {
                    JSONObject(responseText).optString("detail")
                        .ifBlank { JSONObject(responseText).optString("title") }
                }.getOrNull()
                throw IOException(
                    message?.takeIf { it.isNotBlank() }
                        ?: "Не удалось получить TURN credentials (${response.code})."
                )
            }

            val json = JSONObject(responseText)
            val urlsArray = json.getJSONArray("urls")
            val urls = buildList {
                for (index in 0 until urlsArray.length()) {
                    val value = urlsArray.optString(index).trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
            if (urls.isEmpty()) throw IOException("Сервер не вернул TURN URL.")

            TurnServerCredentials(
                urls = urls,
                username = json.getString("username"),
                credential = json.getString("credential"),
                expiresAt = json.getLong("expiresAt")
            )
        }
    }

    /** Rotates the single-use refresh token. Network errors do not erase a valid saved session. */
    suspend fun refreshSession(apiBaseUrl: String): AuthTokens? = refreshLock.withLock {
        refreshOnce(apiBaseUrl)
    }

    private suspend fun refreshOnce(apiBaseUrl: String): AuthTokens? = withContext(Dispatchers.IO) {
        if (preferences.getString("server", BuildConfig.LEGACY_API_URL) != apiBaseUrl) {
            logoutLocal()
            return@withContext null
        }
        val refreshToken = preferences.getString("refresh_token", null)
            ?: return@withContext null
        val payload = JSONObject().put("refreshToken", refreshToken)
        val request = Request.Builder()
            .url(apiBaseUrl.trimEnd('/') + "/api/auth/refresh")
            .post(payload.toString().toRequestBody(jsonType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                synchronized(tokenLock) {
                    when {
                        preferences.getString("refresh_token", null) != refreshToken -> cachedTokens()
                        response.code == 401 || response.code == 400 -> {
                            logoutLocal()
                            null
                        }
                        !response.isSuccessful -> cachedTokens()
                        else -> saveTokens(JSONObject(body), apiBaseUrl)
                    }
                }
            }
        } catch (_: Exception) {
            cachedTokens()
        }
    }

    fun savedLogin() = preferences.getString("username", null)

    fun hasSavedSession(): Boolean = preferences.getString("refresh_token", null) != null

    fun logoutLocal() = synchronized(tokenLock) {
        val editor: SharedPreferences.Editor = preferences.edit()
        editor.clear()
        editor.apply()
    }

    private fun cachedTokens(): AuthTokens? {
        val access = preferences.getString("access_token", null) ?: return null
        val refresh = preferences.getString("refresh_token", null) ?: return null
        val username = preferences.getString("username", null) ?: return null
        val expiresAt = preferences.getLong("expires_at", 0L)
        // An expired access token must not hide a still-saved refresh token while offline.
        // The account remains locally available; the websocket reconnects after refresh succeeds.
        return AuthTokens(access, refresh, username, expiresAt)
    }

    private fun saveTokens(json: JSONObject, server: String): AuthTokens {
        val tokens = AuthTokens(
            accessToken = json.getString("accessToken"),
            refreshToken = json.getString("refreshToken"),
            username = json.getString("username"),
            expiresAt = json.getLong("expiresAt")
        )
        val editor: SharedPreferences.Editor = preferences.edit()
        editor.putString("server", server)
        editor.putString("access_token", tokens.accessToken)
        editor.putString("refresh_token", tokens.refreshToken)
        editor.putString("username", tokens.username)
        editor.putLong("expires_at", tokens.expiresAt)
        editor.apply()
        return tokens
    }
}
