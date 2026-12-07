package com.iptv.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/** Film & Dizi ana ekranı: solda sekmeler/kategoriler, sağda afiş ızgarası. */
@Composable
fun VodScreen(vm: MainVM) {
    BackHandler { vm.screen = Screen.List }
    val lockKey = listOf(vm.pinHash, vm.unlocked, vm.lockedGroups)
    val list = remember(vm.vod, vm.vodTab, vm.vodGroup, vm.vodQuery, vm.progress, lockKey) { vm.vodVisible() }
    val groups = remember(vm.vod, vm.vodTab, lockKey) { vm.vodGroupsFor(vm.vodTab) }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.width(260.dp).fillMaxHeight().padding(vertical = 12.dp)) {
            item {
                OutlinedTextField(vm.vodQuery, { vm.vodQuery = it }, Modifier.fillMaxWidth().padding(8.dp),
                    singleLine = true, placeholder = { Text("🔍 Ara") })
            }
            item { FocusRow(onClick = { vm.screen = Screen.List }) { Text("📡 Canlı TV") } }
            item { FocusRow(selected = vm.vodTab == "movie", onClick = { vm.setVodTab("movie") }) { Text("🎬 Filmler") } }
            item { FocusRow(selected = vm.vodTab == "series", onClick = { vm.setVodTab("series") }) { Text("📺 Diziler") } }
            item { FocusRow(selected = vm.vodTab == "continue", onClick = { vm.setVodTab("continue") }) { Text("▶ Devam et") } }
            if (vm.vodTab != "continue") {
                item { FocusRow(selected = vm.vodGroup == null, onClick = { vm.vodGroup = null }) { Text("Tümü") } }
                items(groups) { g ->
                    FocusRow(selected = vm.vodGroup == g, onClick = { vm.vodGroup = g }) {
                        Text(g, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (list.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text(
                    if (vm.vodTab == "continue") "Yarım bıraktığın film/dizi yok"
                    else "Burada içerik yok. Yükleniyor olabilir ya da kaynağında film/dizi bulunmuyor.",
                    color = Color.Gray, modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp), Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(list) { v -> PosterCard(vm, v) }
            }
        }
    }
}

@Composable
private fun PosterCard(vm: MainVM, v: VodItem) {
    var f by remember { mutableStateOf(false) }
    val frac = v.url?.let { vm.fraction(it) } ?: 0f
    Column(
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (f) Color(0xFF3D5AFE) else Color(0xFF1E2238))
            .onFocusChanged { f = it.isFocused }
            .clickable { vm.onVodClick(v) }.padding(6.dp)
    ) {
        AsyncImage(v.poster, null,
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2A2F4A)),
            contentScale = ContentScale.Crop)
        Text(v.title, Modifier.padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall)
        if (frac > 0.02f) LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(3.dp))
    }
}

/** Film/dizi ayrıntısı: afiş, özet, oynat; dizide sezon + bölüm listesi. */
@Composable
fun VodDetailScreen(vm: MainVM) {
    val v = vm.vodSel ?: return
    BackHandler { vm.screen = Screen.Vod }
    val first = remember { FocusRequester() }
    val seasons = remember(vm.vodEpisodes) { vm.vodEpisodes.map { it.season }.distinct() }
    val eps = remember(vm.vodEpisodes, vm.vodSeason) { vm.vodEpisodes.filter { it.season == vm.vodSeason } }
    LaunchedEffect(v.id, eps.isNotEmpty()) { runCatching { first.requestFocus() } }
    val plot = v.plot ?: vm.vodInfo?.first
    val year = v.year ?: vm.vodInfo?.second
    val rating = v.rating ?: vm.vodInfo?.third

    Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        AsyncImage(v.poster, null,
            Modifier.width(200.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2F4A)),
            contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(v.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(year, rating?.let { "★ $it" }, v.group).joinToString("  ·  "), color = Color.Gray)
            if (plot != null) Text(plot, maxLines = 5, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (vm.vodBusy) Text("Yükleniyor…", color = Color.Gray)
            vm.vodErr?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (v.kind == "movie" && v.url != null) {
                val saved = vm.progress[v.url]
                val resume = saved != null && saved.dur > 0 && saved.pos > 10_000 && saved.pos < saved.dur * 0.92
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { vm.playVod(v.title, v.url, v.poster) }, modifier = Modifier.focusRequester(first)) {
                        Text(if (resume) "▶ Devam et (${fmtTime(saved?.pos ?: 0L)})" else "▶ Oynat")
                    }
                    if (resume) Button(onClick = { vm.playVod(v.title, v.url, v.poster, fromStart = true) }) { Text("↺ Baştan") }
                }
            } else if (v.kind == "series") {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LazyColumn(Modifier.width(150.dp).fillMaxHeight()) {
                        items(seasons) { s ->
                            FocusRow(selected = s == vm.vodSeason, onClick = { vm.vodSeason = s }) { Text("Sezon $s") }
                        }
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxHeight()) {
                        if (eps.isEmpty() && !vm.vodBusy) item { Text("Bölüm bulunamadı", color = Color.Gray) }
                        itemsIndexed(eps) { i, ep ->
                            val fr = vm.fraction(ep.url)
                            FocusRow(
                                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                                onClick = { vm.playVod("${v.title} · S${ep.season}E${ep.num}", ep.url, v.poster, vm.vodEpisodes.indexOf(ep)) }
                            ) {
                                Text("${ep.num}. ${ep.title}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (fr > 0.92f) Text("✓", color = Color(0xFF66BB6A))
                                else if (fr > 0.02f) Text("▶ ${(fr * 100).toInt()}%", color = Color.Gray)
                            }
                        }
                    }
                }
            }
        }
    }
}
