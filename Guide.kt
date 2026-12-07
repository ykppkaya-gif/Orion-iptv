package com.iptv.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DP_PER_MIN = 5.dp          // 30 dk = 150dp
private const val SPAN_MIN = 720       // 12 saatlik pencere
private val LABEL_W = 220.dp

private fun hm(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

/** TV Rehberi: solda kanallar, sağda yatay zaman çizelgesi. Tüm satırlar aynı kaydırmayı paylaşır. */
@Composable
fun GuideScreen(vm: MainVM) {
    BackHandler { vm.screen = Screen.List }
    val lockKey = listOf(vm.pinHash, vm.unlocked, vm.lockedGroups)
    val rows = remember(vm.channels, vm.group, vm.query, vm.favorites, lockKey) { vm.visible() }
    val ws = remember { (System.currentTimeMillis() / 1_800_000L) * 1_800_000L }
    val we = ws + SPAN_MIN * 60_000L
    val now = System.currentTimeMillis()
    val hs = rememberScrollState()
    val total = DP_PER_MIN * SPAN_MIN

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("📺 TV Rehberi", Modifier.width(LABEL_W).padding(start = 16.dp), style = MaterialTheme.typography.titleMedium)
            Box(Modifier.weight(1f).horizontalScroll(hs)) {
                Row(Modifier.width(total)) {
                    repeat(SPAN_MIN / 30) { i ->
                        Text(hm(ws + i * 1_800_000L), Modifier.width(DP_PER_MIN * 30), color = Color.Gray,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (rows.isEmpty()) Text("Gösterilecek kanal yok", Modifier.padding(24.dp), color = Color.Gray)
        LazyColumn(Modifier.fillMaxSize()) {
            items(rows) { ch ->
                Row(Modifier.fillMaxWidth().height(64.dp)) {
                    Row(Modifier.width(LABEL_W).fillMaxHeight().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(ch.logo, null, Modifier.size(32.dp), contentScale = ContentScale.Fit)
                        Spacer(Modifier.width(8.dp))
                        Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(hs)) {
                        Box(Modifier.width(total).fillMaxHeight()) {
                            val list = ch.epgId?.let { vm.epg[it] }.orEmpty()
                            if (list.isEmpty()) {
                                ProgramBlock(Modifier.width(total), "Program bilgisi yok", "", false) { vm.play(ch) }
                            }
                            list.forEach { p ->
                                if (p.stop > ws && p.start < we) {
                                    val s = maxOf(p.start, ws); val e = minOf(p.stop, we)
                                    val x = DP_PER_MIN * ((s - ws) / 60_000f)
                                    val w = DP_PER_MIN * ((e - s) / 60_000f) - 3.dp
                                    ProgramBlock(Modifier.offset(x = x).width(maxOf(w, 20.dp)), p.title,
                                        "${hm(p.start)}–${hm(p.stop)}", now >= p.start && now < p.stop) { vm.play(ch) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgramBlock(mod: Modifier, title: String, time: String, live: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Column(
        mod.fillMaxHeight().padding(vertical = 3.dp).clip(RoundedCornerShape(6.dp))
            .background(if (f) Color(0xFF3D5AFE) else if (live) Color(0xFF2E3A6B) else Color(0xFF1E2238))
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick).padding(8.dp)
    ) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        if (time.isNotEmpty()) Text(time, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    }
}
