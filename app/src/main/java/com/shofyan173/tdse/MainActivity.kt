package com.shofyan173.tdse

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.shofyan173.tdse.security.AppLockState
import com.shofyan173.tdse.security.PrivacyGuard
import com.shofyan173.tdse.security.SecretVault
import com.shofyan173.tdse.telegram.RemoteFile
import com.shofyan173.tdse.telegram.TdlibEngine
import com.shofyan173.tdse.transfer.TransferHistoryStore
import com.shofyan173.tdse.transfer.TransferDirection
import com.shofyan173.tdse.transfer.TransferState
import com.shofyan173.tdse.transfer.TransferRecord
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddToDrive
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.FileInputStream
import java.util.UUID

class MainActivity : FragmentActivity() {
    private lateinit var lockState: AppLockState
    private lateinit var secretVault: SecretVault
    private var unlockedState by mutableStateOf(false)
    private var promptInProgress = false
    private var logoutRequested = false
    @Volatile private var engineGeneration = 0
    private var engine: TdlibEngine? = null
    private var connectionState by mutableStateOf("Belum tersambung")
    private var authorizationState by mutableStateOf("Belum dimulai")
    private var errorMessage by mutableStateOf("")
    private var transferMessage by mutableStateOf("")
    private var savedApiId by mutableStateOf("")
    private var savedMessagesChatId by mutableStateOf(0L)
    @Volatile private var savedMessagesReadySignal = java.util.concurrent.CountDownLatch(1)
    private val folderChannelMap = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var folderChannelEntries by mutableStateOf<Map<String, Long>>(emptyMap())
    private var activeFolderChatId by mutableStateOf(0L)
    private var activeFolderPath by mutableStateOf("")
    private var remoteFiles by mutableStateOf(emptyList<RemoteFile>())
    private var historyOldestMessageId by mutableStateOf(0L)
    private var historyHasMore by mutableStateOf(false)
    private var historyLoading by mutableStateOf(false)
    private var downloadedPath by mutableStateOf<String?>(null)
    private var downloadedName by mutableStateOf("Unduhan")
    private lateinit var transferHistory: TransferHistoryStore
    private val downloadHistoryIds = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val retryableDownloads = java.util.concurrent.ConcurrentHashMap<Long, Int>()
    private val uploadHistoryByPath = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val retryableUploads = java.util.concurrent.ConcurrentHashMap<Long, Pair<String, String>>()
    private val pendingRenames = java.util.concurrent.ConcurrentHashMap<Int, Pair<RemoteFile, String>>()
    private val renameOldByUploadPath = java.util.concurrent.ConcurrentHashMap<String, RemoteFile>()
    private data class QueuedUpload(val path: String, val mimeType: String, val caption: String, val targetChatId: Long)
    private val uploadQueue = java.util.concurrent.ConcurrentLinkedQueue<QueuedUpload>()
    @Volatile private var activeQueuedUploadPath: String? = null
    private val thumbnailMessageByFileId = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val photoPreviewFileIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private var fullPhotoPreviewPath by mutableStateOf<String?>(null)
    private val videoPreviewFileIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private var fullVideoPreviewPath by mutableStateOf<String?>(null)
    private var transferHistoryRecords by mutableStateOf(emptyList<TransferRecord>())
    private fun refreshTransferHistory() { if (::transferHistory.isInitialized) transferHistoryRecords = transferHistory.recent(30) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PrivacyGuard.enable(this)
        lockState = AppLockState(this)
        secretVault = SecretVault(this)
        transferHistory = TransferHistoryStore(this)
        restoreFolderChannels()
        restoreRetryableUploads()
        refreshTransferHistory()
        unlockedState = !lockState.enabled
        savedApiId = getSharedPreferences("tdse_connection", MODE_PRIVATE)
            .getInt("api_id", 0).takeIf { it > 0 }?.toString() ?: ""
        setContent {
            TdseHome(
                lockEnabled = lockState.enabled,
                unlocked = unlockedState,
                connectionState = connectionState,
                authorizationState = authorizationState,
                errorMessage = errorMessage,
                transferMessage = transferMessage,
                savedApiId = savedApiId,
                apiHashSaved = runCatching { !secretVault.get("telegram.api_hash").isNullOrBlank() }.getOrDefault(false),
                savedMessagesReady = savedMessagesChatId != 0L,
                savedMessagesChatId = savedMessagesChatId,
                remoteFiles = remoteFiles,
                fullPhotoPreviewPath = fullPhotoPreviewPath,
                fullVideoPreviewPath = fullVideoPreviewPath,
                historyHasMore = historyHasMore,
                historyLoading = historyLoading,
                downloadedPath = downloadedPath,
                downloadedName = downloadedName,
                transferHistoryRecords = transferHistoryRecords,
                onRetryUpload = { record -> retryUpload(record) },
                onRetryDownload = { record -> retryDownload(record) },
                onCancelDownload = { record -> cancelDownload(record) },
                onLockChanged = { enabled ->
                    if (enabled) {
                        if (canAuthenticate()) {
                            lockState.enabled = true
                            unlockedState = false
                            authenticate()
                        } else errorMessage = "Daftarkan biometrik atau kunci layar perangkat terlebih dahulu."
                    } else {
                        lockState.enabled = false
                        unlockedState = true
                    }
                },
                onUnlock = { authenticate() },
                onConnect = { id, hash -> connectTelegram(id, hash) },
                onPhone = { value -> runCatching { engine?.submitPhoneNumber(value) }
                    .onFailure { errorMessage = it.message ?: "Nomor telepon tidak valid" } },
                onCode = { value -> runCatching { engine?.submitCode(value) }
                    .onFailure { errorMessage = it.message ?: "Kode tidak valid" } },
                onPassword = { value -> runCatching { engine?.submitPassword(value) }
                    .onFailure { errorMessage = it.message ?: "Password tidak valid" } },
                onEmail = { value -> runCatching { engine?.submitEmailAddress(value) }
                    .onFailure { errorMessage = it.message ?: "Email tidak valid" } },
                onEmailCode = { value -> runCatching { engine?.submitEmailCode(value) }
                    .onFailure { errorMessage = it.message ?: "Kode email tidak valid" } },
                onRegister = { first, last -> runCatching { engine?.registerUser(first, last) }
                    .onFailure { errorMessage = it.message ?: "Pendaftaran gagal" } },
                onLogout = { logoutTelegram() },
                onLoadMore = { loadMoreHistory() },
                onRefresh = { refreshHistory() },
                onSearchAll = { query, callback -> searchAllStorage(query) { files, error -> runOnUiThread { callback(files, error) } } },
                onUpload = { uris -> uploadSelectedFiles(uris) },
                onUploadFolder = { uri -> uploadSelectedFolder(uri) },
                folderChannels = folderChannelEntries,
                activeFolderPath = activeFolderPath,
                onCreateFolder = { name -> createFolderChannel(name) },
                onOpenFolder = { path, chatId -> openFolderChannel(path, chatId) },
                onRenameFolder = { path, name -> renameFolderPath(path, name) },
                onMoveFolder = { path, parent -> moveFolderPath(path, parent) },
                onOpenSavedMessages = { openSavedMessages() },
                onPreviewPhoto = { file ->
                    runCatching {
                        require(file.mediaType == "messagePhoto") { "Pratinjau penuh hanya tersedia untuk foto." }
                        photoPreviewFileIds.add(file.fileId)
                        fullPhotoPreviewPath = null
                        transferMessage = "Mengambil foto resolusi penuh…"
                        engine?.downloadFile(file.fileId) ?: error("Mesin Telegram belum siap")
                    }.onFailure {
                        photoPreviewFileIds.remove(file.fileId)
                        errorMessage = it.message ?: "Pratinjau foto gagal dimulai"
                    }
                },
                onPreviewVideo = { file ->
                    runCatching {
                        require(file.mediaType in setOf("messageVideo", "messageVideoNote", "messageAnimation")) {
                            "Pratinjau video tidak tersedia untuk jenis file ini."
                        }
                        videoPreviewFileIds.add(file.fileId)
                        fullVideoPreviewPath = null
                        transferMessage = "Mengambil video dari Telegram…"
                        engine?.downloadFile(file.fileId) ?: error("Mesin Telegram belum siap")
                    }.onFailure {
                        videoPreviewFileIds.remove(file.fileId)
                        errorMessage = it.message ?: "Pratinjau video gagal dimulai"
                    }
                },
                onDownload = { file ->
                    runCatching {
                        transferMessage = "Memulai unduhan: ${file.fileName}"
                        val historyId = transferHistory.add(file.fileName, TransferDirection.DOWNLOAD, file.sizeBytes, remoteFileId = file.fileId)
                        downloadHistoryIds[file.fileId] = historyId
                        retryableDownloads[historyId] = file.fileId
                        transferHistory.update(historyId, TransferState.RUNNING, 0L, file.sizeBytes)
                        engine?.downloadFile(file.fileId) ?: error("Mesin Telegram belum siap")
                    }.onFailure { errorMessage = it.message ?: "Unduhan gagal dimulai" }
                },
                onRenameFile = { file, newName -> beginRemoteRename(file, newName) },
                onDelete = { files ->
                    runCatching {
                        engine?.deleteMessages(if (activeFolderChatId != 0L) activeFolderChatId else savedMessagesChatId, files.map { it.messageId })
                            ?: error("Mesin Telegram belum siap")
                        transferMessage = "Menghapus ${files.size} file dari ${if (activeFolderPath.isBlank()) "Pesan Tersimpan" else activeFolderPath}…"
                    }.onFailure { errorMessage = it.message ?: "Penghapusan gagal" }
                },
                onTransferFile = { files, destinationChatId, move ->
                    runCatching {
                        engine?.transferMessages(files.first().chatId, destinationChatId, files.map { it.messageId }, move) { success, message ->
                            runOnUiThread {
                                if (success) transferMessage = if (move) "File dipindahkan ke folder tujuan" else "File disalin ke folder tujuan"
                                else errorMessage = message ?: "Operasi file gagal"
                                if (success && move) {
                                    remoteFiles = remoteFiles.filterNot { item -> files.any { it.messageId == item.messageId } }
                                }
                            }
                        } ?: error("Mesin Telegram belum siap")
                    }.onFailure { errorMessage = it.message ?: "Operasi file gagal" }
                }
            )
        }
        // Reuse saved credentials and the persistent TDLib session on every launch.
        val hasSavedApiHash = runCatching { !secretVault.get("telegram.api_hash").isNullOrBlank() }.getOrDefault(false)
        if (savedApiId.isNotBlank() && hasSavedApiHash) {
            window.decorView.post { if (engine == null && !logoutRequested) connectTelegram(savedApiId, "") }
        }
    }

    private fun beginRemoteRename(file: RemoteFile, requestedName: String) {
        runCatching {
            val clean = requestedName.trim()
                .replace('/', '_').replace('\\', '_').replace(':', '_')
                .replace('*', '_').replace('?', '_').replace('"', '_')
                .replace('<', '_').replace('>', '_').replace('|', '_')
            require(clean.isNotBlank() && clean.length <= 180) { "Nama file harus 1–180 karakter." }
            val extension = file.fileName.substringAfterLast('.', "").takeIf { it.isNotBlank() }
            val requestedExtension = clean.substringAfterLast('.', "").takeIf { it.isNotBlank() }
            require(extension == null || requestedExtension == null || requestedExtension.equals(extension, ignoreCase = true)) {
                "Ekstensi file harus tetap .$extension."
            }
            val finalName = if (extension != null && requestedExtension == null) "$clean.$extension" else clean
            require(file.chatId != 0L && file.fileId > 0) { "Informasi file Telegram tidak lengkap." }
            pendingRenames[file.fileId] = file to finalName
            transferMessage = "Mengunduh file untuk mengganti nama: ${file.fileName}"
            engine?.downloadFile(file.fileId) ?: error("Mesin Telegram belum siap")
        }.onFailure { errorMessage = it.message ?: "Ganti nama gagal dimulai" }
    }

