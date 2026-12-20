package com.shofyan173.tdse

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.shofyan173.tdse.security.PrivacyGuard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PrivacyGuard.enable(this)
        setContent { TdseHome() }
    }
}

private data class HomeAction(val title: String, val subtitle: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TdseHome() {
    val actions = listOf(
        HomeAction("Penyimpanan Telegram", "Integrasi akun Telegram belum tersedia", Icons.Rounded.Cloud),
        HomeAction("Folder", "Organisasi file akan tersedia setelah koneksi", Icons.Rounded.Folder),
        HomeAction("Unggah", "Transfer Telegram belum diaktifkan", Icons.Rounded.Upload),
        HomeAction("Unduh", "Transfer Telegram belum diaktifkan", Icons.Rounded.Download),
        HomeAction("Keamanan", "Penyimpanan rahasia terenkripsi", Icons.Rounded.Lock),
        HomeAction("Pengaturan", "Preferensi aplikasi", Icons.Rounded.Settings)
    )

    MaterialTheme {
        Scaffold(topBar = { TopAppBar(title = { Text("TDSE") }) }) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Text("Telegram Drive Secure Edition", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text("Ruang kerja file pribadi yang mengutamakan keamanan.")
                        Spacer(Modifier.height(12.dp))
                        Text("FONDASI KEAMANAN AKTIF · KONEKSI TELEGRAM BELUM TERSEDIA",
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text("Menu utama", style = MaterialTheme.typography.titleMedium)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(actions) { action ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(action.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(action.title, style = MaterialTheme.typography.titleSmall)
                                Text(action.subtitle, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
