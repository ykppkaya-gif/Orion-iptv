@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iptv.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun fmtTime(ms: Long): String {
    val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

private val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

/** Film/dizi oynatıcı: arama çubuğu, kaldığı yerden devam, sonraki bölüm, ses/altyazı/hız. */
@Composable
fun VodPlayerScreen(vm: MainVM) {
    val play = vm.vodPlay ?: return
    val playNow by rememberUpdatedState(play)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { buildPlayer(ctx, live = false) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf(true) }
    var keyTick by remember { mutableIntStateOf(0) }
    var buffering by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var panel by remember { mutableStateOf(false) }
    var speedIdx by remember { mutableIntStateOf(1) }
    var vinfo by remember { mutableStateOf("") }
    val tries = remember { intArrayOf(0) }
    val focus = remember { FocusRequester() }
    val firstItem = remember { FocusRequester() }

    fun edit(f: (TrackSelectionParameters.Builder) -> TrackSelectionParameters.Builder) {
        player.trackSelectionParameters = f(player.trackSelectionParameters.buildUpon()).build()
    }
    fun save() {
        val d = player.duration
        if (d > 0 && d != C.TIME_UNSET) vm.saveProgress(playNow.url, playNow.title, playNow.poster, player.currentPosition, d)
    }
    fun seekBy(delta: Long) {
        val limit = if (dur > 0) dur else Long.MAX_VALUE
        val t = (player.currentPosition + delta).coerceIn(0L, limit)
        player.seekTo(t); pos = t
    }

    BackHandler { if (panel) panel = false else vm.exitVod() }
    LaunchedEffect(panel) { if (panel) runCatching { firstItem.requestFocus() } else runCatching { focus.requestFocus() } }

    // Yeni video: kaldığı yerden başla (bitmeye yakınsa baştan)
    LaunchedEffect(play.url) {
        tries[0] = 0; err = null; info = true; vinfo = ""
        val saved = vm.progress[play.url]
        val start = if (!play.fromStart && saved != null && saved.dur > 0 && saved.pos > 10_000 && saved.pos < saved.dur * 0.92) saved.pos else 0L
        edit { it.clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) }
        player.setMediaItem(MediaItem.fromUri(play.url), start); player.prepare(); player.playWhenReady = true
    }
    // Konum güncelle, her 10 sn'de ilerlemeyi kaydet
    LaunchedEffect(Unit) {
        var n = 0
        while (true) {
            pos = player.currentPosition
            dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
            playing = player.isPlaying
            if (++n % 20 == 0) save()
            delay(500)
        }
    }
    LaunchedEffect(info, panel) { while (info || panel) { vinfo = describeVideo(player.videoFormat); delay(1000) } }
    LaunchedEffect(info, playing, keyTick) { if (info && playing) { delay(4000); info = false } }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) { tries[0] = 0; err = null }
                if (state == Player.STATE_ENDED) {
                    vm.saveProgress(playNow.url, playNow.title, playNow.poster, player.duration, player.duration) // izlendi
                    if (vm.nextEpisode() != null) vm.playNext() else vm.exitVod()
                }
            }
            override fun onPlayerError(e: PlaybackException) {
                tries[0]++
                if (tries[0] > 3) { err = explain(e); return }
                err = "${explain(e)} — yeniden deneniyor (${tries[0]})"
                scope.launch { delay(1500L * tries[0]); player.prepare() }
            }
        }
        player.addListener(l)
        onDispose { save(); player.removeListener(l); player.release() }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) { save(); player.pause() }
            if (e == Lifecycle.Event.ON_START) player.play()
        }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }

    val audios = remember(tracks) { trackOpts(tracks, C.TRACK_TYPE_AUDIO, "Ses") }
    val subs = remember(tracks) { trackOpts(tracks, C.TRACK_TYPE_TEXT, "Altyazı") }
    val ai = audios.indexOfFirst { it.third }
    val si = subs.indexOfFirst { it.third }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                keyTick++
                if (e.key == Key.Menu || e.key == Key.Settings) { panel = !panel; return@onPreviewKeyEvent true }
                if (panel) return@onPreviewKeyEvent false
                info = true
                when (e.key) {
                    Key.DirectionLeft -> { seekBy(-10_000); true }
                    Key.DirectionRight -> { seekBy(10_000); true }
                    Key.DirectionDown, Key.MediaRewind -> { seekBy(-60_000); true }
                    Key.DirectionUp, Key.MediaFastForward -> { seekBy(60_000); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                        if (player.isPlaying) player.pause() else player.play(); true
                    }
                    Key.MediaPlay -> { player.play(); true }
                    Key.MediaPause -> { player.pause(); true }
                    Key.MediaNext, Key.ChannelUp -> { if (vm.nextEpisode() != null) { save(); vm.playNext() }; true }
                    else -> false
                }
            }
            .focusRequester(focus).focusable()
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c -> PlayerView(c).apply { useController = false; this.player = player; keepScreenOn = true; isFocusable = false } }
        )
        if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center))
        if (info || err != null) {
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xCC000000)).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(play.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1)
                LinearProgressIndicator(progress = { if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth().height(4.dp))
                Text("${fmtTime(pos)} / ${fmtTime(dur)}${if (!playing && !buffering) "   ⏸" else ""}", color = Color.White)
                if (vinfo.isNotEmpty()) Text("ℹ $vinfo", color = Color(0xFF90CAF9), style = MaterialTheme.typography.bodySmall)
                val e = err
                if (e != null) Text(e, color = Color(0xFFFFB74D))
                Text("◀▶ ±10 sn   ▲▼ ±1 dk   OK duraklat   MENU seçenekler", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
        }
        if (panel) {
            Column(Modifier.align(Alignment.CenterEnd).width(360.dp).background(Color(0xE6101426)).padding(12.dp)) {
                Text("Seçenekler", Modifier.padding(8.dp), style = MaterialTheme.typography.titleMedium, color = Color.White)
                FocusRow(modifier = Modifier.focusRequester(firstItem), onClick = {
                    if (audios.size > 1) edit { it.setOverrideForType(audios[(ai + 1) % audios.size].second) }
                }) { Text("🔊 Ses: ${audios.getOrNull(ai)?.first ?: "—"}") }
                FocusRow(onClick = {
                    if (subs.isNotEmpty()) {
                        val n = si + 1
                        if (n >= subs.size) edit { it.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) }
                        else edit { it.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(subs[n].second) }
                    }
                }) { Text("💬 Altyazı: ${if (si < 0) (if (subs.isEmpty()) "yok" else "Kapalı") else subs[si].first}") }
                FocusRow(onClick = { speedIdx = (speedIdx + 1) % speeds.size; player.setPlaybackSpeed(speeds[speedIdx]) }) {
                    Text("⏩ Hız: ${speeds[speedIdx]}x")
                }
                FocusRow(onClick = { vm.cycleLevelVod() }) { Text("🔉 Gece modu (ses eşitleme): ${LEVEL_NAMES[vm.levelVod]}") }
                FocusRow(onClick = { player.seekTo(0); panel = false }) { Text("↺ Baştan başla") }
                FocusRow(onClick = {
                    vm.toggleAfr()
                    player.setVideoChangeFrameRateStrategy(
                        if (vm.afr) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                    )
                }) { Text("🎞 Kare hızı eşleştir: ${if (vm.afr) "Açık" else "Kapalı"}") }
                if (vm.nextEpisode() != null) FocusRow(onClick = { save(); panel = false; vm.playNext() }) { Text("⏭ Sonraki bölüm") }
            }
        }
    }
}
