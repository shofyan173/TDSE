package com.shofyan173.tdse.telegram

import android.content.Context
import android.os.Build
import android.util.Base64
import org.drinkless.tdlib.JsonClient
import org.json.JSONObject
import com.shofyan173.tdse.security.SecretVault
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Minimal single-account TDLib JSON-JNI bridge.
 *
 * JsonClient.java and libtdjsonjava.so are generated from the pinned official
 * TDLib source during the Android CI build. This class never logs request data.
 */
class TdlibEngine(
    context: Context,
    private val apiId: Int,
    private val apiHash: String,
    private val listener: Listener
) {
    interface Listener {
        fun onAuthorizationState(state: String)
        fun onReady()
        fun onError(message: String)
        fun onClosed()
    }

    private val appContext = context.applicationContext
    private val vault = SecretVault(appContext)
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)
    private val requestCounter = java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var clientId: Int = -1

    fun start() {
        require(apiId > 0) { "Telegram API ID tidak valid" }
        require(apiHash.isNotBlank()) { "Telegram API hash belum diisi" }
        if (!running.compareAndSet(false, true)) return

        clientId = JsonClient.createClientId()
        send(JSONObject().put("@type", "getAuthorizationState"))
        executor.execute {
            try {
                while (running.get()) {
                    val raw = JsonClient.receive(1.0) ?: continue
                    val update = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                    handle(update)
                }
            } catch (error: Throwable) {
                if (running.get()) listener.onError("Mesin Telegram berhenti: ${error.javaClass.simpleName}")
            }
        }
    }

    fun submitPhoneNumber(phoneNumber: String) {
        require(phoneNumber.matches(Regex("^\\+[1-9][0-9]{5,14}$"))) {
            "Gunakan nomor internasional, contoh +628123456789"
        }
        send(JSONObject().put("@type", "setAuthenticationPhoneNumber")
            .put("phone_number", phoneNumber))
    }

    fun submitCode(code: String) {
        require(code.matches(Regex("^[0-9]{3,10}$"))) { "Kode Telegram tidak valid" }
        send(JSONObject().put("@type", "checkAuthenticationCode").put("code", code))
    }

    fun submitPassword(password: String) {
        require(password.isNotBlank()) { "Password 2 langkah tidak boleh kosong" }
        send(JSONObject().put("@type", "checkAuthenticationPassword").put("password", password))
    }

    fun requestChats(limit: Int = 50) {
        send(JSONObject().put("@type", "loadChats")
            .put("chat_list", JSONObject().put("@type", "chatListMain"))
            .put("limit", limit.coerceIn(1, 100)))
    }

    fun requestChatHistory(chatId: Long, fromMessageId: Long = 0, limit: Int = 50) {
        send(JSONObject().put("@type", "getChatHistory")
            .put("chat_id", chatId)
            .put("from_message_id", fromMessageId)
            .put("offset", 0)
            .put("limit", limit.coerceIn(1, 100))
            .put("only_local", false))
    }

    fun downloadFile(fileId: Int) {
        send(JSONObject().put("@type", "downloadFile")
            .put("file_id", fileId)
            .put("priority", 16)
            .put("offset", 0)
            .put("limit", 0)
            .put("synchronous", false))
    }

    fun close() {
        if (running.get()) {
            send(JSONObject().put("@type", "close"))
            running.set(false)
        }
        executor.shutdown()
    }

    private fun handle(update: JSONObject) {
        when (update.optString("@type")) {
            "updateAuthorizationState" -> {
                val state = update.optJSONObject("authorization_state") ?: return
                val type = state.optString("@type")
                listener.onAuthorizationState(type)
                when (type) {
                    "authorizationStateWaitTdlibParameters" -> configureDatabase()
                    "authorizationStateReady" -> listener.onReady()
                    "authorizationStateClosed" -> listener.onClosed()
                }
            }
            "error" -> {
                val message = update.optString("message", "Permintaan Telegram gagal")
                listener.onError(message.take(300))
            }
        }
    }

    private fun configureDatabase() {
        val databaseKey = vault.getOrCreateDatabaseKey()
        val databaseDirectory = appContext.getDir("telegram-db", Context.MODE_PRIVATE).absolutePath
        val filesDirectory = appContext.getDir("telegram-files", Context.MODE_PRIVATE).absolutePath
        val request = JSONObject()
            .put("@type", "setTdlibParameters")
            .put("use_test_dc", false)
            .put("database_directory", databaseDirectory)
            .put("files_directory", filesDirectory)
            .put("database_encryption_key", databaseKey)
            .put("use_file_database", true)
            .put("use_chat_info_database", true)
            .put("use_message_database", true)
            .put("use_secret_chats", false)
            .put("api_id", apiId)
            .put("api_hash", apiHash)
            .put("system_language_code", Locale.getDefault().toLanguageTag().ifBlank { "en" })
            .put("device_model", Build.MODEL ?: "Android")
            .put("system_version", Build.VERSION.RELEASE ?: "")
            .put("application_version", "1.0.0")
        send(request)
    }

    private fun send(request: JSONObject) {
        check(clientId >= 0) { "Mesin Telegram belum dimulai" }
        request.put("@extra", requestCounter.incrementAndGet())
        JsonClient.send(clientId, request.toString())
    }
}

/** Stores TDLib's random database key only inside the Android Keystore-backed vault. */
private fun SecretVault.getOrCreateDatabaseKey(): String {
    get("tdlib.database_key")?.let { return it }
    val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
    val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
    put("tdlib.database_key", encoded)
    bytes.fill(0)
    return encoded
}