    private fun connectTelegram(apiIdText: String, apiHashText: String) {
        if (logoutRequested) {
            errorMessage = "Tunggu proses logout selesai sebelum menghubungkan akun lagi."
            return
        }
        val apiId = apiIdText.toIntOrNull()
        if (apiId == null || apiId <= 0) {
            errorMessage = "API ID harus berupa angka positif."
            return
        }
        val apiHash = apiHashText.trim().ifBlank {
            runCatching { secretVault.get("telegram.api_hash").orEmpty() }.getOrDefault("")
        }
        if (!apiHash.matches(Regex("^[0-9a-fA-F]{32}$"))) {
            errorMessage = "API hash harus berupa 32 karakter heksadesimal dari my.telegram.org."
            return
        }
        runCatching {
            secretVault.put("telegram.api_hash", apiHash)
            getSharedPreferences("tdse_connection", MODE_PRIVATE).edit().putInt("api_id", apiId).commit()
            savedApiId = apiId.toString()
            val generation = ++engineGeneration
            engine?.close()
            connectionState = "Menghubungkan ke Telegram…"
            authorizationState = "Menunggu status otorisasi"
            errorMessage = ""
            savedMessagesChatId = 0L
            savedMessagesReadySignal = java.util.concurrent.CountDownLatch(1)
            activeFolderChatId = 0L
            activeFolderPath = ""
            remoteFiles = emptyList()
            historyOldestMessageId = 0L
            historyHasMore = false
            historyLoading = false
            engine = TdlibEngine(this, apiId, apiHash, object : TdlibEngine.Listener {
                override fun onAuthorizationState(state: String) {
                    runOnUiThread { if (generation == engineGeneration) authorizationState = state }
                }
                override fun onReady() {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        connectionState = "Terhubung"
                        authorizationState = "authorizationStateReady"
                        errorMessage = ""
                    }
                }
                override fun onSavedMessagesReady(chatId: Long) {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        savedMessagesChatId = chatId
                        savedMessagesReadySignal.countDown()
                        historyOldestMessageId = 0L
                        historyHasMore = false
                        historyLoading = true
                        transferMessage = "Memulihkan indeks folder dari Telegram…"
                        engine?.loadDriveManifest(chatId) { manifest, manifestError ->
                            runOnUiThread {
                                if (generation != engineGeneration) return@runOnUiThread
                                val merged = LinkedHashMap<String, Long>()
                                folderChannelMap.forEach { (path, id) -> merged[path] = id }
                                manifest.forEach { (path, id) -> merged[path] = id }
                                folderChannelMap.clear()
                                folderChannelMap.putAll(merged)
                                engine?.registerFolderChannels(merged.values)
                                persistFolderChannelsLocally()
                                if (manifest != merged && merged.isNotEmpty()) {
                                    Thread {
                                        runCatching { syncFolderManifestBlocking() }
                                            .onFailure { error -> runOnUiThread { errorMessage = error.message ?: "Sinkronisasi indeks folder gagal." } }
                                    }.start()
                                } else {
                                    transferMessage = if (merged.isEmpty()) "Pesan Tersimpan siap" else "Indeks folder dipulihkan: ${merged.size} folder"
                                }
                                if (manifestError != null) errorMessage = "Indeks folder belum dapat dibaca: $manifestError"
                            }
                        }
                    }
                }
                override fun onRemoteFiles(files: List<RemoteFile>) {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        val activeChatId = if (activeFolderChatId != 0L) activeFolderChatId else savedMessagesChatId
                        val relevantFiles = files.filter { it.chatId == activeChatId }
                        remoteFiles = (remoteFiles + relevantFiles)
                            .distinctBy { it.messageId }
                            .sortedByDescending { it.messageId }
                        relevantFiles.forEach { file ->
                            val thumbnailId = file.thumbnailFileId
                            if (thumbnailId != null && file.thumbnailPath == null &&
                                thumbnailMessageByFileId.putIfAbsent(thumbnailId, file.messageId) == null) {
                                runCatching { engine?.downloadFile(thumbnailId) }
                                    .onFailure { thumbnailMessageByFileId.remove(thumbnailId) }
                            }
                        }
                    }
                }
                override fun onHistoryPage(oldestMessageId: Long, hasMore: Boolean) {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        if (oldestMessageId != 0L) historyOldestMessageId = oldestMessageId
                        historyHasMore = hasMore
                        historyLoading = false
                    }
                }
                override fun onFileProgress(fileId: Int, downloaded: Long, total: Long, localPath: String?) {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        val percent = if (total > 0) (downloaded * 100 / total).coerceIn(0, 100) else 0
                        val renameRequest = pendingRenames[fileId]
                        if (renameRequest != null && localPath != null) {
                            pendingRenames.remove(fileId)
                            val (oldFile, newName) = renameRequest
                            Thread {
                                runCatching {
                                    val folder = File(filesDir, "tdse_uploads/rename_${UUID.randomUUID()}").apply { mkdirs() }
                                    val target = File(folder, newName)
                                    File(localPath).inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                                    val canonical = target.canonicalPath
                                    renameOldByUploadPath[canonical] = oldFile
                                    val mime = android.webkit.MimeTypeMap.getSingleton()
                                        .getMimeTypeFromExtension(target.extension.lowercase()) ?: "application/octet-stream"
                                    engine?.uploadMedia(target.absolutePath, mime, oldFile.caption, oldFile.chatId)
                                        ?: error("Mesin Telegram belum siap")
                                    runOnUiThread { transferMessage = "Mengunggah nama file baru: $newName" }
                                }.onFailure { error ->
                                    renameOldByUploadPath.entries.removeIf { it.value.messageId == oldFile.messageId }
                                    runOnUiThread { errorMessage = error.message ?: "Ganti nama file gagal" }
                                }
                            }.start()
                            return@runOnUiThread
                        }
                        val thumbnailMessageId = thumbnailMessageByFileId[fileId]
                        // Thumbnail downloads are cache work, not user-initiated transfers.
                        // Keep them out of the download result panel and transfer history.
                        if (thumbnailMessageId != null) {
                            if (localPath != null) {
                                remoteFiles = remoteFiles.map { item ->
                                    if (item.messageId == thumbnailMessageId) item.copy(thumbnailPath = localPath) else item
                                }
                                thumbnailMessageByFileId.remove(fileId)
                            }
                            return@runOnUiThread
                        }
                        if (videoPreviewFileIds.contains(fileId)) {
                            if (localPath != null) {
                                fullVideoPreviewPath = localPath
                                videoPreviewFileIds.remove(fileId)
                                transferMessage = "Video siap diputar"
                            } else {
                                transferMessage = "Mengunduh video untuk pratinjau: $percent%"
                            }
                            return@runOnUiThread
                        }
                        if (photoPreviewFileIds.contains(fileId)) {
                            if (localPath != null) {
                                fullPhotoPreviewPath = localPath
                                photoPreviewFileIds.remove(fileId)
                                transferMessage = "Foto resolusi penuh siap dipratinjau"
                            } else {
                                transferMessage = "Mengunduh foto resolusi penuh: $percent%"
                            }
                            return@runOnUiThread
                        }
                        transferMessage = if (localPath != null) "Unduhan selesai" else "Transfer $percent%"
                        downloadHistoryIds[fileId]?.let { historyId ->
                            transferHistory.update(historyId, if (localPath != null) TransferState.COMPLETED else TransferState.RUNNING, downloaded, total)
                            refreshTransferHistory()
                            if (localPath != null) {
                                downloadHistoryIds.remove(fileId)
                                retryableDownloads.entries.removeIf { it.value == fileId }
                            }
                        }
                        if (localPath != null) {
                            downloadedPath = localPath
                            downloadedName = remoteFiles.firstOrNull { it.fileId == fileId }?.fileName ?: File(localPath).name
                        }
                    }
                }
                override fun onDownloadFailed(fileId: Int, message: String) {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        val renameRequest = pendingRenames.remove(fileId)
                        if (renameRequest != null) errorMessage = "Ganti nama gagal: $message"
                        val historyId = downloadHistoryIds.remove(fileId)
                        if (historyId != null) {
                            val record = transferHistory.recent(500).firstOrNull { it.id == historyId }
                            transferHistory.update(historyId, TransferState.FAILED,
                                record?.transferredBytes ?: 0L, record?.totalBytes ?: 0L, message)
                            refreshTransferHistory()
                        }
                        errorMessage = "Unduhan gagal: $message"
                        transferMessage = "Unduhan gagal"
                    }
                }
                override fun onUploadMessageSent(localPath: String, messageId: Long, chatId: Long) {
                    runOnUiThread {
                        val canonicalPath = runCatching { File(localPath).canonicalPath }.getOrDefault(localPath)
                        val oldFile = renameOldByUploadPath.remove(canonicalPath)
                        if (oldFile == null) {
                            finishQueuedUpload(localPath)
                            return@runOnUiThread
                        }
                        runCatching {
                            engine?.deleteMessages(oldFile.chatId, listOf(oldFile.messageId)) { deleted, message ->
                                runOnUiThread {
                                    if (deleted) transferMessage = "Nama file berhasil diganti menjadi ${File(localPath).name}"
                                    else errorMessage = "File baru terkirim, tetapi file lama belum terhapus: ${message ?: "alasan tidak diketahui"}"
                                }
                            } ?: error("Mesin Telegram belum siap")
                        }.onFailure { errorMessage = it.message ?: "File baru terkirim, tetapi file lama gagal dihapus." }
                    }
                }
                override fun onUploadProgress(localPath: String, uploaded: Long, total: Long) {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        val canonicalPath = runCatching { File(localPath).canonicalPath }.getOrDefault(localPath)
                        val historyId = uploadHistoryByPath[canonicalPath] ?: uploadHistoryByPath[localPath]
                        if (historyId != null) {
                            transferHistory.update(historyId, TransferState.RUNNING, uploaded, total)
                            refreshTransferHistory()
                            val percent = if (total > 0L) (uploaded * 100L / total).coerceIn(0L, 100L) else 0L
                            transferMessage = "Mengunggah " + File(localPath).name + ": " + percent + "% · " + android.text.format.Formatter.formatFileSize(this@MainActivity, uploaded) + " / " + android.text.format.Formatter.formatFileSize(this@MainActivity, total)
                        }
                    }
                }
                override fun onUploadCompleted(fileId: Int, localPath: String?) {
                    if (localPath == null) return
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        runCatching {
                            // Upload sources are deliberately kept in filesDir so failed
                            // uploads survive process restarts. Remove only files inside
                            // this private directory after Telegram confirms completion.
                            val root = File(filesDir, "tdse_uploads").canonicalFile
                            val uploaded = File(localPath).canonicalFile
                            if (uploaded.path.startsWith(root.path + File.separator)) {
                                uploaded.delete()
                                uploaded.parentFile?.delete()
                            }
                            val historyId = uploadHistoryByPath.remove(uploaded.path)
                                ?: uploadHistoryByPath.remove(localPath)
                            historyId?.let {
                                val previous = transferHistory.recent(500).firstOrNull { record -> record.id == it }
                                val total = previous?.totalBytes ?: uploaded.length()
                                retryableUploads.remove(it)
                                transferHistory.updateUploadSource(it, null, null)
                                transferHistory.update(it, TransferState.COMPLETED, total, total)
                                refreshTransferHistory()
                            }
                            transferMessage = "Unggah selesai"
                        }.onFailure { error ->
                            errorMessage = error.message ?: "Unggahan selesai, tetapi riwayat gagal diperbarui."
                        }
                    }
                }
                override fun onUploadFailed(localPath: String, message: String) {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        val canonicalPath = runCatching { File(localPath).canonicalPath }.getOrDefault(localPath)
                        renameOldByUploadPath.remove(canonicalPath)
                        val historyId = uploadHistoryByPath.remove(canonicalPath)
                            ?: uploadHistoryByPath.remove(localPath)
                        if (historyId != null) {
                            val record = transferHistory.recent(500).firstOrNull { it.id == historyId }
                            val total = record?.totalBytes ?: runCatching { File(localPath).length() }.getOrDefault(0L)
                            transferHistory.update(historyId, TransferState.FAILED, record?.transferredBytes ?: 0L, total, message)
                            refreshTransferHistory()
                        }
                        errorMessage = "Unggahan gagal: $message"
                        transferMessage = "Unggahan gagal"
                        finishQueuedUpload(localPath)
                    }
                }
                override fun onMessagesDeleted(messageIds: List<Long>) {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        val removed = messageIds.toSet()
                        remoteFiles = remoteFiles.filterNot { it.messageId in removed }
                        transferMessage = "${removed.size} file dihapus dari ${if (activeFolderPath.isBlank()) "Pesan Tersimpan" else activeFolderPath}"
                    }
                }
                override fun onError(message: String) {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        errorMessage = message
                        historyLoading = false
                        if (logoutRequested) {
                            logoutRequested = false
                            connectionState = "Terhubung"
                        }
                    }
                }
                override fun onClosed() {
                    runOnUiThread {
                        if (generation != engineGeneration) return@runOnUiThread
                        if (logoutRequested) {
                            runCatching {
                                secretVault.remove("tdlib.database_key")
                                getDir("telegram-db", MODE_PRIVATE).deleteRecursively()
                                getDir("telegram-files", MODE_PRIVATE).deleteRecursively()
                                File(filesDir, "tdse_uploads").deleteRecursively()
                            }.onFailure { errorMessage = "Sesi ditutup, tetapi sebagian data lokal gagal dihapus." }
                            logoutRequested = false
                            engine = null
                            savedMessagesChatId = 0L
                            activeFolderChatId = 0L
                            activeFolderPath = ""
                            remoteFiles = emptyList()
                            historyOldestMessageId = 0L
                            historyHasMore = false
                            historyLoading = false
                            downloadedPath = null
                            connectionState = "Keluar dari akun"
                            authorizationState = "authorizationStateClosed"
                            transferMessage = "Sesi Telegram dan data lokal dihapus oleh TDLib."
                        } else {
                            connectionState = "Koneksi ditutup"
                        }
                    }
                }
            }).also { it.registerFolderChannels(folderChannelMap.values); it.start() }
        }.onFailure {
            connectionState = "Gagal memulai"
            errorMessage = it.message ?: "Tidak dapat memulai mesin Telegram."
        }
    }

    private fun logoutTelegram() {
        if (logoutRequested) return
        if (engine == null || authorizationState != "authorizationStateReady") {
            errorMessage = "Tidak ada sesi Telegram aktif untuk dikeluarkan."
            return
        }
        logoutRequested = true
        connectionState = "Mengeluarkan akun dan menghapus data lokal…"
        runCatching { engine?.logOut() }
            .onFailure {
                logoutRequested = false
                errorMessage = it.message ?: "Logout tidak dapat dimulai."
            }
    }

    private fun searchAllStorage(query: String, callback: (List<RemoteFile>, String?) -> Unit) {
        val clean = query.trim()
        if (clean.isBlank()) {
            callback(emptyList(), "Masukkan nama file untuk pencarian global.")
            return
        }
        if (authorizationState != "authorizationStateReady") {
            callback(emptyList(), "Hubungkan Telegram terlebih dahulu.")
            return
        }
        val chatIds = (listOf(savedMessagesChatId) + folderChannelMap.values).filter { it != 0L }.distinct()
        runCatching {
            engine?.searchStorageFiles(clean, chatIds, callback) ?: error("Mesin Telegram belum siap")
        }.onFailure {
            errorMessage = it.message ?: "Pencarian global gagal dimulai."
            callback(emptyList(), errorMessage)
        }
    }

    private fun loadMoreHistory() {
        if (logoutRequested || historyLoading || !historyHasMore || savedMessagesChatId == 0L) return
        historyLoading = true
        engine?.requestChatHistory(if (activeFolderChatId != 0L) activeFolderChatId else savedMessagesChatId, historyOldestMessageId)
            ?: run { historyLoading = false }
    }

    // Re-read the newest Saved Messages page. TDLib updateNewMessage also keeps
    // newly arriving messages live; this action repairs gaps after reconnects.
    private fun refreshHistory() {
        if (logoutRequested || historyLoading || savedMessagesChatId == 0L) return
        historyLoading = true
        engine?.requestChatHistory(if (activeFolderChatId != 0L) activeFolderChatId else savedMessagesChatId, 0L, 100)
            ?: run { historyLoading = false }
    }

    private data class FolderUploadSource(val uri: Uri, val relativePath: String)
    private data class FolderUploadPlan(val sources: List<FolderUploadSource>, val folderPaths: List<String>)

    private fun uploadSelectedFiles(uris: List<Uri>) {
        uploadSources(uris.map { FolderUploadSource(it, "") })
    }

    private fun uploadSelectedFolder(treeUri: Uri) {
        if (logoutRequested || authorizationState != "authorizationStateReady") {
            errorMessage = "Hubungkan akun Telegram terlebih dahulu."
            return
        }
        Thread {
            runCatching {
                val plan = collectFolderFiles(treeUri)
                runOnUiThread { transferMessage = "Membuat/memeriksa ${plan.folderPaths.size} channel folder…" }
                val channels = linkedMapOf<String, Long>()
                plan.folderPaths.sortedBy { it.count { ch -> ch == '/' } }.forEach { path -> channels[path] = ensureFolderChannel(path) }
                syncFolderManifestBlocking()
                if (plan.sources.isEmpty()) runOnUiThread { transferMessage = "Folder kosong. Channel dan indeks Telegram berhasil disiapkan." }
                else uploadSources(plan.sources, channels)
            }.onFailure { error -> runOnUiThread { errorMessage = error.message ?: "Tidak dapat menyiapkan folder." } }
        }.start()
    }
    private fun collectFolderFiles(treeUri: Uri): FolderUploadPlan {
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootName = rootId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Folder" }
        val result = mutableListOf<FolderUploadSource>()
        val folderPaths = linkedSetOf(rootName)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        fun walk(parentId: String, parentPath: String, depth: Int) {
            require(depth <= 32) { "Struktur folder terlalu dalam (maksimal 32 tingkat)." }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            contentResolver.query(childrenUri, columns, null, null, null)?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(idColumn) ?: continue
                    val childName = cursor.getString(nameColumn)?.takeIf { it.isNotBlank() } ?: "file"
                    val mime = cursor.getString(mimeColumn).orEmpty()
                    val relativePath = "$parentPath/$childName"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        folderPaths += relativePath
                        walk(childId, relativePath, depth + 1)
                    } else {
                        result += FolderUploadSource(
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, childId),
                            relativePath
                        )
                    }
                }
            } ?: error("Penyedia dokumen tidak dapat membaca isi folder.")
        }
        walk(rootId, rootName, 0)
        return FolderUploadPlan(result, folderPaths.toList())
    }

    /** Add prepared files to one serialized queue; TDLib uploads are started one at a time. */
    private fun startNextQueuedUpload() {
        synchronized(uploadQueue) {
            if (activeQueuedUploadPath != null) return
            val next = uploadQueue.poll() ?: return
            activeQueuedUploadPath = next.path
            val historyId = uploadHistoryByPath[next.path]
            if (historyId != null) {
                val total = runCatching { File(next.path).length() }.getOrDefault(0L)
                transferHistory.update(historyId, TransferState.RUNNING, 0L, total)
                refreshTransferHistory()
            }
            runCatching {
                engine?.uploadMedia(next.path, next.mimeType, next.caption, next.targetChatId)
                    ?: error("Mesin Telegram belum siap")
                runOnUiThread { transferMessage = "Antrean upload: ${File(next.path).name}" }
            }.onFailure { error ->
                val canonical = runCatching { File(next.path).canonicalPath }.getOrDefault(next.path)
                val historyId = uploadHistoryByPath.remove(canonical)
                if (historyId != null) {
                    val record = transferHistory.recent(500).firstOrNull { it.id == historyId }
                    transferHistory.update(historyId, TransferState.FAILED, record?.transferredBytes ?: 0L,
                        record?.totalBytes ?: 0L, error.message ?: "Upload gagal dimulai")
                }
                activeQueuedUploadPath = null
                runOnUiThread {
                    refreshTransferHistory()
                    errorMessage = error.message ?: "Upload gagal dimulai"
                    startNextQueuedUpload()
                }
            }
        }
    }

    private fun finishQueuedUpload(localPath: String) {
        val canonical = runCatching { File(localPath).canonicalPath }.getOrDefault(localPath)
        synchronized(uploadQueue) {
            if (activeQueuedUploadPath == canonical || activeQueuedUploadPath == localPath) {
                activeQueuedUploadPath = null
            } else {
                return
            }
        }
        startNextQueuedUpload()
    }

    private fun uploadSources(sources: List<FolderUploadSource>, folderChannels: Map<String, Long>? = null) {
        if (logoutRequested) return
        if (authorizationState != "authorizationStateReady" || sources.isEmpty()) {
            errorMessage = if (sources.isEmpty()) "Pilih file terlebih dahulu." else "Hubungkan akun Telegram terlebih dahulu."
            return
        }
        Thread {
            if (folderChannels == null && savedMessagesChatId == 0L) {
                runOnUiThread { transferMessage = "Menyiapkan Pesan Tersimpan untuk upload…" }
                if (!savedMessagesReadySignal.await(120, java.util.concurrent.TimeUnit.SECONDS) || savedMessagesChatId == 0L) {
                    runOnUiThread { errorMessage = "Telegram belum menyiapkan Pesan Tersimpan. Coba lagi tanpa menutup aplikasi." }
                    return@Thread
                }
            }
            sources.forEach { source ->
                runCatching {
                    val originalName = queryDisplayName(source.uri)
                    val mimeType = contentResolver.getType(source.uri).orEmpty()
                    val name = ensureFileExtension(originalName, mimeType)
                    val directory = File(filesDir, "tdse_uploads").apply { mkdirs() }
                    val safeName = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(100)
                    val uploadFolder = File(directory, UUID.randomUUID().toString()).apply { mkdirs() }
                    val target = File(uploadFolder, safeName.ifBlank { "file.bin" })
                    contentResolver.openInputStream(source.uri)?.use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Tidak dapat membaca file yang dipilih")
                    val targetChatId = if (folderChannels == null) savedMessagesChatId
                        else folderChannels[source.relativePath.substringBeforeLast("/")]
                            ?: error("Channel folder tidak ditemukan")
                    val historyId = transferHistory.add(name, TransferDirection.UPLOAD, target.length())
                    transferHistory.updateUploadSource(historyId, target.canonicalPath, mimeType)
                    transferHistory.update(historyId, TransferState.QUEUED, 0L, target.length())
                    uploadHistoryByPath[target.canonicalPath] = historyId
                    retryableUploads[historyId] = target.canonicalPath to mimeType
                    synchronized(uploadQueue) {
                        uploadQueue.add(QueuedUpload(target.canonicalPath, mimeType, source.relativePath.take(900), targetChatId))
                    }
                    runOnUiThread { refreshTransferHistory(); transferMessage = "${sources.size} file masuk antrean upload." }
                }.onFailure {
                    runOnUiThread { errorMessage = it.message ?: "Gagal menyiapkan file untuk diunggah" }
                }
            }
            startNextQueuedUpload()
        }.start()
    }

    private fun restoreFolderChannels() {
        val stored = getSharedPreferences("tdse_folder_channels", MODE_PRIVATE).getString("channels", "{}").orEmpty()
        runCatching {
            val json = org.json.JSONObject(stored)
            json.keys().forEach { key -> json.optLong(key).takeIf { it != 0L }?.let { folderChannelMap[key] = it } }
        }
        folderChannelEntries = folderChannelMap.toMap()
    }

    private fun persistFolderChannel(path: String, chatId: Long) {
        folderChannelMap[path] = chatId
        persistFolderChannelsLocally()
    }

    private fun persistFolderChannelsLocally() {
        val json = org.json.JSONObject()
        folderChannelMap.forEach { (folder, id) -> json.put(folder, id) }
        getSharedPreferences("tdse_folder_channels", MODE_PRIVATE).edit().putString("channels", json.toString()).apply()
        runOnUiThread { folderChannelEntries = folderChannelMap.toMap() }
    }

    private fun syncFolderManifestBlocking() {
        val chatId = savedMessagesChatId
        require(chatId != 0L) { "Saved Messages belum siap untuk menyimpan indeks folder." }
        val snapshot = folderChannelMap.toMap()
        if (snapshot.isEmpty()) return
        val latch = java.util.concurrent.CountDownLatch(1)
        var success = false
        var failure: String? = null
        engine?.saveDriveManifest(chatId, snapshot) { ok, error ->
            success = ok
            failure = error
            latch.countDown()
        } ?: error("Mesin Telegram belum siap.")
        if (!latch.await(120, java.util.concurrent.TimeUnit.SECONDS)) error("Waktu sinkronisasi indeks folder habis.")
        if (!success) error(failure ?: "Telegram gagal menyimpan indeks folder.")
        runOnUiThread { transferMessage = "Indeks folder tersimpan di Telegram (${snapshot.size} folder)." }
    }

    private fun ensureFolderChannel(path: String): Long = synchronized(folderChannelMap) {
        folderChannelMap[path]?.let { return@synchronized it }
        val latch = java.util.concurrent.CountDownLatch(1)
        var createdId = 0L
        var failure: String? = null
        val title = path.substringAfterLast("/").take(128).ifBlank { "Folder" }
        engine?.createPrivateChannel(title, "TDSE folder: $path") { id, error ->
            createdId = id ?: 0L
            failure = error
            if (createdId != 0L) { persistFolderChannel(path, createdId); engine?.registerFolderChannels(listOf(createdId)) }
            latch.countDown()
        } ?: error("Mesin Telegram belum siap")
        if (!latch.await(90, java.util.concurrent.TimeUnit.SECONDS)) error("Waktu pembuatan channel habis: $path")
        if (createdId == 0L) error(failure ?: "Gagal membuat channel: $path")
        createdId
    }
    private fun createFolderChannel(name: String) {
        val segments = name.trim().trim('/').split('/').map { it.trim() }.filter { it.isNotBlank() }
        if (segments.isEmpty() || segments.any { it.length > 128 }) { errorMessage = "Nama folder harus 1–128 karakter per tingkat."; return }
        if (authorizationState != "authorizationStateReady") { errorMessage = "Hubungkan Telegram terlebih dahulu."; return }
        val fullPath = segments.joinToString("/")
        Thread {
            runCatching {
                var current = ""
                segments.forEach { segment ->
                    current = if (current.isBlank()) segment else "$current/$segment"
                    ensureFolderChannel(current)
                }
                syncFolderManifestBlocking()
                runOnUiThread { transferMessage = "Folder $fullPath berhasil dibuat dan indeksnya dicadangkan ke Telegram." }
            }.onFailure { error -> runOnUiThread { errorMessage = error.message ?: "Gagal membuat folder/channel." } }
        }.start()
    }
    private fun renameFolderPath(path: String, requestedName: String) {
        val name = requestedName.trim().replace('/', '_').replace('\\', '_')
        if (name.isBlank() || name.length > 128) { errorMessage = "Nama folder harus 1–128 karakter."; return }
        val parent = path.substringBeforeLast('/', "")
        val target = if (parent.isBlank()) name else "$parent/$name"
        remapFolderPath(path, target)
    }

    private fun moveFolderPath(path: String, requestedParent: String) {
        val parent = requestedParent.trim().trim('/')
        if (parent.isNotBlank() && !folderChannelMap.containsKey(parent)) {
            errorMessage = "Folder tujuan belum ada. Buat folder tujuan terlebih dahulu."
            return
        }
        val leaf = path.substringAfterLast('/')
        val target = if (parent.isBlank()) leaf else "$parent/$leaf"
        remapFolderPath(path, target)
    }

    /** Rename/move a folder and all descendants without changing Telegram Chat IDs. */
    private fun remapFolderPath(oldPath: String, newPath: String) {
        if (oldPath == newPath) return
        Thread {
            val before = folderChannelMap.toMap()
            try {
                synchronized(folderChannelMap) {
                    val affected = before.filterKeys { it == oldPath || it.startsWith("$oldPath/") }
                    require(affected.isNotEmpty()) { "Folder tidak ditemukan." }
                    require(!newPath.startsWith("$oldPath/")) { "Folder tidak dapat dipindahkan ke dalam dirinya sendiri." }
                    val replacements = affected.mapKeys { (key, _) -> newPath + key.removePrefix(oldPath) }
                    val collisions = replacements.keys.filter { it in before.keys && it !in affected.keys }
                    require(collisions.isEmpty()) { "Nama/path tujuan sudah digunakan." }
                    affected.keys.forEach { folderChannelMap.remove(it) }
                    folderChannelMap.putAll(replacements)
                }
                persistFolderChannelsLocally()
                syncFolderManifestBlocking()
                runOnUiThread {
                    if (activeFolderPath == oldPath || activeFolderPath.startsWith("$oldPath/")) {
                        val updated = newPath + activeFolderPath.removePrefix(oldPath)
                        activeFolderPath = updated
                        activeFolderChatId = folderChannelMap[updated] ?: 0L
                        if (activeFolderChatId != 0L) openFolderChannel(updated, activeFolderChatId)
                    }
                    transferMessage = "Struktur folder berhasil diperbarui dan dicadangkan ke Telegram."
                }
            } catch (error: Throwable) {
                folderChannelMap.clear()
                folderChannelMap.putAll(before)
                persistFolderChannelsLocally()
                runOnUiThread { errorMessage = error.message ?: "Gagal memperbarui struktur folder." }
            }
        }.start()
    }

    private fun openFolderChannel(path: String, chatId: Long) {
        if (chatId == 0L) return
        activeFolderPath = path
        activeFolderChatId = chatId
        remoteFiles = emptyList()
        historyOldestMessageId = 0L
        historyHasMore = false
        historyLoading = true
        engine?.registerFolderChannels(listOf(chatId))
        engine?.requestChatHistory(chatId, 0L, 100) ?: run { historyLoading = false }
    }

    private fun openSavedMessages() {
        activeFolderPath = ""
        activeFolderChatId = 0L
        remoteFiles = emptyList()
        historyOldestMessageId = 0L
        historyHasMore = false
        historyLoading = true
        if (savedMessagesChatId != 0L) engine?.requestChatHistory(savedMessagesChatId, 0L, 100) ?: run { historyLoading = false }
    }
    private fun cancelDownload(record: TransferRecord) {
        if (record.direction != TransferDirection.DOWNLOAD || record.state != TransferState.RUNNING) return
        val fileId = retryableDownloads[record.id] ?: record.remoteFileId
        if (fileId == null) { errorMessage = "Referensi file Telegram tidak tersedia untuk membatalkan unduhan."; return }
        runCatching {
            engine?.cancelDownload(fileId) ?: error("Mesin Telegram belum siap")
            downloadHistoryIds.remove(fileId)
            retryableDownloads.remove(record.id)
            transferHistory.update(record.id, TransferState.CANCELLED, record.transferredBytes, record.totalBytes, "Dibatalkan oleh pengguna")
            refreshTransferHistory()
            transferMessage = "Unduhan dibatalkan: " + record.fileName
        }.onFailure { error -> errorMessage = error.message ?: "Tidak dapat membatalkan unduhan" }
    }

    private fun retryDownload(record: TransferRecord) {
        if (record.direction != TransferDirection.DOWNLOAD || record.state != TransferState.FAILED) return
        val fileId = retryableDownloads[record.id] ?: record.remoteFileId
        if (fileId == null) {
            errorMessage = "Referensi file Telegram tidak tersedia lagi. Buka File Manager dan mulai unduhan kembali."
            return
        }
        runCatching {
            transferHistory.update(record.id, TransferState.RUNNING, record.transferredBytes, record.totalBytes)
            downloadHistoryIds[fileId] = record.id
            refreshTransferHistory()
            transferMessage = "Mencoba ulang unduhan: ${record.fileName}"
            engine?.downloadFile(fileId) ?: error("Mesin Telegram belum siap")
        }.onFailure { error ->
            downloadHistoryIds.remove(fileId)
            transferHistory.update(record.id, TransferState.FAILED, record.transferredBytes,
                record.totalBytes, error.message ?: "Unduhan ulang gagal")
            refreshTransferHistory()
            errorMessage = error.message ?: "Unduhan ulang gagal"
        }
    }


    private fun restoreRetryableUploads() {
        transferHistory.recent(500)
            .filter { it.direction == TransferDirection.UPLOAD && it.state in setOf(TransferState.QUEUED, TransferState.FAILED, TransferState.RUNNING) }
            .forEach { record ->
                val path = record.sourcePath ?: return@forEach
                val file = File(path)
                if (file.isFile && file.length() > 0L) {
                    if (record.state != TransferState.FAILED) {
                        transferHistory.update(record.id, TransferState.FAILED, record.transferredBytes,
                            record.totalBytes, "Antrean upload terhenti saat aplikasi ditutup. File sumber dipertahankan; tekan Coba lagi.")
                    }
                    retryableUploads[record.id] = file.canonicalPath to record.mimeType.orEmpty()
                } else {
                    transferHistory.updateUploadSource(record.id, null, null)
                }
            }
    }

    private fun retryUpload(record: TransferRecord) {
        if (record.direction != TransferDirection.UPLOAD || record.state != TransferState.FAILED) return
        val source = retryableUploads[record.id]
        if (source == null) {
            errorMessage = "File sumber unggahan tidak tersedia lagi. Pilih ulang file dari perangkat."
            return
        }
        val file = File(source.first)
        if (!file.isFile || file.length() <= 0L) {
            retryableUploads.remove(record.id)
            errorMessage = "File sementara sudah tidak tersedia. Pilih ulang file untuk mengunggah."
            return
        }
        runCatching {
            transferHistory.update(record.id, TransferState.RUNNING, 0L, file.length())
            uploadHistoryByPath[source.first] = record.id
            refreshTransferHistory()
            transferMessage = "Mencoba ulang unggahan: ${record.fileName}"
            engine?.uploadMedia(source.first, source.second) ?: error("Mesin Telegram belum siap")
        }.onFailure { error ->
            transferHistory.update(record.id, TransferState.FAILED, 0L, file.length(), error.message ?: "Unggah ulang gagal")
            refreshTransferHistory()
            errorMessage = error.message ?: "Unggah ulang gagal"
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return uri.lastPathSegment ?: "file"
    }

    private fun ensureFileExtension(name: String, mimeType: String): String {
        val cleanName = name.substringAfterLast('/')
        if (cleanName.substringAfterLast('.', "").isNotBlank() && cleanName.contains('.')) return cleanName
        val extension = android.webkit.MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(mimeType.lowercase())
        return if (!extension.isNullOrBlank()) "$cleanName.$extension" else cleanName
    }

    private fun canAuthenticate(): Boolean {
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        else BiometricManager.Authenticators.BIOMETRIC_STRONG
        return BiometricManager.from(this).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun authenticate() {
        if (promptInProgress || !lockState.enabled) return
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        else BiometricManager.Authenticators.BIOMETRIC_STRONG
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) return
        promptInProgress = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    promptInProgress = false
                    unlockedState = true
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    promptInProgress = false
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) unlockedState = false
                }
                override fun onAuthenticationFailed() { unlockedState = false }
            })
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Buka TDSE")
            .setSubtitle("Verifikasi identitas untuk mengakses ruang penyimpanan")
            .setAllowedAuthenticators(authenticators)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) builder.setNegativeButtonText("Batal")
        prompt.authenticate(builder.build())
    }

    override fun onDestroy() {
        if (isFinishing && !logoutRequested) engine?.close()
        super.onDestroy()
    }

    override fun onStop() {
        if (::lockState.isInitialized && lockState.enabled) unlockedState = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::lockState.isInitialized && lockState.enabled && !unlockedState) window.decorView.post { authenticate() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TdseHome(
    lockEnabled: Boolean,
    unlocked: Boolean,
    connectionState: String,
    authorizationState: String,
    errorMessage: String,
    transferMessage: String,
    savedApiId: String,
    apiHashSaved: Boolean,
    savedMessagesReady: Boolean,
    savedMessagesChatId: Long,
    remoteFiles: List<RemoteFile>,
    fullPhotoPreviewPath: String?,
    fullVideoPreviewPath: String?,
    historyHasMore: Boolean,
    historyLoading: Boolean,
    downloadedPath: String?,
    downloadedName: String,
    transferHistoryRecords: List<TransferRecord>,
    onRetryUpload: (TransferRecord) -> Unit,
    onRetryDownload: (TransferRecord) -> Unit,
    onCancelDownload: (TransferRecord) -> Unit,
    onLockChanged: (Boolean) -> Unit,
    onUnlock: () -> Unit,
    onConnect: (String, String) -> Unit,
    onPhone: (String) -> Unit,
    onCode: (String) -> Unit,
    onPassword: (String) -> Unit,
    onEmail: (String) -> Unit,
    onEmailCode: (String) -> Unit,
    onRegister: (String, String) -> Unit,
    onLogout: () -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onSearchAll: (String, (List<RemoteFile>, String?) -> Unit) -> Unit,
    onUpload: (List<Uri>) -> Unit,
    onUploadFolder: (Uri) -> Unit,
    folderChannels: Map<String, Long>,
    activeFolderPath: String,
    onCreateFolder: (String) -> Unit,
    onOpenFolder: (String, Long) -> Unit,
    onRenameFolder: (String, String) -> Unit,
    onMoveFolder: (String, String) -> Unit,
    onOpenSavedMessages: () -> Unit,
    onPreviewPhoto: (RemoteFile) -> Unit,
    onPreviewVideo: (RemoteFile) -> Unit,
    onDownload: (RemoteFile) -> Unit,
    onDelete: (List<RemoteFile>) -> Unit,
    onTransferFile: (List<RemoteFile>, Long, Boolean) -> Unit,
    onRenameFile: (RemoteFile, String) -> Unit
) {
    var selectedUris by remember { mutableStateOf(emptyList<Uri>()) }
    var selectedFolderUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFolderName by remember { mutableStateOf("") }
    var newFolderName by remember { mutableStateOf("") }
    var folderEditTarget by remember { mutableStateOf<String?>(null) }
    var folderEditMode by remember { mutableStateOf("rename") }
    var folderEditText by remember { mutableStateOf("") }
    var selectedPage by remember { mutableIntStateOf(1) }
    val pageScrollState = rememberScrollState()
    LaunchedEffect(selectedPage) { pageScrollState.scrollTo(0) }
    var fileSearch by remember { mutableStateOf("") }
    var globalSearchText by remember { mutableStateOf("") }
    var globalSearchResults by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var globalSearchBusy by remember { mutableStateOf(false) }
    var globalSearchMessage by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf("Semua") }
    var newestFirst by remember { mutableStateOf(true) }
    var sortMode by remember { mutableStateOf("Terbaru") }
    var detailFile by remember { mutableStateOf<RemoteFile?>(null) }
    var pendingTransferFiles by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var pendingMoveMode by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<RemoteFile?>(null) }
    var renameText by remember { mutableStateOf("") }
    var selectedMessageIds by remember { mutableStateOf(setOf<Long>()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var gridMode by remember { mutableStateOf(false) }
    var previewImagePath by remember { mutableStateOf<String?>(null) }
    var previewVideoPath by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(fullPhotoPreviewPath) {
        if (fullPhotoPreviewPath != null) previewImagePath = fullPhotoPreviewPath
    }
    LaunchedEffect(fullVideoPreviewPath) {
        if (fullVideoPreviewPath != null) previewVideoPath = fullVideoPreviewPath
    }
    var apiId by remember(savedApiId) { mutableStateOf(savedApiId) }
    var apiHash by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var emailCode by remember { mutableStateOf("") }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var termsAccepted by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedFolderUri = uri
            selectedFolderName = runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':').substringAfterLast('/') }.getOrDefault("Folder").ifBlank { "Folder" }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        selectedUris = uris
    }
    val saveDownload = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { destination ->
        val source = downloadedPath
        if (destination != null && source != null) {
            Thread {
                runCatching {
                    FileInputStream(File(source)).use { input ->
                        context.contentResolver.openOutputStream(destination)?.use { output -> input.copyTo(output) }
                            ?: error("Tidak dapat menyimpan file tujuan")
                    }
                }
            }.start()
        }
    }

    MaterialTheme {
        Scaffold(topBar = { TopAppBar(title = { Text("TDSE Drive") }) }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 12.dp).verticalScroll(pageScrollState), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!unlocked) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            androidx.compose.material3.Icon(Icons.Rounded.Lock, contentDescription = null)
                            Text("TDSE terkunci", style = MaterialTheme.typography.titleLarge)
                            Text("Autentikasi biometrik atau kredensial perangkat diperlukan sebelum data ditampilkan.")
                            Button(onClick = onUnlock) { Text("Coba buka lagi") }
                        }
                    }
                } else {
                    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("TDSE Drive", style = MaterialTheme.typography.headlineSmall)
                                    Text("Penyimpanan pribadi berbasis Telegram", style = MaterialTheme.typography.bodyMedium)
                                }
                                androidx.compose.material3.Icon(Icons.Rounded.Cloud, contentDescription = null, modifier = Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.AssistChip(onClick = { selectedPage = 2 },
                                    label = { Text(if (authorizationState == "authorizationStateReady") "Telegram terhubung" else "Belum terhubung") },
                                    leadingIcon = { androidx.compose.material3.Icon(Icons.Rounded.Cloud, contentDescription = null) })
                                Text(connectionState, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Folder", style = MaterialTheme.typography.labelMedium)
                                Text("${folderChannels.size}", style = MaterialTheme.typography.headlineSmall)
                                Text("Lokasi Drive", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("File terbuka", style = MaterialTheme.typography.labelMedium)
                                Text("${remoteFiles.size}", style = MaterialTheme.typography.headlineSmall)
                                Text(if (activeFolderPath.isBlank()) "Pesan Tersimpan" else activeFolderPath.substringAfterLast('/'), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.FilterChip(selected = selectedPage == 1, onClick = { selectedPage = 1 },
                            label = { Text("Drive") }, leadingIcon = { androidx.compose.material3.Icon(Icons.Rounded.Folder, contentDescription = null) })
                        androidx.compose.material3.FilterChip(selected = selectedPage == 2, onClick = { selectedPage = 2 },
                            label = { Text("Pengaturan API") }, leadingIcon = { androidx.compose.material3.Icon(Icons.Rounded.Settings, contentDescription = null) })
                    }

                    if (selectedPage == 2) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                androidx.compose.material3.Icon(Icons.Rounded.Security, contentDescription = null)
                                Text("Kunci aplikasi", style = MaterialTheme.typography.titleMedium)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(if (lockEnabled) "Aktif" else "Nonaktif")
                                Switch(checked = lockEnabled, onCheckedChange = onLockChanged)
                            }
                            Text("Screenshot dan pratinjau aplikasi di layar terbaru diblokir.", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Hubungkan akun Telegram", style = MaterialTheme.typography.titleMedium)
                            Text("Buat API ID dan API hash milik Anda di my.telegram.org. API hash disimpan terenkripsi.",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(apiId, { apiId = it.filter { digit -> digit.isDigit() } },
                                label = { Text("Telegram API ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(apiHash, { apiHash = it },
                                label = { Text(if (apiHashSaved) "API hash tersimpan (isi untuk mengganti)" else "Telegram API hash") },
                                visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                            Button(onClick = { onConnect(apiId, apiHash); apiHash = "" }, modifier = Modifier.fillMaxWidth()) { Text("Hubungkan") }
                        }
                    }

                    when (authorizationState) {
                        "authorizationStateWaitPhoneNumber" -> AuthEntry("Nomor telepon", phone, { phone = it },
                            "Contoh +628123456789", { onPhone(phone); phone = "" }, "Kirim kode")
                        "authorizationStateWaitCode" -> AuthEntry("Kode Telegram", code, { code = it },
                            "Kode verifikasi", { onCode(code); code = "" }, "Verifikasi kode")
                        "authorizationStateWaitPassword" -> AuthEntry("Password dua langkah", password, { password = it },
                            "Password Telegram", { onPassword(password); password = "" }, "Verifikasi password", secret = true)
                        "authorizationStateWaitEmailAddress" -> AuthEntry("Verifikasi email", email, { email = it },
                            "Alamat email", { onEmail(email); email = "" }, "Kirim kode email")
                        "authorizationStateWaitEmailCode" -> AuthEntry("Kode verifikasi email", emailCode, { emailCode = it },
                            "Kode dari email", { onEmailCode(emailCode); emailCode = "" }, "Verifikasi email")
                        "authorizationStateWaitRegistration" -> Card {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Pendaftaran akun Telegram", style = MaterialTheme.typography.titleMedium)
                                Text("Akun ini belum terdaftar. Baca ketentuan Telegram sebelum melanjutkan.")
                                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                                Text("Buka Ketentuan Layanan Telegram", color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { runCatching { uriHandler.openUri("https://telegram.org/tos") } })
                                OutlinedTextField(firstName, { firstName = it }, label = { Text("Nama depan") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(lastName, { lastName = it }, label = { Text("Nama belakang (opsional)") }, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Switch(checked = termsAccepted, onCheckedChange = { termsAccepted = it })
                                    Text("Saya menyetujui Ketentuan Layanan Telegram")
                                }
                                Button(onClick = { onRegister(firstName, lastName) },
                                    enabled = termsAccepted && firstName.isNotBlank()) { Text("Daftarkan akun") }
                            }
                        }
                        "authorizationStateWaitOtherDeviceConfirmation" -> Card {
                            Column(Modifier.padding(16.dp)) {
                                Text("Konfirmasi dari perangkat lain", style = MaterialTheme.typography.titleMedium)
                                Text("Selesaikan konfirmasi masuk pada perangkat Telegram yang sudah aktif.")
                            }
                        }
                    }

                    if (errorMessage.isNotBlank()) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Text(errorMessage, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }


                    if (selectedPage == 1) {
                        Card {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Tambah ke Drive", style = MaterialTheme.typography.titleMedium)
                                        Text("Unggah file atau satu folder beserta isinya", style = MaterialTheme.typography.bodySmall)
                                    }
                                    androidx.compose.material3.Icon(Icons.Rounded.AddToDrive, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                                        androidx.compose.material3.Icon(Icons.Rounded.Upload, contentDescription = null)
                                        Text(" File")
                                    }
                                    androidx.compose.material3.OutlinedButton(onClick = { folderPicker.launch(null) }, modifier = Modifier.weight(1f)) {
                                        androidx.compose.material3.Icon(Icons.Rounded.Folder, contentDescription = null)
                                        Text(" Folder")
                                    }
                                }
                                if (selectedUris.isNotEmpty()) {
                                    Text("${selectedUris.size} file dipilih", style = MaterialTheme.typography.bodySmall)
                                    Button(
                                        onClick = { onUpload(selectedUris); selectedUris = emptyList() },
                                        enabled = authorizationState == "authorizationStateReady",
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Mulai upload file") }
                                }
                                if (selectedFolderUri != null) {
                                    Text("Folder dipilih: $selectedFolderName", style = MaterialTheme.typography.bodySmall)
                                    Button(
                                        onClick = {
                                            selectedFolderUri?.let(onUploadFolder)
                                            selectedFolderUri = null
                                            selectedFolderName = ""
                                        },
                                        enabled = authorizationState == "authorizationStateReady",
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Mulai upload folder") }
                                }
                                if (transferMessage.isNotBlank()) Text(transferMessage, style = MaterialTheme.typography.bodySmall)
                                val uploads = transferHistoryRecords.filter { it.direction == TransferDirection.UPLOAD }.take(8)
                                if (uploads.isNotEmpty()) {
                                    Text("Progres upload", style = MaterialTheme.typography.titleSmall)
                                    uploads.forEach { record ->
                                        val percent = if (record.totalBytes > 0L) (record.transferredBytes * 100L / record.totalBytes).coerceIn(0L, 100L) else 0L
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(record.fileName, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                            androidx.compose.material3.LinearProgressIndicator(
                                                progress = { if (record.state == TransferState.COMPLETED) 1f else percent / 100f },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(
                                                    "${percent}% · ${android.text.format.Formatter.formatFileSize(context, record.transferredBytes)} / ${android.text.format.Formatter.formatFileSize(context, record.totalBytes)}",
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                                Text(
                                                    when (record.state) {
                                                        TransferState.COMPLETED -> "Selesai"
                                                        TransferState.FAILED -> "Gagal"
                                                        TransferState.CANCELLED -> "Dibatalkan"
                                                        TransferState.QUEUED -> "Antrean"
                                                        else -> "Mengunggah"
                                                    },
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                            if (record.state == TransferState.FAILED) {
                                                TextButton(onClick = { onRetryUpload(record) }) { Text("Coba lagi") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (authorizationState == "authorizationStateReady" && selectedPage == 1) {
                        Card {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Folder saya", style = MaterialTheme.typography.titleMedium)
                                        Text("Folder disimpan pada channel Telegram masing-masing", style = MaterialTheme.typography.bodySmall)
                                    }
                                    androidx.compose.material3.Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                                }
                                Text("Channel boleh diarsipkan di Telegram. TDSE tetap mengaksesnya melalui Chat ID yang tersimpan.", style = MaterialTheme.typography.bodySmall)
                                OutlinedTextField(value = newFolderName, onValueChange = { newFolderName = it }, label = { Text("Nama folder baru") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Button(onClick = { onCreateFolder(newFolderName); newFolderName = "" }, enabled = newFolderName.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Buat folder + channel Telegram") }
                                if (folderChannels.isEmpty()) {
                                    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.large) {
                                        Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            androidx.compose.material3.Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                                            Text("Drive masih kosong", style = MaterialTheme.typography.titleSmall)
                                            Text("Buat folder pertama untuk mulai mengatur file.", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                                folderChannels.toSortedMap().toList().chunked(2).forEach { pair ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        pair.forEach { (folder, chatId) ->
                                            Card(
                                                modifier = Modifier.weight(1f).clickable { onOpenFolder(folder, chatId) },
                                                colors = CardDefaults.cardColors(
                                                    containerColor = if (activeFolderPath == folder) MaterialTheme.colorScheme.secondaryContainer
                                                    else MaterialTheme.colorScheme.surfaceVariant
                                                )
                                            ) {
                                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    androidx.compose.material3.Icon(Icons.Rounded.Folder, contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary)
                                                    Text(folder.substringAfterLast('/'), maxLines = 1, style = MaterialTheme.typography.titleSmall)
                                                    Text(folder, maxLines = 2, style = MaterialTheme.typography.labelSmall)
                                                    Text(if (activeFolderPath == folder) "Sedang dibuka" else "Buka folder",
                                                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        TextButton(onClick = {
                                                            folderEditTarget = folder
                                                            folderEditMode = "rename"
                                                            folderEditText = folder.substringAfterLast('/')
                                                        }) { Text("Nama") }
                                                        TextButton(onClick = {
                                                            folderEditTarget = folder
                                                            folderEditMode = "move"
                                                            folderEditText = folder.substringBeforeLast('/', "")
                                                        }) { Text("Pindah") }
                                                    }
                                                }
                                            }
                                        }
                                        if (pair.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    if (folderEditTarget != null) {
                        val target = folderEditTarget!!
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { folderEditTarget = null },
                            title = { Text(if (folderEditMode == "rename") "Ubah nama folder" else "Pindahkan folder") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(target)
                                    OutlinedTextField(
                                        value = folderEditText,
                                        onValueChange = { folderEditText = it },
                                        label = { Text(if (folderEditMode == "rename") "Nama baru" else "Path folder tujuan (kosong = Drive utama)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (folderEditMode == "move") Text("Chat ID Telegram tetap sama; hanya lokasi folder di TDSE yang berubah.", style = MaterialTheme.typography.bodySmall)
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    if (folderEditMode == "rename") onRenameFolder(target, folderEditText)
                                    else onMoveFolder(target, folderEditText)
                                    folderEditTarget = null
                                }, enabled = folderEditText.isNotBlank() || folderEditMode == "move") { Text("Simpan") }
                            },
                            dismissButton = { TextButton(onClick = { folderEditTarget = null }) { Text("Batal") } }
                        )
                    }
                    if (selectedPage == 1 && authorizationState == "authorizationStateReady" && !savedMessagesReady) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Menyiapkan Drive Telegram…", style = MaterialTheme.typography.titleMedium)
                                Text("Login Telegram sudah berhasil, tetapi TDSE belum menerima ID Pesan Tersimpan. Daftar file dan folder belum bisa ditampilkan.", style = MaterialTheme.typography.bodySmall)
                                Text("Status koneksi: $connectionState", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (savedMessagesReady && selectedPage == 1) {
                        Card {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    androidx.compose.material3.Icon(Icons.Rounded.Cloud, contentDescription = null)
                                    Text(if (activeFolderPath.isBlank()) "File Manager · Pesan Tersimpan" else "File Manager · $activeFolderPath", style = MaterialTheme.typography.titleMedium)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = onOpenSavedMessages) { Text("Drive") }
                                    if (activeFolderPath.isNotBlank()) {
                                        activeFolderPath.split('/').fold("") { parent, segment ->
                                            val path = if (parent.isBlank()) segment else "${parent}/${segment}"
                                            Text("/", style = MaterialTheme.typography.bodySmall)
                                            TextButton(onClick = { folderChannels[path]?.let { onOpenFolder(path, it) } }) { Text(segment) }
                                            path
                                        }
                                    }
                                }
                                Text("Penyimpanan Telegram · ${if (activeFolderPath.isBlank()) "Pesan Tersimpan" else activeFolderPath}", style = MaterialTheme.typography.bodySmall)
                                Text("Daftar ini membaca file langsung dari channel Telegram yang dipilih.", style = MaterialTheme.typography.bodySmall)
                                if (activeFolderPath.isBlank()) Text("Pesan Tersimpan adalah Cloud Chat, bukan Secret Chat end-to-end. Hindari menyimpan dokumen yang sangat sensitif.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                OutlinedTextField(value = globalSearchText, onValueChange = { globalSearchText = it },
                                    label = { Text("Cari file di seluruh Drive") },
                                    leadingIcon = { androidx.compose.material3.Icon(Icons.Rounded.Search, contentDescription = null) },
                                    singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = fileSearch, onValueChange = { fileSearch = it },
                                    label = { Text("Saring folder yang sedang dibuka") },
                                    leadingIcon = { androidx.compose.material3.Icon(Icons.Rounded.FilterList, contentDescription = null) },
                                    singleLine = true, modifier = Modifier.fillMaxWidth())
                                Button(
                                    onClick = {
                                        globalSearchBusy = true
                                        globalSearchResults = emptyList()
                                        globalSearchMessage = "Mencari hingga 500 pesan terbaru di setiap lokasi Telegram…"
                                        onSearchAll(globalSearchText) { results, error ->
                                            globalSearchResults = results.filter { file ->
                                                when (categoryFilter) {
                                                    "Foto" -> file.mediaType == "messagePhoto"
                                                    "Video" -> file.mediaType in setOf("messageVideo", "messageVideoNote", "messageAnimation")
                                                    "Audio" -> file.mediaType in setOf("messageAudio", "messageVoiceNote")
                                                    "Dokumen" -> file.mediaType == "messageDocument"
                                                    else -> true
                                                }
                                            }
                                            globalSearchBusy = false
                                            globalSearchMessage = if (error == null) "Ditemukan ${globalSearchResults.size} file." else "Pencarian selesai sebagian: ${globalSearchResults.size} file. $error"
                                        }
                                    },
                                    enabled = globalSearchText.isNotBlank() && !globalSearchBusy && authorizationState == "authorizationStateReady",
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (globalSearchBusy) "Mencari…" else "Cari di semua folder") }
                                if (globalSearchMessage.isNotBlank()) Text(globalSearchMessage, style = MaterialTheme.typography.bodySmall)
                                if (globalSearchResults.isNotEmpty()) {
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("Hasil pencarian global", style = MaterialTheme.typography.titleSmall)
                                            globalSearchResults.forEach { result ->
                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(result.fileName, style = MaterialTheme.typography.bodyMedium)
                                                    val location = folderChannels.entries.firstOrNull { it.value == result.chatId }?.key ?: if (result.chatId == savedMessagesChatId) "Pesan Tersimpan" else "Channel Telegram"
                                                    Text("$location · ${android.text.format.Formatter.formatFileSize(context, result.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        TextButton(onClick = { detailFile = result }) { Text("Detail") }
                                                        TextButton(onClick = { onDownload(result) }) { Text("Unduh") }
                                                        if (result.mediaType == "messagePhoto") TextButton(onClick = { onPreviewPhoto(result) }) { Text("Pratinjau") }
                                                        else if (result.mediaType in setOf("messageVideo", "messageVideoNote", "messageAnimation")) TextButton(onClick = { onPreviewVideo(result) }) { Text("Putar") }
                                                    }
                                                }
                                                androidx.compose.material3.HorizontalDivider()
                                            }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Semua", "Foto", "Video", "Dokumen", "Audio").forEach { category ->
                                        androidx.compose.material3.FilterChip(selected = categoryFilter == category, onClick = { categoryFilter = category }, label = { Text(category) })
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Urutkan", style = MaterialTheme.typography.labelMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        TextButton(onClick = { sortMode = when (sortMode) { "Terbaru" -> "Nama"; "Nama" -> "Ukuran"; else -> "Terbaru" } }) { Text(sortMode) }
                                        TextButton(onClick = { newestFirst = !newestFirst }) { Text(if (newestFirst) "↓" else "↑") }
                                        TextButton(onClick = { gridMode = !gridMode }) { Text(if (gridMode) "Daftar" else "Grid") }
                                    }
                                }
                                Text("${remoteFiles.size} file", style = MaterialTheme.typography.bodySmall)
                                val visibleFiles = remoteFiles.filter { file ->
                                    val matchesName = file.fileName.contains(fileSearch, ignoreCase = true)
                                    val matchesCategory = when (categoryFilter) {
                                        "Foto" -> file.mediaType == "messagePhoto"
                                        "Video" -> file.mediaType in setOf("messageVideo", "messageVideoNote", "messageAnimation")
                                        "Audio" -> file.mediaType in setOf("messageAudio", "messageVoiceNote")
                                        "Dokumen" -> file.mediaType == "messageDocument"
                                        else -> true
                                    }
                                    matchesName && matchesCategory
}.let { list ->
                                    val ordered = when (sortMode) {
                                        "Nama" -> list.sortedBy { it.fileName.lowercase() }
                                        "Ukuran" -> list.sortedBy { it.sizeBytes }
                                        else -> list.sortedBy { it.messageId }
                                    }
                                    if (newestFirst) ordered.reversed() else ordered
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    TextButton(onClick = {
                                        selectedMessageIds = if (selectedMessageIds.size == visibleFiles.size) emptySet()
                                        else visibleFiles.map { it.messageId }.toSet()
                                    }) { Text(if (visibleFiles.isNotEmpty() && selectedMessageIds.size == visibleFiles.size) "Batalkan pilihan" else "Pilih semua") }
                                    Text("${selectedMessageIds.size} dipilih", style = MaterialTheme.typography.bodySmall)
                                }
                                if (selectedMessageIds.isNotEmpty()) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(onClick = { pendingTransferFiles = visibleFiles.filter { it.messageId in selectedMessageIds }; pendingMoveMode = false }) { Text("Salin") }
                                        TextButton(onClick = { pendingTransferFiles = visibleFiles.filter { it.messageId in selectedMessageIds }; pendingMoveMode = true }) { Text("Pindahkan") }
                                        TextButton(onClick = { showDeleteConfirm = true }) { Text("Hapus") }
                                    }
                                }
                                if (visibleFiles.isEmpty()) Text("Tidak ada file yang cocok dengan filter.")
                                if (gridMode) {
                                    visibleFiles.chunked(2).forEach { pair ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            pair.forEach { file ->
                                                Card(Modifier.weight(1f)) {
                                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        TelegramThumbnail(file) { if (file.mediaType == "messagePhoto") onPreviewPhoto(file) else if (file.mediaType in setOf("messageVideo", "messageVideoNote", "messageAnimation")) onPreviewVideo(file) else previewImagePath = file.thumbnailPath }
                                                        Text(file.fileName, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                                                        if (file.caption.isNotBlank()) Text(file.caption, maxLines = 2, style = MaterialTheme.typography.labelSmall)
                                                        if (file.dateUnix > 0L) Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(file.dateUnix * 1000L)), style = MaterialTheme.typography.labelSmall)
                                                        Text(android.text.format.Formatter.formatFileSize(context, file.sizeBytes), style = MaterialTheme.typography.bodySmall)
                                                        androidx.compose.material3.Checkbox(checked = file.messageId in selectedMessageIds, onCheckedChange = { checked ->
                                                            selectedMessageIds = if (checked) selectedMessageIds + file.messageId else selectedMessageIds - file.messageId
                                                        })
                                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                            TextButton(onClick = { detailFile = file }) { Text("Detail") }
                                                            TextButton(onClick = { onDownload(file) }) { Text("Unduh") }
                                                        }
                                                    }
                                                }
                                            }
                                            if (pair.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                                        }
                                    }
                                } else visibleFiles.forEach { file ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        androidx.compose.material3.Checkbox(checked = file.messageId in selectedMessageIds, onCheckedChange = { checked ->
                                            selectedMessageIds = if (checked) selectedMessageIds + file.messageId else selectedMessageIds - file.messageId
                                        })
                                        TelegramThumbnail(file) { if (file.mediaType == "messagePhoto") onPreviewPhoto(file) else if (file.mediaType in setOf("messageVideo", "messageVideoNote", "messageAnimation")) onPreviewVideo(file) else previewImagePath = file.thumbnailPath }
                                        Column(Modifier.weight(1f)) {
                                            Text(file.fileName, style = MaterialTheme.typography.bodyMedium)
                                            Text("${file.mediaType.removePrefix("message")} · ${android.text.format.Formatter.formatFileSize(context, file.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                                            if (file.caption.isNotBlank()) Text("Folder: ${file.caption}", style = MaterialTheme.typography.labelSmall, maxLines = 2)
                                            if (file.dateUnix > 0L) Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(file.dateUnix * 1000L)), style = MaterialTheme.typography.labelSmall)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            TextButton(onClick = { detailFile = file }) { Text("Detail") }
                                            TextButton(onClick = { onDownload(file) }) { Text("Unduh") }
                                        }
                                    }
                                    androidx.compose.material3.HorizontalDivider()
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(onClick = onRefresh, enabled = !historyLoading, modifier = Modifier.weight(1f)) { Text("Perbarui daftar") }
                                    if (historyHasMore) Button(onClick = onLoadMore, enabled = !historyLoading, modifier = Modifier.weight(1f)) { Text("Muat lebih lama") }
                                }
                                if (historyLoading) Text("Memperbarui riwayat Telegram…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (detailFile != null) {
                        val file = detailFile!!
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { detailFile = null },
                            title = { Text(file.fileName, maxLines = 2) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Jenis: ${file.mediaType.removePrefix("message")}")
                                    Text("Ukuran: ${android.text.format.Formatter.formatFileSize(context, file.sizeBytes)}")
                                    Text("ID pesan: ${file.messageId}")
                                    if (file.dateUnix > 0L) Text("Tanggal: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(file.dateUnix * 1000L))}")
                                    if (file.caption.isNotBlank()) Text("Keterangan: ${file.caption}")
                                    Text("Lokasi: ${if (activeFolderPath.isBlank()) "Pesan Tersimpan" else activeFolderPath}")
                                    TextButton(onClick = { pendingTransferFiles = listOf(file); pendingMoveMode = false; detailFile = null }) { Text("Salin ke folder…") }
                                    TextButton(onClick = { pendingTransferFiles = listOf(file); pendingMoveMode = true; detailFile = null }) { Text("Pindahkan ke folder…") }
                                    TextButton(onClick = { renameTarget = file; renameText = file.fileName; detailFile = null }) { Text("Ganti nama") }
                                }
                            },
                            confirmButton = { androidx.compose.material3.TextButton(onClick = { onDownload(file); detailFile = null }) { Text("Unduh") } },
                            dismissButton = { androidx.compose.material3.TextButton(onClick = { detailFile = null }) { Text("Tutup") } }
                        )
                    }

                    if (renameTarget != null) {
                        val file = renameTarget!!
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { renameTarget = null },
                            title = { Text("Ganti nama file") },
                            text = {
                                OutlinedTextField(
                                    value = renameText,
                                    onValueChange = { renameText = it },
                                    label = { Text("Nama file baru") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            confirmButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        onRenameFile(file, renameText)
                                        renameTarget = null
                                    },
                                    enabled = renameText.isNotBlank() && renameText.trim() != file.fileName
                                ) { Text("Ganti nama") }
                            },
                            dismissButton = { androidx.compose.material3.TextButton(onClick = { renameTarget = null }) { Text("Batal") } }
                        )
                    }

                    if (pendingTransferFiles.isNotEmpty()) {
                        val sourceFiles = pendingTransferFiles
                        val sourceFile = sourceFiles.first()
                        androidx.compose.ui.window.Dialog(onDismissRequest = { pendingTransferFiles = emptyList() }) {
                            Card {
                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(if (pendingMoveMode) "Pindahkan file ke…" else "Salin file ke…", style = MaterialTheme.typography.titleMedium)
                                    Text(if (sourceFiles.size == 1) "File: ${sourceFile.fileName}" else "${sourceFiles.size} file dipilih", style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = {
                                        if (sourceFile.chatId != savedMessagesChatId) onTransferFile(sourceFiles, savedMessagesChatId, pendingMoveMode)
                                        pendingTransferFiles = emptyList()
                                    }, enabled = sourceFile.chatId != 0L && sourceFile.chatId != savedMessagesChatId) { Text("Pesan Tersimpan") }
                                    folderChannels.toSortedMap().forEach { (path, chatId) ->
                                        TextButton(onClick = {
                                            if (sourceFile.chatId != chatId) onTransferFile(sourceFiles, chatId, pendingMoveMode)
                                            pendingTransferFiles = emptyList()
                                        }, modifier = Modifier.fillMaxWidth(), enabled = sourceFile.chatId != chatId) { Text(path) }
                                    }
                                    TextButton(onClick = { pendingTransferFiles = emptyList() }, modifier = Modifier.fillMaxWidth()) { Text("Batal") }
                                }
                            }
                        }
                    }

                    if (previewImagePath != null) {
                        val previewBitmap = remember(previewImagePath) {
                            previewImagePath?.let { path ->
                                runCatching { decodePreviewBitmap(path, 1600)?.asImageBitmap() }.getOrNull()
                            }
                        }
                        androidx.compose.ui.window.Dialog(onDismissRequest = { previewImagePath = null }) {
                            Card {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Pratinjau gambar", style = MaterialTheme.typography.titleMedium)
                                        TextButton(onClick = { previewImagePath = null }) { Text("Tutup") }
                                    }
                                    if (previewBitmap != null) {
                                        Image(
                                            bitmap = previewBitmap,
                                            contentDescription = "Pratinjau foto Telegram",
                                            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                    } else {
                                        Text("Thumbnail tidak dapat dibaca. Unduh file untuk membuka gambar resolusi penuh.")
                                    }
                                    Text("Foto penuh diambil langsung dari Telegram dan disimpan di cache aplikasi.", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    if (previewVideoPath != null) {
                        VideoPreviewDialog(path = previewVideoPath!!, onDismiss = { previewVideoPath = null })
                    }

                    if (showDeleteConfirm) {
                        val deleting = remoteFiles.filter { it.messageId in selectedMessageIds }
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showDeleteConfirm = false },
                            title = { Text("Hapus file dari Telegram?") },
                            text = { Text("${deleting.size} pesan akan dihapus dari Pesan Tersimpan. Tindakan ini tidak dapat dibatalkan.") },
                            confirmButton = { androidx.compose.material3.TextButton(onClick = {
                                onDelete(deleting)
                                selectedMessageIds = emptySet()
                                showDeleteConfirm = false
                            }) { Text("Hapus") } },
                            dismissButton = { androidx.compose.material3.TextButton(onClick = { showDeleteConfirm = false }) { Text("Batal") } }
                        )
                    }

                    if (authorizationState == "authorizationStateReady") {
                        Button(onClick = { showLogoutConfirm = true },
                            modifier = Modifier.fillMaxWidth()) {
                            Text("Keluar dari akun dan hapus data lokal")
                        }
                    }

                    if (showLogoutConfirm) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showLogoutConfirm = false },
                            title = { Text("Keluar dari Telegram?") },
                            text = { Text("TDLib akan mengakhiri sesi Telegram dan menghapus database serta file lokal aplikasi. Akun Telegram Anda tidak dihapus. Tindakan ini tidak dapat dibatalkan.") },
                            confirmButton = {
                                androidx.compose.material3.TextButton(onClick = {
                                    showLogoutConfirm = false
                                    onLogout()
                                }) { Text("Keluar dan hapus data") }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = { showLogoutConfirm = false }) {
                                    Text("Batal")
                                }
                            }
                        )
                    }

                    }

                    if (selectedPage == 0 && savedMessagesReady) {
                        Text("Unduh dari Telegram", style = MaterialTheme.typography.titleMedium)
                        remoteFiles.take(8).forEach { file ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text(file.fileName, maxLines = 1)
                                    Text(android.text.format.Formatter.formatFileSize(context, file.sizeBytes), style = MaterialTheme.typography.bodySmall)
                                }
                                Button(onClick = { onDownload(file) }) { Text("Unduh") }
                            }
                        }
                        if (historyHasMore) Text("Masih ada riwayat lain di File Manager.", style = MaterialTheme.typography.bodySmall)
                    }

                    if (selectedPage == 0) {
                    Text("File perangkat", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) {
                        androidx.compose.material3.Icon(Icons.Rounded.Folder, contentDescription = null)
                        Text(" Pilih file dari perangkat")
                    }
                    Button(onClick = { folderPicker.launch(null) }, Modifier.fillMaxWidth()) {
                        androidx.compose.material3.Icon(Icons.Rounded.Folder, contentDescription = null)
                        Text(" Pilih folder dari perangkat")
                    }
                    if (selectedFolderUri != null) {
                        Text("Folder dipilih: $selectedFolderName")
                        Button(onClick = {
                            selectedFolderUri?.let(onUploadFolder)
                            selectedFolderUri = null
                            selectedFolderName = ""
                        }, enabled = authorizationState == "authorizationStateReady", modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Icon(Icons.Rounded.Upload, contentDescription = null)
                            Text(" Unggah seluruh isi folder")
                        }
                    }
                    if (selectedUris.isNotEmpty()) {
                        Text("${selectedUris.size} file dipilih")
                        Button(onClick = { onUpload(selectedUris) }, enabled = authorizationState == "authorizationStateReady", modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Icon(Icons.Rounded.Upload, contentDescription = null)
                            Text(" Kirim ke Pesan Tersimpan")
                        }
                    }
                    if (transferMessage.isNotBlank()) Text(transferMessage, style = MaterialTheme.typography.bodySmall)
                    if (transferHistoryRecords.isNotEmpty()) {
                        Text("Riwayat transfer", style = MaterialTheme.typography.titleSmall)
                        transferHistoryRecords.take(8).forEach { record ->
                            val percent = if (record.totalBytes > 0L) (record.transferredBytes * 100L / record.totalBytes).coerceIn(0L, 100L) else 0L
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${if (record.direction == TransferDirection.UPLOAD) "Unggah" else "Unduh"} · ${record.fileName} · ${record.state.name} · $percent%", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                if (record.state == TransferState.FAILED && record.direction == TransferDirection.UPLOAD) {
                                    TextButton(onClick = { onRetryUpload(record) }) { Text("Coba lagi") }
                                } else if (record.state == TransferState.FAILED && record.direction == TransferDirection.DOWNLOAD) {
                                    TextButton(onClick = { onRetryDownload(record) }) { Text("Coba lagi") }
                                }
                                else if (record.state == TransferState.RUNNING && record.direction == TransferDirection.DOWNLOAD) {
                                    TextButton(onClick = { onCancelDownload(record) }) { Text("Batalkan") }
                                }
                            }
                        }
                    }
                    if (downloadedPath != null) {
                        var showPdfPreview by remember(downloadedPath) { mutableStateOf(false) }
                        val isPdf = downloadedName.substringAfterLast('.', "").equals("pdf", ignoreCase = true)
                        if (isPdf) {
                            Button(onClick = { showPdfPreview = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("Pratinjau PDF di TDSE")
                            }
                            if (showPdfPreview) PdfPreviewDialog(downloadedPath, onDismiss = { showPdfPreview = false })
                        }
                        Text("Unduhan siap: $downloadedName", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            runCatching {
                                val file = File(downloadedPath)
                                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
                                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                context.startActivity(intent)
                            }.onFailure {
                                android.widget.Toast.makeText(context, "Tidak ada aplikasi yang dapat membuka file ini: ${it.message}", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }, Modifier.fillMaxWidth()) { Text("Pratinjau / Buka file") }
                        Button(onClick = { saveDownload.launch(downloadedName) }, Modifier.fillMaxWidth()) {
                            Text("Simpan hasil unduhan ke perangkat")
                        }
                        Button(onClick = {
                            runCatching {
                                val file = File(downloadedPath)
                                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
                                val intent = Intent(Intent.ACTION_SEND).setType(mime)
                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                context.startActivity(Intent.createChooser(intent, "Bagikan file"))
                            }.onFailure {
                                android.widget.Toast.makeText(context, "File belum dapat dibagikan: ${it.message}", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }, Modifier.fillMaxWidth()) { Text("Bagikan file") }
                    }
                    }
                }
            }
        }
    }
}


@Composable
private fun PdfPreviewDialog(path: String, onDismiss: () -> Unit) {
    val renderer = remember(path) {
        runCatching {
            val descriptor = android.os.ParcelFileDescriptor.open(File(path), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            android.graphics.pdf.PdfRenderer(descriptor)
        }.getOrNull()
    }
    androidx.compose.runtime.DisposableEffect(renderer) {
        onDispose { runCatching { renderer?.close() } }
    }
    var pageIndex by remember(path) { mutableIntStateOf(0) }
    val pageCount = renderer?.pageCount ?: 0
    val pageBitmap = remember(renderer, pageIndex) {
        if (renderer == null || pageCount == 0 || pageIndex !in 0 until pageCount) null
        else runCatching {
            renderer.openPage(pageIndex).use { page ->
                val scale = minOf(1600f / page.height, 1200f / page.width, 2f)
                val bitmap = android.graphics.Bitmap.createBitmap(
                    (page.width * scale).toInt().coerceAtLeast(1),
                    (page.height * scale).toInt().coerceAtLeast(1),
                    android.graphics.Bitmap.Config.ARGB_8888
                )
                page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap.asImageBitmap()
            }
        }.getOrNull()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Card {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Pratinjau PDF", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onDismiss) { Text("Tutup") }
                }
                if (renderer == null) {
                    Text("PDF tidak dapat dibuka. Pastikan file sudah selesai diunduh dan tidak rusak.")
                } else if (pageCount == 0) {
                    Text("PDF tidak memiliki halaman.")
                } else {
                    Text("Halaman ${pageIndex + 1} dari $pageCount", style = MaterialTheme.typography.bodySmall)
                    if (pageBitmap != null) {
                        Image(pageBitmap, contentDescription = "Halaman PDF ${pageIndex + 1}",
                            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp), contentScale = ContentScale.Fit)
                    } else {
                        Text("Halaman ini gagal dirender.")
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(enabled = pageIndex > 0, onClick = { pageIndex-- }) { Text("Sebelumnya") }
                        TextButton(enabled = pageIndex < pageCount - 1, onClick = { pageIndex++ }) { Text("Berikutnya") }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPreviewDialog(path: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val videoView = remember(path) {
        android.widget.VideoView(context).apply {
            setVideoPath(path)
            setMediaController(android.widget.MediaController(context).also { it.setAnchorView(this) })
            setOnPreparedListener { player ->
                player.isLooping = false
                start()
            }
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Card {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Pratinjau video", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onDismiss) { Text("Tutup") }
                }
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { videoView },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 520.dp)
                )
                Text("Video diputar dari file cache lokal setelah diambil dari Telegram.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    DisposableEffect(videoView) {
        onDispose { runCatching { videoView.stopPlayback() } }
    }
}

@Composable
private fun TelegramThumbnail(file: RemoteFile, onClick: () -> Unit = {}) {
    val bitmap = remember(file.thumbnailPath) {
        file.thumbnailPath?.let { path ->
            runCatching { decodePreviewBitmap(path, 360)?.asImageBitmap() }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Thumbnail ${file.fileName}",
            modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp).clickable(onClick = onClick),
            contentScale = ContentScale.Crop
        )
    } else {
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp, max = 54.dp).clickable(onClick = onClick),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            androidx.compose.foundation.layout.Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text(
                    when (file.mediaType) {
                        "messagePhoto" -> "FOTO"
                        "messageVideo", "messageVideoNote", "messageAnimation" -> "VIDEO"
                        "messageAudio", "messageVoiceNote" -> "AUDIO"
                        else -> "FILE"
                    },
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun AuthEntry(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    onSubmit: () -> Unit,
    buttonText: String,
    secret: Boolean = false
) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = value, onValueChange = onValueChange, label = { Text(hint) },
                visualTransformation = if (secret) PasswordVisualTransformation()
                    else androidx.compose.ui.text.input.VisualTransformation.None,
                modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = onSubmit) { Text(buttonText) }
        }
    }
}


/**
 * Decode media previews with bounded dimensions to avoid allocating a full-resolution
 * bitmap for a small on-screen preview. The original cached file remains untouched.
 */
private fun decodePreviewBitmap(path: String, maxDimension: Int): android.graphics.Bitmap? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimension * 2 ||
        bounds.outHeight / sampleSize > maxDimension * 2) {
        sampleSize *= 2
    }
    val options = android.graphics.BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
    }
    return android.graphics.BitmapFactory.decodeFile(path, options)
}
