package com.iptv.player

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }
}

@Composable
fun App(vm: MainVM = viewModel()) {
    val act = LocalContext.current as? Activity
    // Portal modunda 30 dakikada bir hesabı yeniden doğrula (süre bitti/engellendi ise kanallar silinir)
    LaunchedEffect(vm.portalOn) { while (vm.portalOn) { delay(30 * 60_000L); vm.syncPortal() } }
    // Uyku zamanlayıcısı: süre dolunca uygulamayı kapat
    LaunchedEffect(vm.sleepAt) {
        if (vm.sleepAt > 0) { delay((vm.sleepAt - System.currentTimeMillis()).coerceAtLeast(0)); act?.finish() }
    }
    when (vm.screen) {
        Screen.Setup -> SetupScreen(vm)
        Screen.List -> ListScreen(vm)
        Screen.Player -> PlayerScreen(vm)
        Screen.Lock -> LockScreen(vm)
        Screen.Guide -> GuideScreen(vm)
        Screen.Remote -> RemoteScreen(vm)
        Screen.Activation -> ActivationScreen(vm)
        Screen.Vod -> VodScreen(vm)
        Screen.VodDetail -> VodDetailScreen(vm)
        Screen.VodPlayer -> VodPlayerScreen(vm)
        Screen.Update -> UpdateScreen(vm)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusRow(selected: Boolean = false, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, onFocus: (() -> Unit)? = null, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (f) Color(0xFF3D5AFE) else if (selected) Color(0xFF2A2F4A) else Color.Transparent)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus?.invoke() }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, content = content
    )
}

