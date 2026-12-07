package com.iptv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun hm(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

/** Listede odaklanılan kanalın sessiz canlı önizlemesi + şimdi/sonra bilgisi. */
@Composable
fun PreviewPane(vm: MainVM, modifier: Modifier) {
    val ctx = LocalContext.current
    val ch = vm.preview ?: vm.current
    val player = remember {
        buildPlayer(ctx, live = false).apply {
            volume = 0f
            // Zayıf box'larda decoder'ı yormamak için önizlemeyi en fazla 480p'ye sınırla
            trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(854, 480).build()
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    // Odak 0.8 sn sabit kalınca başlat: hızlı gezerken sunucuya yük bindirmez
    LaunchedEffect(ch?.url, vm.previewOn) {
        if (ch == null || !vm.previewOn) { player.stop(); player.clearMediaItems(); return@LaunchedEffect }
        delay(800)
        player.setMediaItem(MediaItem.fromUri(ch.url)); player.prepare(); player.playWhenReady = true
    }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) player.pause()
            if (e == Lifecycle.Event.ON_START) player.play()
        }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
            if (vm.previewOn && ch != null) {
                AndroidView(Modifier.fillMaxSize(), factory = { c ->
                    PlayerView(c).apply { useController = false; this.player = player; isFocusable = false }
                })
            } else Text(if (ch == null) "Kanal seç" else "Önizleme kapalı", color = Color.Gray)
        }
        if (ch != null) {
            Text(ch.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (now, next) = vm.nowNext(ch)
            if (now != null) Text("Şimdi: ${now.title}  (${hm(now.start)}–${hm(now.stop)})", style = MaterialTheme.typography.bodySmall)
            if (next != null) Text("Sonra: ${next.title}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    }
}
