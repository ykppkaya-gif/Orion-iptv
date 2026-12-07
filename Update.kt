package com.iptv.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun UpdateScreen(vm: MainVM) {
    val u = vm.update
    BackHandler(enabled = u?.mandatory != true) { vm.leaveUpdate() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("⬆ Güncelleme", style = MaterialTheme.typography.headlineMedium)
            if (u == null) {
                Text("Yeni sürüm yok.")
                Button(onClick = { vm.leaveUpdate() }) { Text("Geri") }
            } else {
                Text("Sürüm ${vm.appVersion}  →  ${u.name} (${u.code})")
                if (u.notes.isNotBlank()) Text(u.notes, style = MaterialTheme.typography.bodyMedium)
                if (u.mandatory) Text("Bu güncelleme zorunlu.", color = Color(0xFFFFB74D))
                val p = vm.updateProgress
                if (p != null) {
                    LinearProgressIndicator(progress = { p.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text("İndiriliyor… %${(p * 100).toInt()}")
                } else {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    Button(onClick = { vm.startUpdate(ctx) }) { Text("İndir ve kur") }
                    if (!u.mandatory) Button(onClick = { vm.leaveUpdate() }) { Text("Sonra") }
                }
                vm.updateMsg?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