@Composable
fun SetupScreen(vm: MainVM) {
    var c by remember { mutableStateOf(vm.config) }
    val xt = c.type == "xtream"
    if (vm.channels.isNotEmpty()) BackHandler { vm.screen = Screen.List }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("IPTV Player", style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("m3u" to "M3U", "xtream" to "Xtream Codes").forEach { (t, label) ->
                    Button(onClick = { c = c.copy(type = t) }, colors = ButtonDefaults.buttonColors(
                        containerColor = if (c.type == t) Color(0xFF3D5AFE) else Color(0xFF2A2F4A))) { Text(label) }
                }
            }
            OutlinedTextField(c.url, { c = c.copy(url = it) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(if (xt) "Sunucu (http://host:port)" else "M3U linki") })
            if (xt) {
                OutlinedTextField(c.user, { c = c.copy(user = it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Kullanıcı adı") })
                OutlinedTextField(c.pass, { c = c.copy(pass = it) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Şifre") }, visualTransformation = PasswordVisualTransformation())
            }
            OutlinedTextField(c.epg, { c = c.copy(epg = it) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("EPG (XMLTV) linki – isteğe bağlı") })
            vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = { vm.connect(c) }, enabled = !vm.loading && c.url.isNotBlank()) {
                Text(if (vm.loading) "Yükleniyor…" else "Bağlan")
            }
            Button(onClick = { vm.screen = Screen.Remote }, enabled = !vm.loading) { Text("📱 Telefondan gir (QR)") }
        }
    }
}

@Composable
fun ListScreen(vm: MainVM) {
    val lockKey = listOf(vm.pinHash, vm.unlocked, vm.lockedGroups)
    val shown = remember(vm.channels, vm.group, vm.query, vm.favorites, lockKey) { vm.visible() }
    val counts = remember(vm.channels, vm.favorites, lockKey) {
        vm.channels.count { !vm.hidden(it) } to vm.channels.count { it.url in vm.favorites && !vm.hidden(it) }
    }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.width(260.dp).fillMaxHeight().padding(vertical = 12.dp)) {
            item {
                OutlinedTextField(vm.query, { vm.query = it }, Modifier.fillMaxWidth().padding(8.dp),
                    singleLine = true, placeholder = { Text("🔍 Kanal ara") })
            }
            item { FocusRow(onClick = { vm.screen = Screen.Guide }) { Text("📺 TV Rehberi") } }
            item { FocusRow(onClick = { vm.screen = Screen.Vod }) { Text("🎬 Film & Dizi") } }
            item { FocusRow(onClick = { vm.togglePreview() }) { Text(if (vm.previewOn) "🎞 Önizleme: Açık" else "🎞 Önizleme: Kapalı") } }
            vm.update?.let { u -> item { FocusRow(onClick = { vm.screen = Screen.Update }) { Text("⬆ Yeni sürüm ${u.name}") } } }
            item { FocusRow(onClick = { vm.screen = Screen.Activation }) { Text("🔑 Cihaz kimliği") } }
            item { FocusRow(onClick = { vm.refresh() }) { Text(if (vm.loading) "⏳ Yükleniyor…" else "⟳ Yenile") } }
            item { FocusRow(onClick = { vm.openSettings() }) { Text("⚙ Ayarlar") } }
            item { FocusRow(onClick = { vm.pinError = null; vm.screen = Screen.Lock }) { Text(if (vm.pinHash != null && vm.unlocked) "🔓 Ebeveyn kilidi" else "🔒 Ebeveyn kilidi") } }
            vm.error?.let { e -> item { Text(e, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) } }
            item { FocusRow(selected = vm.group == null, onClick = { vm.group = null }) { Text("Tümü (${counts.first})") } }
            item { FocusRow(selected = vm.group == FAV, onClick = { vm.group = FAV }) { Text("★ Favoriler (${counts.second})") } }
            item { FocusRow(selected = vm.group == RECENT, onClick = { vm.group = RECENT }) { Text("🕘 Son izlenenler") } }
            items(vm.shownGroups()) { g ->
                FocusRow(selected = vm.group == g, onClick = { vm.group = g }) {
                    Text(g, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxHeight().padding(vertical = 12.dp)) {
            item { Text("OK'a uzun bas: favori ekle/çıkar", Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = Color.Gray) }
            itemsIndexed(shown) { i, ch ->
                FocusRow(selected = vm.current?.url == ch.url, onClick = { vm.play(ch) }, onLongClick = { vm.toggleFav(ch) }, onFocus = { vm.preview = ch }) {
                    Text("${i + 1}", Modifier.width(44.dp), color = Color.Gray)
                    AsyncImage(ch.logo, null, Modifier.size(40.dp), contentScale = ContentScale.Fit)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        vm.nowNext(ch).first?.let { p ->
                            Text(p.title, style = MaterialTheme.typography.bodySmall, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (p.stop > p.start) {
                                val frac = ((System.currentTimeMillis() - p.start).toFloat() / (p.stop - p.start)).coerceIn(0f, 1f)
                                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(3.dp))
                            }
                        }
                    }
                    if (ch.url in vm.favorites) Text("★", color = Color(0xFFFFC107))
                }
            }
        }
        PreviewPane(vm, Modifier.width(340.dp).fillMaxHeight().padding(12.dp))
    }
}

@Composable
fun LockScreen(vm: MainVM) {
    var pin by remember { mutableStateOf("") }
    BackHandler { vm.pinError = null; vm.afterUnlock = null; vm.screen = Screen.List }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 560.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("🔒 Ebeveyn kilidi", style = MaterialTheme.typography.headlineMedium)
            if (vm.pinHash == null || !vm.unlocked) {
                val setting = vm.pinHash == null
                Text(if (setting) "Yeni PIN belirle (4-8 rakam)" else "PIN gir")
                OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(8) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                vm.pinError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = { if (if (setting) vm.setPin(pin) else vm.tryUnlock(pin)) {
                        pin = ""; vm.afterUnlock?.let { vm.screen = it; vm.afterUnlock = null }
                    } }) {
                    Text(if (setting) "PIN'i kaydet" else "Aç")
                }
            } else {
                Text("Kilitlenecek grupları seç (OK ile aç/kapat):")
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(vm.lockables()) { g ->
                        FocusRow(onClick = { vm.toggleLock(g) }) { Text(if (g in vm.lockedGroups) "🔒 $g" else "⬜ $g") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { vm.relock(); vm.screen = Screen.List }) { Text("Kilitle ve çık") }
                    Button(onClick = { vm.removePin() }) { Text("PIN'i kaldır") }
                }
            }
        }
    }
}
