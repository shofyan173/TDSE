package com.shofyan173.tdse.telegram

import android.content.Context
import android.os.Build
import android.util.Base64
import org.drinkless.tdlib.JsonClient
import org.json.JSONArray
import org.json.JSONObject
import com.shofyan173.tdse.security.SecretVault
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class RemoteFile(
    val fileId: Int,
    val messageId: Long,
    val fileName: String,
    val sizeBytes: Long,
    val mediaType: String,
    val thumbnailFileId: Int? = null,
    val dateUnix: Long = 0L,
    val caption: String = "",
    val thumbnailPath: String? = null,
    val chatId: Long = 0L
)

/**
 * Single-account TDLib JSON-JNI bridge. The native library and Java binding are
 * generated from the pinned official TDLib source during CI.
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
        fun onSavedMessagesReady(chatId: Long)
        fun onRemoteFiles(files: List<RemoteFile>)
        fun onHistoryPage(oldestMessageId: Long, hasMore: Boolean)
        fun onFileProgress(fileId: Int, downloaded: Long, total: Long, localPath: String?)
        fun onUploadProgress(localPath: String, uploaded: Long, total: Long)
        fun onUploadCompleted(fileId: Int, localPath: String?)
        fun onUploadMessageSent(localPath: String, messageId: Long, chatId: Long)
        fun onUploadFailed(localPath: String, message: String)
        fun onDownloadFailed(fileId: Int, message: String)
        fun onMessagesDeleted(messageIds: List<Long>)
        fun onError(message: String)
        fun onClosed()
    }

    private val appContext = context.applicationContext
    private val vault = SecretVault(appContext)
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)
    private val parametersSent = AtomicBoolean(false)
    private val readyHandled = AtomicBoolean(false)
    private val requestCounter = AtomicLong(0)
    private val closedLatch = CountDownLatch(1)
    @Volatile private var clientId: Int = -1
    @Volatile private var selfUserId: Long = 0
    @Volatile private var savedMessagesChatId: Long = 0
    @Volatile private var getMeRequestId: Long = -1
    @Volatile private var getChatRequestId: Long = -1
    @Volatile private var historyRequestId: Long = -1
    @Volatile private var historyRequestFromId: Long = 0
    @Volatile private var deleteRequestId: Long = -1
    @Volatile private var deleteMessageIds: List<Long> = emptyList()
    private val uploadRequestPaths = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val uploadFilePaths = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val downloadRequestFiles = java.util.concurrent.ConcurrentHashMap<Long, Int>()
    private val pendingChannelCreates = java.util.concurrent.ConcurrentHashMap<Long, (Long?, String?) -> Unit>()
    private val pendingMessageTransfers = java.util.concurrent.ConcurrentHashMap<Long, (Boolean, String?) -> Unit>()
    private val pendingMessageTransferCounts = java.util.concurrent.ConcurrentHashMap<Long, Int>()
    private val pendingMoveDeletes = java.util.concurrent.ConcurrentHashMap<Long, (Boolean, String?) -> Unit>()
    private val pendingDeleteCallbacks = java.util.concurrent.ConcurrentHashMap<Long, (Boolean, String?) -> Unit>()
    private data class GlobalSearchBatch(
        val query: String,
        val remainingChats: java.util.concurrent.atomic.AtomicInteger,
        val results: MutableList<RemoteFile> = java.util.Collections.synchronizedList(mutableListOf()),
        val errors: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf()),
        val callback: (List<RemoteFile>, String?) -> Unit
    )
    private data class GlobalSearchRequest(
        val batch: GlobalSearchBatch,
        val chatId: Long,
        val fromMessageId: Long,
        val pagesLeft: Int
    )
    private val pendingGlobalSearches = java.util.concurrent.ConcurrentHashMap<Long, GlobalSearchRequest>()
    private data class ManifestLoadState(
        val chatId: Long,
        val callback: (Map<String, Long>, String?) -> Unit,
        val messages: JSONArray = JSONArray(),
        var fromMessageId: Long = 0L,
        var pagesLeft: Int = 50
    )
    private val pendingManifestLoads = java.util.concurrent.ConcurrentHashMap<Long, ManifestLoadState>()
    private val pendingManifestSends = java.util.concurrent.ConcurrentHashMap<Long, (Boolean, String?) -> Unit>()
    private val folderChannelChatIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    fun start() {
        require(apiId > 0) { "Telegram API ID tidak valid" }
        require(apiHash.isNotBlank()) { "Telegram API hash belum diisi" }
        if (!running.compareAndSet(false, true)) return
        JsonClient.execute(JSONObject().put("@type", "setLogVerbosityLevel")
            .put("new_verbosity_level", 0).toString())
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
            .put("phone_number", phoneNumber)
            .put("settings", JSONObject.NULL))
    }

    fun submitEmailAddress(email: String) {
        require(android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) { "Alamat email tidak valid" }
        send(JSONObject().put("@type", "setAuthenticationEmailAddress")
            .put("email_address", email.trim()))
    }

    fun submitEmailCode(code: String) {
        require(code.isNotBlank()) { "Kode email tidak boleh kosong" }
        val codeObject = JSONObject().put("@type", "emailAddressAuthenticationCode").put("code", code.trim())
        send(JSONObject().put("@type", "checkAuthenticationEmailCode").put("code", codeObject))
    }

    fun registerUser(firstName: String, lastName: String) {
        require(firstName.trim().length in 1..64) { "Nama depan harus 1–64 karakter" }
        require(lastName.trim().length <= 64) { "Nama belakang terlalu panjang" }
        send(JSONObject().put("@type", "registerUser")
            .put("first_name", firstName.trim())
            .put("last_name", lastName.trim())
            .put("disable_notification", false))
    }

    fun submitCode(code: String) {
        require(code.matches(Regex("^[0-9]{3,10}$"))) { "Kode Telegram tidak valid" }
        send(JSONObject().put("@type", "checkAuthenticationCode").put("code", code))
    }

    fun submitPassword(password: String) {
        require(password.isNotBlank()) { "Password 2 langkah tidak boleh kosong" }
        send(JSONObject().put("@type", "checkAuthenticationPassword").put("password", password))
    }

    fun requestChatHistory(chatId: Long, fromMessageId: Long = 0, limit: Int = 100) {
        historyRequestFromId = fromMessageId
        send(JSONObject().put("@type", "getChatHistory")
            .put("chat_id", chatId)
            .put("from_message_id", fromMessageId)
            .put("offset", 0)
            .put("limit", limit.coerceIn(1, 100))
            .put("only_local", false))
    }

    /** Search up to 500 recent messages in Saved Messages and every known TDSE folder channel. */
    fun searchStorageFiles(query: String, chatIds: Collection<Long>, callback: (List<RemoteFile>, String?) -> Unit) {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotEmpty()) { "Masukkan nama file yang ingin dicari." }
        val chats = chatIds.filter { it != 0L }.distinct()
        require(chats.isNotEmpty()) { "Belum ada lokasi penyimpanan Telegram yang tersedia." }
        val batch = GlobalSearchBatch(cleanQuery, java.util.concurrent.atomic.AtomicInteger(chats.size), callback = callback)
        // Search up to 5,000 recent messages per storage chat; older items remain
        // reachable through the folder's normal history pagination.
        chats.forEach { chatId -> sendGlobalSearchPage(batch, chatId, 0L, 50) }
    }

    private fun sendGlobalSearchPage(batch: GlobalSearchBatch, chatId: Long, fromMessageId: Long, pagesLeft: Int) {
        val requestId = requestCounter.incrementAndGet()
        pendingGlobalSearches[requestId] = GlobalSearchRequest(batch, chatId, fromMessageId, pagesLeft)
        val request = JSONObject().put("@type", "getChatHistory")
            .put("chat_id", chatId).put("from_message_id", fromMessageId).put("offset", 0)
            .put("limit", 100).put("only_local", false).put("@extra", requestId)
        try {
            JsonClient.send(clientId, request.toString())
        } catch (error: Throwable) {
            pendingGlobalSearches.remove(requestId)
            completeGlobalSearchChat(batch, error.message ?: "Gagal mencari di chat $chatId")
        }
    }

    private fun completeGlobalSearchChat(batch: GlobalSearchBatch, error: String? = null) {
        if (error != null) batch.errors.add(error)
        if (batch.remainingChats.decrementAndGet() == 0) {
            batch.callback(
                batch.results.distinctBy { it.chatId to it.messageId }.sortedByDescending { it.dateUnix },
                batch.errors.firstOrNull()
            )
        }
    }

    private fun handleGlobalSearchPage(request: GlobalSearchRequest, messages: JSONArray?) {
        val page = extractFiles(messages)
        request.batch.results.addAll(page.filter { it.fileName.contains(request.batch.query, ignoreCase = true) })
        val count = messages?.length() ?: 0
        val oldestId = if (count > 0) messages?.optJSONObject(count - 1)?.optLong("id") ?: 0L else 0L
        val hasMore = count == 100 && oldestId != 0L && oldestId != request.fromMessageId
        if (hasMore && request.pagesLeft > 1) {
            sendGlobalSearchPage(request.batch, request.chatId, oldestId, request.pagesLeft - 1)
        } else {
            completeGlobalSearchChat(request.batch)
        }
    }

    fun downloadFile(fileId: Int) {
        val requestId = send(JSONObject().put("@type", "downloadFile")
            .put("file_id", fileId)
            .put("priority", 16)
            .put("offset", 0)
            .put("limit", 0)
            .put("synchronous", false))
        downloadRequestFiles[requestId] = fileId
    }

    fun cancelDownload(fileId: Int, onlyIfPending: Boolean = false) {
        require(fileId > 0) { "ID file Telegram tidak valid" }
        send(JSONObject().put("@type", "cancelDownloadFile")
            .put("file_id", fileId)
            .put("only_if_pending", onlyIfPending))
        downloadRequestFiles.entries.removeIf { it.value == fileId }
    }

    fun deleteMessages(chatId: Long, messageIds: List<Long>, callback: ((Boolean, String?) -> Unit)? = null) {
        require(chatId != 0L) { "Chat Telegram tidak valid" }
        val validIds = messageIds.filter { it != 0L }.distinct()
        require(validIds.isNotEmpty()) { "Pilih setidaknya satu file" }
        val requestId = requestCounter.incrementAndGet()
        deleteMessageIds = validIds
        deleteRequestId = requestId
        if (callback != null) pendingDeleteCallbacks[requestId] = callback
        val request = JSONObject()
            .put("@type", "deleteMessages")
            .put("chat_id", chatId)
            .put("message_ids", JSONArray(validIds))
            .put("revoke", true)
            .put("@extra", requestId)
        try {
            JsonClient.send(clientId, request.toString())
        } catch (error: Throwable) {
            pendingDeleteCallbacks.remove(requestId)
            if (deleteRequestId == requestId) {
                deleteRequestId = -1
                deleteMessageIds = emptyList()
            }
            callback?.invoke(false, error.message ?: "Penghapusan gagal dimulai")
            if (callback == null) throw error
        }
    }

    fun transferMessages(fromChatId: Long, toChatId: Long, messageIds: List<Long>, move: Boolean, callback: (Boolean, String?) -> Unit) {
        require(fromChatId != 0L && toChatId != 0L) { "Lokasi Telegram tidak valid" }
        require(fromChatId != toChatId) { "Pilih folder tujuan yang berbeda" }
        val ids = messageIds.filter { it > 0L }.distinct().sorted()
        require(ids.isNotEmpty()) { "Pilih setidaknya satu file" }
        val requestId = requestCounter.incrementAndGet()
        pendingMessageTransferCounts[requestId] = ids.size
        pendingMessageTransfers[requestId] = { success, error ->
            if (success && move) {
                runCatching {
                    val deleteId = requestCounter.incrementAndGet()
                    pendingMoveDeletes[deleteId] = callback
                    val deleteRequest = JSONObject()
                        .put("@type", "deleteMessages")
                        .put("chat_id", fromChatId)
                        .put("message_ids", JSONArray(ids))
                        .put("revoke", true)
                        .put("@extra", deleteId)
                    JsonClient.send(clientId, deleteRequest.toString())
                }.onFailure { error ->
                    pendingMoveDeletes.entries.removeIf { it.value === callback }
                    callback(false, error.message ?: "Salinan berhasil, tetapi file asal gagal dihapus")
                }
            } else callback(success, error)
        }
        val request = JSONObject()
            .put("@type", "forwardMessages")
            .put("chat_id", toChatId)
            .put("topic_id", JSONObject.NULL)
            .put("from_chat_id", fromChatId)
            .put("message_ids", JSONArray(ids))
            .put("options", JSONObject.NULL)
            .put("send_copy", true)
            .put("remove_caption", false)
            .put("@extra", requestId)
        try {
            JsonClient.send(clientId, request.toString())
        } catch (error: Throwable) {
            pendingMessageTransfers.remove(requestId)
            callback(false, error.message ?: "Operasi file gagal dimulai")
        }
    }

    fun registerFolderChannels(chatIds: Collection<Long>) { folderChannelChatIds.addAll(chatIds.filter { it != 0L }) }

    /** Store folder paths and Telegram Chat IDs as a versioned index in Saved Messages. */
    fun saveDriveManifest(chatId: Long, folders: Map<String, Long>, callback: (Boolean, String?) -> Unit) {
        require(chatId != 0L) { "Saved Messages belum siap" }
        val entries = JSONArray()
        folders.toSortedMap().forEach { (path, id) ->
            if (path.isNotBlank() && id != 0L) entries.put(JSONObject().put("path", path).put("chat_id", id))
        }
        val payload = JSONObject().put("version", 1).put("updated_at", System.currentTimeMillis())
            .put("folders", entries).toString()
        val encoded = Base64.encodeToString(payload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val chunks = encoded.chunked(2400)
        require(chunks.size <= 90) { "Indeks folder terlalu besar untuk satu versi." }
        sendManifestChunk(chatId, java.util.UUID.randomUUID().toString(), chunks, 0, callback)
    }

    private fun sendManifestChunk(chatId: Long, generation: String, chunks: List<String>, index: Int,
        callback: (Boolean, String?) -> Unit) {
        if (index >= chunks.size) { callback(true, null); return }
        val markerText = "TDSE_DRIVE_INDEX_V1|${generation}|${index}|${chunks.size}|${chunks[index]}"
        val formattedText = JSONObject().put("@type", "formattedText").put("text", markerText).put("entities", JSONArray())
        val content = JSONObject().put("@type", "inputMessageText").put("text", formattedText)
            .put("link_preview_options", JSONObject.NULL).put("clear_draft", false)
        val requestId = requestCounter.incrementAndGet()
        pendingManifestSends[requestId] = { success, error ->
            if (!success) callback(false, error) else sendManifestChunk(chatId, generation, chunks, index + 1, callback)
        }
        val request = JSONObject().put("@type", "sendMessage").put("chat_id", chatId)
            .put("topic_id", JSONObject.NULL).put("reply_to", JSONObject.NULL).put("options", JSONObject.NULL)
            .put("reply_markup", JSONObject.NULL).put("input_message_content", content).put("@extra", requestId)
        try { JsonClient.send(clientId, request.toString()) }
        catch (error: Throwable) {
            pendingManifestSends.remove(requestId)
            callback(false, error.message ?: "Gagal mengirim indeks folder")
        }
    }

    /** Scan a bounded Saved Messages window so the newest complete manifest wins. */
    fun loadDriveManifest(chatId: Long, callback: (Map<String, Long>, String?) -> Unit) {
        require(chatId != 0L) { "Saved Messages belum siap" }
        requestManifestPage(ManifestLoadState(chatId = chatId, callback = callback))
    }

    private fun requestManifestPage(state: ManifestLoadState) {
        if (state.pagesLeft <= 0) {
            state.callback(parseDriveManifest(state.messages), "Batas pemulihan indeks tercapai (5.000 pesan).")
            return
        }
        val requestId = requestCounter.incrementAndGet()
        pendingManifestLoads[requestId] = state
        val request = JSONObject().put("@type", "getChatHistory").put("chat_id", state.chatId)
            .put("from_message_id", state.fromMessageId).put("offset", 0).put("limit", 100)
            .put("only_local", false).put("@extra", requestId)
        try { JsonClient.send(clientId, request.toString()) }
        catch (error: Throwable) {
            pendingManifestLoads.remove(requestId)
            state.callback(parseDriveManifest(state.messages), error.message ?: "Gagal membaca indeks folder")
        }
    }

    private fun handleManifestPage(state: ManifestLoadState, page: JSONArray?) {
        val count = page?.length() ?: 0
        if (page != null) for (i in 0 until page.length()) {
            page.optJSONObject(i)?.let { state.messages.put(it) }
        }
        val oldestId = if (count > 0) page?.optJSONObject(count - 1)?.optLong("id") ?: 0L else 0L
        if (count < 100 || oldestId == 0L || oldestId == state.fromMessageId) {
            state.callback(parseDriveManifest(state.messages), null)
            return
        }
        if (state.pagesLeft <= 1) {
            state.callback(parseDriveManifest(state.messages), "Batas pemulihan indeks tercapai (5.000 pesan).")
            return
        }
        state.fromMessageId = oldestId
        state.pagesLeft--
        requestManifestPage(state)
    }

    private fun parseDriveManifest(messages: JSONArray?): Map<String, Long> {
        if (messages == null) return emptyMap()
        data class ChunkSet(val count: Int, val parts: MutableMap<Int, String>)
        val sets = linkedMapOf<String, ChunkSet>()
        for (i in 0 until messages.length()) {
            val message = messages.optJSONObject(i) ?: continue
            val content = message.optJSONObject("content") ?: continue
            if (content.optString("@type") != "messageText") continue
            val body = content.optJSONObject("text")?.optString("text").orEmpty()
            if (!body.startsWith("TDSE_DRIVE_INDEX_V1|")) continue
            val fields = body.split('|', limit = 5)
            if (fields.size != 5) continue
            val generation = fields[1]
            val index = fields[2].toIntOrNull() ?: continue
            val count = fields[3].toIntOrNull() ?: continue
            if (generation.isBlank() || count !in 1..90 || index !in 0 until count) continue
            val set = sets.getOrPut(generation) { ChunkSet(count, linkedMapOf()) }
            if (set.count == count) set.parts.putIfAbsent(index, fields[4])
        }
        var newestTimestamp = Long.MIN_VALUE
        var newestManifest: Map<String, Long> = emptyMap()
        for (set in sets.values) {
            if (set.parts.size != set.count) continue
            val encoded = (0 until set.count).joinToString("") { set.parts[it].orEmpty() }
            val jsonText = runCatching { String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8) }.getOrNull() ?: continue
            val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: continue
            if (json.optInt("version") != 1) continue
            val folders = json.optJSONArray("folders") ?: continue
            val timestamp = json.optLong("updated_at", 0L)
            if (timestamp < newestTimestamp) continue
            val restored = linkedMapOf<String, Long>()
            for (i in 0 until folders.length()) {
                val entry = folders.optJSONObject(i) ?: continue
                val path = entry.optString("path").trim()
                val id = entry.optLong("chat_id")
                if (path.isNotBlank() && id != 0L) restored[path] = id
            }
            newestTimestamp = timestamp
            newestManifest = restored
        }
        return newestManifest
    }

    private fun isStorageChat(chatId: Long): Boolean = chatId == savedMessagesChatId || folderChannelChatIds.contains(chatId)

    /** Create a private Telegram broadcast channel owned by the connected account. */
    fun createPrivateChannel(title: String, description: String = "Dikelola oleh TDSE", callback: (Long?, String?) -> Unit) {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty() && cleanTitle.length <= 128) { "Nama folder harus 1–128 karakter" }
        val requestId = requestCounter.incrementAndGet()
        pendingChannelCreates[requestId] = callback
        val request = JSONObject()
            .put("@type", "createNewSupergroupChat")
            .put("title", cleanTitle)
            .put("is_forum", false)
            .put("is_channel", true)
            .put("description", description.trim().take(255))
            .put("location", JSONObject.NULL)
            .put("message_auto_delete_time", 0)
            .put("for_import", false)
            .put("@extra", requestId)
        try { JsonClient.send(clientId, request.toString()) }
        catch (error: Throwable) {
            pendingChannelCreates.remove(requestId)
            callback(null, error.message ?: "Gagal membuat channel Telegram")
        }
    }

    fun uploadMedia(localPath: String, mimeType: String = "", caption: String = "", targetChatId: Long = savedMessagesChatId) {
        require(targetChatId != 0L) { "Channel Telegram belum siap" }
        val file = java.io.File(localPath)
        require(file.isFile && file.length() > 0L) { "File unggahan kosong atau tidak ditemukan" }
        val inputFile = JSONObject().put("@type", "inputFileLocal").put("path", localPath)
        val formattedCaption = JSONObject()
            .put("@type", "formattedText")
            .put("text", caption)
            .put("entities", JSONArray())
        val extension = file.extension.lowercase(Locale.ROOT)
        val resolvedMime = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        val isPhoto = extension in setOf("jpg", "jpeg", "png") ||
            resolvedMime in setOf("image/jpeg", "image/png")
        val isMp4Video = extension == "mp4" || resolvedMime == "video/mp4"

        // TDLib's pinned schema requires inputPhoto/inputVideo wrappers around InputFile.
        // Keep the already-working document branch unchanged.
        val content = when {
            isPhoto -> JSONObject()
                .put("@type", "inputMessagePhoto")
                .put("photo", JSONObject()
                    .put("@type", "inputPhoto")
                    .put("photo", inputFile)
                    .put("thumbnail", JSONObject.NULL)
                    .put("video", JSONObject.NULL)
                    .put("added_sticker_file_ids", JSONArray())
                    .put("width", 0)
                    .put("height", 0))
                .put("caption", formattedCaption)
                .put("show_caption_above_media", false)
                .put("self_destruct_type", JSONObject.NULL)
                .put("has_spoiler", false)
            isMp4Video -> JSONObject()
                .put("@type", "inputMessageVideo")
                .put("video", JSONObject()
                    .put("@type", "inputVideo")
                    .put("video", inputFile)
                    .put("thumbnail", JSONObject.NULL)
                    .put("cover", JSONObject.NULL)
                    .put("start_timestamp", 0)
                    .put("added_sticker_file_ids", JSONArray())
                    .put("duration", 0)
                    .put("width", 0)
                    .put("height", 0)
                    .put("supports_streaming", true))
                .put("caption", formattedCaption)
                .put("show_caption_above_media", false)
                .put("self_destruct_type", JSONObject.NULL)
                .put("has_spoiler", false)
            else -> JSONObject()
                .put("@type", "inputMessageDocument")
                .put("document", JSONObject()
                    .put("@type", "inputDocument")
                    .put("document", inputFile)
                    .put("thumbnail", JSONObject.NULL)
                    .put("disable_content_type_detection", false))
                .put("caption", formattedCaption)
        }
        val request = JSONObject().put("@type", "sendMessage")
            .put("chat_id", targetChatId)
            .put("topic_id", JSONObject.NULL)
            .put("reply_to", JSONObject.NULL)
            .put("options", JSONObject.NULL)
            .put("reply_markup", JSONObject.NULL)
            .put("input_message_content", content)
        val requestId = requestCounter.incrementAndGet()
        uploadRequestPaths[requestId] = file.canonicalPath
        request.put("@extra", requestId)
        try {
            JsonClient.send(clientId, request.toString())
        } catch (error: Throwable) {
            uploadRequestPaths.remove(requestId)
            throw error
        }
    }

    fun logOut() {
        check(running.get()) { "Mesin Telegram tidak aktif" }
        send(JSONObject().put("@type", "logOut"))
    }

    fun close() {
        if (running.get()) {
            runCatching { send(JSONObject().put("@type", "close")) }
            runCatching { closedLatch.await(2, TimeUnit.SECONDS) }
            running.set(false)
        }
        executor.shutdown()
        runCatching { executor.awaitTermination(2, TimeUnit.SECONDS) }
    }

    private fun handle(update: JSONObject) {
        val updateType = update.optString("@type")
        if (updateType == "updateAuthorizationState") {
            update.optJSONObject("authorization_state")?.let { handleAuthorizationState(it) }
            return
        }
        if (updateType.startsWith("authorizationState")) {
            handleAuthorizationState(update)
            return
        }
        when (updateType) {
            "ok" -> {
                val requestId = update.optLong("@extra", -2L)
                pendingMoveDeletes.remove(requestId)?.invoke(true, null)
                pendingDeleteCallbacks.remove(requestId)?.invoke(true, null)
                uploadRequestPaths.remove(requestId)
                if (update.optLong("@extra", -2L) == deleteRequestId) {
                    listener.onMessagesDeleted(deleteMessageIds)
                    deleteMessageIds = emptyList()
                    deleteRequestId = -1
                }
            }
            "error" -> {
                val requestId = update.optLong("@extra", -2L)
                val message = update.optString("message", "Permintaan Telegram gagal").take(300)
                pendingMessageTransferCounts.remove(requestId)
                pendingMessageTransfers.remove(requestId)?.invoke(false, message)
                pendingMoveDeletes.remove(requestId)?.invoke(false, message)
                pendingDeleteCallbacks.remove(requestId)?.invoke(false, message)
                val searchRequest = pendingGlobalSearches.remove(requestId)
                searchRequest?.let { search -> completeGlobalSearchChat(search.batch, message) }
                pendingManifestLoads.remove(requestId)?.let { state -> state.callback(parseDriveManifest(state.messages), message) }
                pendingManifestSends.remove(requestId)?.invoke(false, message)
                if (deleteRequestId == requestId) {
                    deleteRequestId = -1
                    deleteMessageIds = emptyList()
                }
                val uploadPath = uploadRequestPaths.remove(requestId)
                val downloadFileId = downloadRequestFiles.remove(requestId)
                val channelCallback = pendingChannelCreates.remove(requestId)
                when {
                    channelCallback != null -> channelCallback(null, message)
                    !uploadPath.isNullOrBlank() -> listener.onUploadFailed(uploadPath, message)
                    downloadFileId != null -> listener.onDownloadFailed(downloadFileId, message)
                    searchRequest != null -> Unit
                    else -> listener.onError(message)
                }
            }
            "updateMessageSendFailed" -> {
                val message = update.optJSONObject("message")
                val fileId = message?.let { uploadFileIdFromMessage(it) } ?: 0
                val path = message?.let { uploadPathFromMessage(it) }
                    ?: uploadFilePaths.remove(fileId)
                if (!path.isNullOrBlank()) {
                    uploadFilePaths.entries.removeIf { it.value == path }
                    listener.onUploadFailed(path, update.optJSONObject("error")
                        ?.optString("message", "Telegram gagal mengirim file")
                        ?.take(300) ?: "Telegram gagal mengirim file")
                }
            }
            "updateMessageSendSucceeded" -> {
                val message = update.optJSONObject("message")
                if (message != null) {
                    val fileId = uploadFileIdFromMessage(message)
                    val path = uploadPathFromMessage(message) ?: uploadFilePaths.remove(fileId)
                    if (!path.isNullOrBlank() && fileId > 0) uploadFilePaths[fileId] = path
                    if (!path.isNullOrBlank()) {
                        uploadRequestPaths.entries.removeIf { it.value == path }
                        listener.onUploadMessageSent(path, message.optLong("id"), message.optLong("chat_id"))
                    }
                    if (fileId > 0) uploadFilePaths.remove(fileId)

                    // The initial sendMessage response/updateNewMessage can contain a
                    // temporary message whose media file ID is not ready yet. Publish
                    // the final, server-confirmed message so File Manager can index it.
                    if (isStorageChat(message.optLong("chat_id"))) {
                        listener.onRemoteFiles(extractFiles(JSONArray().put(message)))
                    }
                }
            }
            "updateDeleteMessages" -> {
                if (isStorageChat(update.optLong("chat_id"))) {
                    val ids = update.optJSONArray("message_ids") ?: JSONArray()
                    val removed = (0 until ids.length()).map { ids.optLong(it) }
                    if (removed.isNotEmpty()) listener.onMessagesDeleted(removed)
                }
            }
            "updateFile" -> {
                val file = update.optJSONObject("file") ?: return
                val local = file.optJSONObject("local")
                val uploading = local?.optBoolean("is_uploading_active") == true ||
                    local?.optBoolean("is_uploading_completed") == true
                val transferred = if (uploading) local?.optLong("uploaded_size") ?: 0L
                    else local?.optLong("downloaded_size") ?: 0L
                val localPath = local?.optString("path")?.takeIf { it.isNotBlank() }
                listener.onFileProgress(
                    file.optInt("id"),
                    transferred,
                    file.optLong("size"),
                    localPath?.takeIf { local?.optBoolean("is_downloading_completed") == true }
                )
                if (uploading && !localPath.isNullOrBlank()) {
                    uploadFilePaths[file.optInt("id")] = localPath
                    listener.onUploadProgress(localPath, transferred, file.optLong("size"))
                }
                if (local?.optBoolean("is_uploading_completed") == true) {
                    listener.onUploadCompleted(file.optInt("id"), localPath)
                }
            }
            "messages" -> {
                val messages = update.optJSONArray("messages")
                val transferRequestId = update.optLong("@extra", -2L)
                pendingGlobalSearches.remove(transferRequestId)?.let { search -> handleGlobalSearchPage(search, messages) }
                pendingManifestLoads.remove(transferRequestId)?.let { state -> handleManifestPage(state, messages) }
                val transferCallback = pendingMessageTransfers.remove(transferRequestId)
                val expectedCount = pendingMessageTransferCounts.remove(transferRequestId) ?: 0
                if (transferCallback != null) {
                    val copiedCount = messages?.length() ?: 0
                    if (expectedCount > 0 && copiedCount == expectedCount) transferCallback(true, null)
                    else transferCallback(false, "Telegram hanya menyalin $copiedCount dari $expectedCount file; file asal tidak dihapus")
                }
                listener.onRemoteFiles(extractFiles(messages))
                if (update.optLong("@extra", -2L) == historyRequestId) {
                    val count = messages?.length() ?: 0
                    val oldestId = if (count > 0) messages?.optJSONObject(count - 1)?.optLong("id") ?: 0L else 0L
                    listener.onHistoryPage(oldestId, count > 0 && oldestId != historyRequestFromId)
                }
            }
            "updateNewMessage" -> {
                val message = update.optJSONObject("message")
                if (message != null && isStorageChat(message.optLong("chat_id"))) {
                    listener.onRemoteFiles(extractFiles(JSONArray().put(message)))
                }
            }
            "message" -> {
                val requestId = update.optLong("@extra", -2L)
                pendingManifestSends.remove(requestId)?.invoke(true, null)
                val pendingPath = uploadRequestPaths.remove(requestId)
                val fileId = uploadFileIdFromMessage(update)
                if (!pendingPath.isNullOrBlank() && fileId > 0) uploadFilePaths[fileId] = pendingPath
                if (isStorageChat(update.optLong("chat_id"))) {
                    listener.onRemoteFiles(extractFiles(JSONArray().put(update)))
                }
            }
            "user" -> {
                if (update.optLong("@extra", -2L) == getMeRequestId) {
                    selfUserId = update.optLong("id")
                    if (selfUserId != 0L) {
                        getChatRequestId = send(JSONObject().put("@type", "getChat").put("chat_id", selfUserId))
                    }
                }
            }
            "chat" -> {
                val createCallback = pendingChannelCreates.remove(update.optLong("@extra", -2L))
                if (createCallback != null) {
                    val createdChatId = update.optLong("id")
                    if (createdChatId != 0L) createCallback(createdChatId, null)
                    else createCallback(null, "Telegram tidak mengembalikan ID channel")
                }
                if (update.optLong("@extra", -2L) == getChatRequestId) {
                    savedMessagesChatId = update.optLong("id")
                    if (savedMessagesChatId != 0L) {
                        listener.onSavedMessagesReady(savedMessagesChatId)
                        requestChatHistory(savedMessagesChatId)
                    }
                }
            }
        }
    }


    private fun uploadPathFromMessage(message: JSONObject): String? {
        val content = message.optJSONObject("content") ?: return null
        val type = content.optString("@type")
        val media = when (type) {
            "messageDocument" -> content.optJSONObject("document")
            "messageVideo" -> content.optJSONObject("video")
            "messagePhoto" -> {
                val sizes = content.optJSONObject("photo")?.optJSONArray("sizes")
                sizes?.optJSONObject((sizes.length() - 1).coerceAtLeast(0))
            }
            else -> null
        } ?: return null
        val field = when (type) {
            "messageDocument" -> "document"
            "messageVideo" -> "video"
            "messagePhoto" -> "photo"
            else -> return null
        }
        return media.optJSONObject(field)?.optJSONObject("local")
            ?.optString("path")?.takeIf { it.isNotBlank() }
    }

    private fun uploadFileIdFromMessage(message: JSONObject): Int {
        val content = message.optJSONObject("content") ?: return 0
        val type = content.optString("@type")
        val media = when (type) {
            "messageDocument" -> content.optJSONObject("document")
            "messageVideo" -> content.optJSONObject("video")
            "messagePhoto" -> {
                val sizes = content.optJSONObject("photo")?.optJSONArray("sizes")
                sizes?.optJSONObject((sizes.length() - 1).coerceAtLeast(0))
            }
            else -> null
        } ?: return 0
        val field = when (type) {
            "messageDocument" -> "document"
            "messageVideo" -> "video"
            "messagePhoto" -> "photo"
            else -> return 0
        }
        return media.optJSONObject(field)?.optInt("id") ?: 0
    }

    private fun handleAuthorizationState(state: JSONObject) {
        val type = state.optString("@type")
        listener.onAuthorizationState(type)
        when (type) {
            "authorizationStateWaitTdlibParameters" -> {
                if (parametersSent.compareAndSet(false, true)) configureDatabase()
            }
            "authorizationStateReady" -> {
                if (readyHandled.compareAndSet(false, true)) {
                    listener.onReady()
                    getMeRequestId = send(JSONObject().put("@type", "getMe"))
                }
            }
            "authorizationStateClosed" -> {
                listener.onClosed()
                closedLatch.countDown()
                running.set(false)
                executor.shutdown()
            }
        }
    }

    private fun extractFiles(messages: JSONArray?): List<RemoteFile> {
        if (messages == null) return emptyList()
        val result = ArrayList<RemoteFile>()
        for (i in 0 until messages.length()) {
            val message = messages.optJSONObject(i) ?: continue
            val content = message.optJSONObject("content") ?: continue
            val contentType = content.optString("@type")
            val media = when (contentType) {
                "messageDocument" -> content.optJSONObject("document")
                "messageVideo" -> content.optJSONObject("video")
                "messageAudio" -> content.optJSONObject("audio")
                "messageAnimation" -> content.optJSONObject("animation")
                "messageVoiceNote" -> content.optJSONObject("voice_note")
                "messageVideoNote" -> content.optJSONObject("video_note")
                "messagePhoto" -> {
                    val sizes = content.optJSONObject("photo")?.optJSONArray("sizes")
                    sizes?.optJSONObject((sizes.length() - 1).coerceAtLeast(0))
                }
                else -> null
            } ?: continue
            val fileField = when (contentType) {
                "messageDocument" -> "document"
                "messageVideo", "messageVideoNote" -> "video"
                "messageAudio" -> "audio"
                "messageAnimation" -> "animation"
                "messageVoiceNote" -> "voice"
                "messagePhoto" -> "photo"
                else -> ""
            }
            val fileObject = media.optJSONObject(fileField)
            val fileId = fileObject?.optInt("id") ?: 0
            if (fileId <= 0) continue
            val name = when (contentType) {
                "messageDocument" -> media.optString("file_name", "Dokumen")
                "messageVideo" -> media.optString("file_name", "Video")
                "messageAudio" -> media.optString("file_name", "Audio")
                "messageAnimation" -> media.optString("file_name", "Animasi.mp4")
                "messageVoiceNote" -> "Pesan-suara.ogg"
                "messageVideoNote" -> "Video-note.mp4"
                else -> "Foto.jpg"
            }
            val thumbnailFileId = when (contentType) {
                "messagePhoto" -> {
                    val sizes = content.optJSONObject("photo")?.optJSONArray("sizes")
                    if (sizes != null && sizes.length() > 1) {
                        sizes.optJSONObject(0)?.optJSONObject("photo")?.optInt("id")?.takeIf { it > 0 && it != fileId }
                    } else null
                }
                else -> media.optJSONObject("thumbnail")?.optJSONObject("file")?.optInt("id")?.takeIf { it > 0 }
            }
            val caption = content.optJSONObject("caption")?.optString("text").orEmpty()
            result += RemoteFile(
                fileId = fileId,
                messageId = message.optLong("id"),
                fileName = name,
                sizeBytes = fileObject?.optLong("size") ?: 0L,
                mediaType = contentType,
                thumbnailFileId = thumbnailFileId,
                dateUnix = message.optLong("date"),
                caption = caption,
                chatId = message.optLong("chat_id")
            )
        }
        return result
    }

    private fun configureDatabase() {
        val databaseKey = vault.getOrCreateDatabaseKey()
        val databaseDirectory = appContext.getDir("telegram-db", Context.MODE_PRIVATE).absolutePath
        val filesDirectory = appContext.getDir("telegram-files", Context.MODE_PRIVATE).absolutePath
        val languageCode = Locale.getDefault().language.let { if (it == "in") "id" else it }.ifBlank { "en" }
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
            .put("system_language_code", languageCode)
            .put("device_model", Build.MODEL ?: "Android")
            .put("system_version", Build.VERSION.RELEASE ?: "")
            .put("application_version", "1.0.0")
        send(request)
    }

    private fun send(request: JSONObject): Long {
        check(clientId >= 0) { "Mesin Telegram belum dimulai" }
        val id = requestCounter.incrementAndGet()
        if (request.optString("@type") == "getChatHistory") historyRequestId = id
        request.put("@extra", id)
        JsonClient.send(clientId, request.toString())
        return id
    }
}

private fun SecretVault.getOrCreateDatabaseKey(): String {
    get("tdlib.database_key")?.let { return it }
    val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
    val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
    put("tdlib.database_key", encoded)
    bytes.fill(0)
    return encoded
}
