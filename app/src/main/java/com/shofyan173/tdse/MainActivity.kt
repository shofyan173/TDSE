package com.shofyan173.tdse

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import com.shofyan173.tdse.telegram.TdlibEngine
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

class MainActivity : FragmentActivity() {
    private lateinit var lockState: AppLockState
    private lateinit var secretVault: SecretVault
    private var unlockedState by mutableStateOf(false)
    private var promptInProgress = false
    private var engine: TdlibEngine? = null
    private var connectionState by mutableStateOf("Belum tersambung")
    private var authorizationState by mutableStateOf("Belum dimulai")
    private var errorMessage by mutableStateOf("")
    private var savedApiId by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PrivacyGuard.enable(this)
        lockState = AppLockState(this)
        secretVault = SecretVault(this)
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
                savedApiId = savedApiId,
                apiHashSaved = runCatching { !secretVault.get("telegram.api_hash").isNullOrBlank() }.getOrDefault(false),
                onLockChanged = { enabled ->
                    if (enabled) {
                        if (canAuthenticate()) {
                            lockState.enabled = true
                            unlockedState = false
                            authenticate()
                        } else {
                            errorMessage = "Daftarkan biometrik atau kunci layar perangkat terlebih dahulu."
                        }
                    } else {
                        lockState.enabled = false
                        unlockedState = true
                    }
                },
                onUnlock = { authenticate() },
                onConnect = { apiIdText, apiHashText -> connectTelegram(apiIdText, apiHashText) },
                onPhone = { value -> runCatching { engine?.submitPhoneNumber(value) }
                    .onFailure { errorMessage = it.message ?: "Nomor telepon tidak valid" } },
                onCode = { value -> runCatching { engine?.submitCode(value) }
                    .onFailure { errorMessage = it.message ?: "Kode tidak valid" } },
                onPassword = { value -> runCatching { engine?.submitPassword(value) }
                    .onFailure { errorMessage = it.message ?: "Password tidak valid" } }
            )
        }
    }

    private fun connectTelegram(apiIdText: String, apiHashText: String) {
        val apiId = apiIdText.toIntOrNull()
        if (apiId == null || apiId <= 0) {
            errorMessage = "API ID harus berupa angka positif."
            return
        }
        val apiHash = apiHashText.trim().ifBlank {
            runCatching { secretVault.get("telegram.api_hash").orEmpty() }.getOrDefault("")
        }
        if (apiHash.isBlank()) {
            errorMessage = "Masukkan API hash dari my.telegram.org."
            return
        }
        runCatching {
            secretVault.put("telegram.api_hash", apiHash)
            getSharedPreferences("tdse_connection", MODE_PRIVATE).edit()
                .putInt("api_id", apiId).commit()
            savedApiId = apiId.toString()
            engine?.close()
            connectionState = "Menghubungkan ke Telegram…"
            authorizationState = "Menunggu status otorisasi"
            errorMessage = ""
            engine = TdlibEngine(this, apiId, apiHash, object : TdlibEngine.Listener {
                override fun onAuthorizationState(state: String) {
                    runOnUiThread { authorizationState = state }
                }
                override fun onReady() {
                    runOnUiThread {
                        connectionState = "Terhubung"
                        authorizationState = "authorizationStateReady"
                        errorMessage = ""
                    }
                    engine?.requestChats()
                }
                override fun onError(message: String) {
                    runOnUiThread { errorMessage = message }
                }
                override fun onClosed() {
                    runOnUiThread { connectionState = "Koneksi ditutup" }
                }
            }).also { it.start() }
        }.onFailure {
            connectionState = "Gagal memulai"
            errorMessage = it.message ?: "Tidak dapat memulai mesin Telegram."
        }
    }

    private fun canAuthenticate(): Boolean {
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        }
        return BiometricManager.from(this).canAuthenticate(authenticators) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun authenticate() {
        if (promptInProgress || !lockState.enabled) return
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        }
        if (BiometricManager.from(this).canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS) return

        promptInProgress = true
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    promptInProgress = false
                    unlockedState = true
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    promptInProgress = false
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        unlockedState = false
                    }
                }
                override fun onAuthenticationFailed() {
                    unlockedState = false
                }
            }
        )
        val promptBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Buka TDSE")
            .setSubtitle("Verifikasi identitas untuk mengakses ruang penyimpanan")
            .setAllowedAuthenticators(authenticators)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            promptBuilder.setNegativeButtonText("Batal")
        }
        prompt.authenticate(promptBuilder.build())
    }

    override fun onStop() {
        if (::lockState.isInitialized && lockState.enabled) unlockedState = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::lockState.isInitialized && lockState.enabled && !unlockedState) {
            window.decorView.post { authenticate() }
        }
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
    savedApiId: String,
    apiHashSaved: Boolean,
    onLockChanged: (Boolean) -> Unit,
    onUnlock: () -> Unit,
    onConnect: (String, String) -> Unit,
    onPhone: (String) -> Unit,
    onCode: (String) -> Unit,
    onPassword: (String) -> Unit
) {
    var selectedUris by remember { mutableStateOf(emptyList<Uri>()) }
    var apiId by remember(savedApiId) { mutableStateOf(savedApiId) }
    var apiHash by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        selectedUris = uris
    }

    MaterialTheme {
        Scaffold(topBar = { TopAppBar(title = { Text("TDSE") }) }) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!unlocked) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            androidx.compose.material3.Icon(Icons.Rounded.Lock, contentDescription = null)
                            Text("TDSE terkunci", style = MaterialTheme.typography.titleLarge)
                            Text("Autentikasi biometrik atau kredensial perangkat diperlukan sebelum data ditampilkan.")
                            Button(onClick = onUnlock) { Text("Coba buka lagi") }
                        }
                    }
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Telegram Drive Secure Edition", style = MaterialTheme.typography.titleLarge)
                            Text("Klien Telegram mandiri dengan penyimpanan lokal terenkripsi.")
                            Text("Koneksi: $connectionState", style = MaterialTheme.typography.labelMedium)
                            Text("Status: $authorizationState", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                androidx.compose.material3.Icon(Icons.Rounded.Security, contentDescription = null)
                                Text("Kunci aplikasi", style = MaterialTheme.typography.titleMedium)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(if (lockEnabled) "Aktif" else "Nonaktif")
                                Switch(checked = lockEnabled, onCheckedChange = onLockChanged)
                            }
                            Text("Screenshot dan pratinjau aplikasi di layar terbaru diblokir.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Hubungkan akun Telegram", style = MaterialTheme.typography.titleMedium)
                            Text("Buat API ID dan API hash milik Anda di my.telegram.org. API hash disimpan terenkripsi di Android Keystore.",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(
                                value = apiId, onValueChange = { apiId = it.filter(Char::isDigit) },
                                label = { Text("Telegram API ID") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = apiHash, onValueChange = { apiHash = it },
                                label = { Text(if (apiHashSaved) "API hash (tersimpan; isi hanya untuk mengganti)" else "Telegram API hash") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = { onConnect(apiId, apiHash) }, modifier = Modifier.fillMaxWidth()) {
                                Text("Hubungkan")
                            }
                        }
                    }

                    when (authorizationState) {
                        "authorizationStateWaitPhoneNumber" -> {
                            Card {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Nomor telepon", style = MaterialTheme.typography.titleMedium)
                                    OutlinedTextField(phone, { phone = it }, label = { Text("Contoh: +628123456789") }, modifier = Modifier.fillMaxWidth())
                                    Button(onClick = { onPhone(phone) }) { Text("Kirim kode") }
                                }
                            }
                        }
                        "authorizationStateWaitCode" -> {
                            Card {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Kode Telegram", style = MaterialTheme.typography.titleMedium)
                                    OutlinedTextField(code, { code = it }, label = { Text("Kode verifikasi") }, modifier = Modifier.fillMaxWidth())
                                    Button(onClick = { onCode(code) }) { Text("Verifikasi kode") }
                                }
                            }
                        }
                        "authorizationStateWaitPassword" -> {
                            Card {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Password verifikasi dua langkah", style = MaterialTheme.typography.titleMedium)
                                    OutlinedTextField(password, { password = it }, label = { Text("Password Telegram") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                    Button(onClick = { onPassword(password) }) { Text("Verifikasi password") }
                                }
                            }
                        }
                    }

                    if (errorMessage.isNotBlank()) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Text(errorMessage, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }

                    Text("File lokal", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                        androidx.compose.material3.Icon(Icons.Rounded.Folder, contentDescription = null)
                        Spacer(Modifier.height(0.dp))
                        Text(" Pilih file dari perangkat")
                    }
                    if (selectedUris.isEmpty()) {
                        Text("Belum ada file dipilih.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("${selectedUris.size} file dipilih", style = MaterialTheme.typography.titleSmall)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(selectedUris) { uri ->
                                Text(uri.lastPathSegment ?: uri.toString(), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (authorizationState == "authorizationStateReady") {
                        Card {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Akun Telegram terhubung", style = MaterialTheme.typography.titleMedium)
                                Text("Mesin TDLib sudah masuk ke status siap. Browser file dan transfer masih dalam tahap integrasi.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
