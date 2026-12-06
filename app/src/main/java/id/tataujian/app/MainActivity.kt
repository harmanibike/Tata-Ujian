package id.tataujian.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : ComponentActivity() {
    private var server: LocalExamServer? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TataUjianScreen(
                onStart = { startLocalServer() },
                onStop = { stopLocalServer() },
                getAddress = { localIpAddress() }
            )
        }
    }
    private fun startLocalServer(): String = try {
        if (server == null) server = LocalExamServer(this).also { it.start(5_000, false) }
        "Server berjalan"
    } catch (e: Exception) {
        server = null
        "Gagal menjalankan server: " + (e.message ?: "periksa port 8080")
    }
    private fun stopLocalServer() { server?.stop(); server = null }
    private fun localIpAddress(): String = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress ?: "IP belum tersedia"
    } catch (_: Exception) { "IP belum tersedia" }
    override fun onDestroy() { stopLocalServer(); super.onDestroy() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TataUjianScreen(onStart: () -> String, onStop: () -> Unit, getAddress: () -> String) {
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Server belum dijalankan") }
    var ip by remember { mutableStateOf("IP belum tersedia") }
    MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF173F75))) {
        Scaffold(topBar = { TopAppBar(title = { Text("Tata Ujian") }) }) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)) {
                    Column(Modifier.fillMaxWidth().padding(22.dp)) {
                        Icon(Icons.Default.School, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(38.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("Sistem Ujian Lokal", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimary)
                        Text("Kelola ujian melalui HP dan layani peserta lewat Wi-Fi yang sama.", color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                Text("Panel server", style = MaterialTheme.typography.titleLarge)
                Card {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Wifi, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (running) "SERVER AKTIF" else "SERVER NONAKTIF", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (running) {
                            Text("Alamat peserta", style = MaterialTheme.typography.labelLarge)
                            Text("http://" + ip + ":8080", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                            Text("Peserta harus terhubung ke Wi-Fi yang sama.")
                            OutlinedButton(onClick = { onStop(); running = false; status = "Server dihentikan" }, modifier = Modifier.fillMaxWidth()) { Text("Hentikan Server") }
                        } else {
                            Button(onClick = {
                                status = onStart()
                                running = status == "Server berjalan"
                                ip = getAddress()
                            }, modifier = Modifier.fillMaxWidth()) { Text("Mulai Server") }
                        }
                    }
                }
                Text("Fondasi aplikasi", style = MaterialTheme.typography.titleLarge)
                listOf("Server lokal port 8080", "Portal browser peserta awal", "Endpoint pemeriksaan /health", "Berikutnya: login, bank soal, dan timer").forEach {
                    ListItem(headlineContent = { Text(it) })
                }
            }
        }
    }
}
