package com.iptv.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private fun statusText(vm: MainVM): String = when (vm.portalStatus) {
    null -> if (vm.portalOn) "Kontrol ediliyor…" else "Portal adresi tanımlı değil"
    "active" -> "✔ Aktif" + (vm.portalExpires?.let { " (bitiş: $it)" } ?: "")
    "pending" -> "Cihaz kaydedildi. MAC ve Key'i yöneticiye ilet, onay bekleniyor."
    "expired" -> "Abonelik süresi dolmuş"
    "blocked" -> "Cihaz engellenmiş"
    "invalid_key" -> "Key eşleşmiyor. Yöneticiden key sıfırlamasını iste."
    "offline" -> vm.portalMsg ?: "Sunucuya ulaşılamıyor"
    else -> vm.portalMsg ?: "Bilinmeyen durum"
}

@Composable
fun ActivationScreen(vm: MainVM) {
    var url by remember { mutableStateOf(vm.portalUrl) }
    // Aktif değilken (portal modunda) geri tuşuyla çıkış yok
    BackHandler(enabled = vm.portalAllowed() && (vm.channels.isNotEmpty() || !vm.portalLocked)) {
        vm.screen = if (vm.channels.isNotEmpty()) Screen.List else Screen.Setup
    }
    // Aktif olana kadar 10 sn'de bir sunucuyu yokla
    LaunchedEffect(Unit) { while (vm.portalOn) { vm.syncPortal(); delay(10_000) } }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("🔑 Cihaz aktivasyonu", style = MaterialTheme.typography.headlineMedium)
            Text("MAC", color = Color.Gray)
            Text(vm.mac, style = MaterialTheme.typography.displaySmall)
            Text("Key", color = Color.Gray)
            Text(vm.key, style = MaterialTheme.typography.displaySmall)
            val caps = remember { deviceCaps() }
            if (caps.isNotEmpty()) {
                Text("Cihaz donanım çözücüsü", color = Color.Gray)
                Text(caps.joinToString("    "), style = MaterialTheme.typography.bodySmall)
            }
            Text(statusText(vm), color = if (vm.portalStatus == "active") Color(0xFF66BB6A) else Color(0xFFFFB74D))
            if (vm.portalOn) Button(onClick = { vm.syncPortal() }) { Text("🔄 Şimdi kontrol et") }
            Text("Sürüm ${vm.appVersion}", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
            Button(onClick = { vm.checkUpdate(manual = true) }) { Text("⬆ Güncellemeleri kontrol et") }
            vm.updateStatus?.let { Text(it) }
            if (vm.update != null) Button(onClick = { vm.screen = Screen.Update }) { Text("Güncellemeyi göster") }
            if (!vm.portalLocked) {
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Portal adresi (https://…)") })
                Button(onClick = { vm.savePortalUrl(url) }) { Text("Kaydet ve kontrol et") }
            }
        }
    }
}
