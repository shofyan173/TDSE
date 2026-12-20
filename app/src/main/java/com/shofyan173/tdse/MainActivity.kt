package com.shofyan173.tdse

import android.net.Uri
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : FragmentActivity() {
    private lateinit var lockState: AppLockState
    private var unlockedState by mutableStateOf(false)
    private var promptInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PrivacyGuard.enable(this)
        lockState = AppLockState(this)
        unlockedState = !lockState.enabled
        setContent {
            TdseHome(
                lockEnabled = lockState.enabled,
                onLockChanged = { enabled ->
                    if (enabled) {
                        if (canAuthenticate()) {
                            lockState.enabled = true
                            unlockedState = false
                            authenticate()
                        }
                    } else {
                        lockState.enabled = false
                        unlockedState = true
                    }
                },
                onUnlock = { authenticate() },
                unlocked = unlockedState
            )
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
        if (::lockState.isInitialized && lockState.enabled) {
            unlockedState = false
        }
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
    onLockChanged: (Boolean) -> Unit,
    onUnlock: () -> Unit,
    unlocked: Boolean
) {
    var selectedUris by remember { mutableStateOf(emptyList<Uri>()) }
    val context = LocalContext.current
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
    SideEffect {
        // The callback is assigned from the composition so the toolbar action stays current.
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
                            Text("Gunakan tombol di bawah untuk mencoba autentikasi kembali.",
                                style = MaterialTheme.typography.bodySmall)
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
                        Text("Aplikasi penyimpanan Telegram dengan fokus keamanan.")
                        Text(
                            if (unlocked) "PERLINDUNGAN LAYAR AKTIF · MESIN TELEGRAM BELUM TERPASANG"
                            else "TERKUNCI · AUTENTIKASI DIPERLUKAN",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            androidx.compose.material3.Icon(Icons.Rounded.Security, contentDescription = null)
                            Text("Kunci aplikasi biometrik / perangkat", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(if (lockEnabled) "Aktif" else "Nonaktif")
                            Switch(checked = lockEnabled, onCheckedChange = onLockChanged)
                        }
                        Text("Screenshot dan pratinjau aplikasi di layar terbaru diblokir selama TDSE terbuka.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }

                Text("File lokal", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = unlocked,
                    modifier = Modifier.fillMaxWidth()
                ) {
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

                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Koneksi Telegram belum aktif", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Pemilih file di atas hanya membaca pilihan lokal. Unggah, unduh, sinkronisasi, dan login Telegram belum tersedia sampai TDLib native Android selesai diintegrasikan.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                }
            }
        }
    }
}
