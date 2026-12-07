@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iptv.player

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Canlı yayın için ayarlanmış oynatıcı: uzun zaman aşımı, geniş tampon, decoder fallback. */
fun buildPlayer(ctx: Context, live: Boolean = true, leveler: LoudnessLeveler = LoudnessLeveler(live)): ExoPlayer {
    val http = DefaultHttpDataSource.Factory().setUserAgent(Net.UA)
        .setConnectTimeoutMs(10_000).setReadTimeoutMs(15_000).setAllowCrossProtocolRedirects(true)
    val load = DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 50_000, 2_000, 4_000).build()
    // Ses hattına otomatik seviye eşitleyici (kanallar arası ses farkını giderir) eklenir
    val renderers = object : DefaultRenderersFactory(ctx) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf<AudioProcessor>(leveler))
                .build()
    }.setEnableDecoderFallback(true)
    return ExoPlayer.Builder(ctx, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(http))
        .setLoadControl(load).build()
        .also {
            it.setVideoChangeFrameRateStrategy(
                if (AppPrefs.afr) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            )
        }
}

private val digitKeys = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
private val padKeys = listOf(Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9)
private fun digitOf(k: Key): Int? = digitKeys.indexOf(k).takeIf { it >= 0 } ?: padKeys.indexOf(k).takeIf { it >= 0 }

private fun hm(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

/** Hata kodunu anlaşılır Türkçe nedene çevirir. */
fun explain(e: PlaybackException): String {
    val http = e.cause as? HttpDataSource.InvalidResponseCodeException
    return when {
        http != null -> when (http.responseCode) {
            401, 403 -> "Yetki hatası: hesap süresi dolmuş ya da başka cihazda açık olabilir"
            404 -> "Kanal bulunamadı (404)"
            429, 458, 509 -> "Bağlantı limiti aşıldı"
            else -> "Sunucu hatası (HTTP ${http.responseCode})"
        }
        e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Sunucuya ulaşılamıyor, interneti kontrol et"
        e.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
            e.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED -> "Cihaz bu görüntüyü çözemedi"
        else -> "Yayın açılamadı (kod ${e.errorCode})"
    }
}

/** (etiket, seçim, şu an seçili mi) */
fun trackOpts(t: Tracks, type: Int, prefix: String): List<Triple<String, TrackSelectionOverride, Boolean>> {
    val out = ArrayList<Triple<String, TrackSelectionOverride, Boolean>>()
    t.groups.filter { it.type == type }.forEach { g ->
        for (i in 0 until g.length) {
            val f = g.getTrackFormat(i)
            val lang = f.language?.let { Locale(it).displayLanguage }?.takeIf { it.isNotBlank() }
            out.add(Triple(f.label ?: lang ?: "$prefix ${out.size + 1}", TrackSelectionOverride(g.mediaTrackGroup, i), g.isTrackSelected(i)))
        }
    }
    return out
}

private val qualities = listOf(
    Triple("Otomatik", Int.MAX_VALUE, Int.MAX_VALUE), Triple("2160p", 3840, 2160), Triple("1080p", 1920, 1080),
    Triple("720p", 1280, 720), Triple("480p", 854, 480)
)

@Composable
fun PlayerScreen(vm: MainVM) {
    val ch = vm.current ?: return
    val chNow by rememberUpdatedState(ch)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val leveler = remember { LoudnessLeveler(true) }
    val player = remember { buildPlayer(ctx, true, leveler) }
    var info by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var panel by remember { mutableStateOf(false) }
    var srcIdx by remember { mutableIntStateOf(0) }
    var qIdx by remember { mutableIntStateOf(0) }
    var vinfo by remember { mutableStateOf("") }
    var digits by remember { mutableStateOf("") }
    val attempts = remember { intArrayOf(0) }
    val focus = remember { FocusRequester() }
    val firstItem = remember { FocusRequester() }

    BackHandler { if (panel) panel = false else vm.screen = Screen.List }
    LaunchedEffect(panel) { if (panel) firstItem.requestFocus() else focus.requestFocus() }

    fun edit(f: (TrackSelectionParameters.Builder) -> TrackSelectionParameters.Builder) {
        player.trackSelectionParameters = f(player.trackSelectionParameters.buildUpon()).build()
    }
    /** Ana kaynak -> yedek 1 -> yedek 2 ... -> ana kaynak */
    fun switchSource() {
        val alts = chNow.alts
        if (alts.isEmpty()) return
        srcIdx = (srcIdx + 1) % (alts.size + 1); attempts[0] = 0
        val u = if (srcIdx == 0) chNow.url else alts[srcIdx - 1]
        player.setMediaItem(MediaItem.fromUri(u)); player.prepare(); player.playWhenReady = true
    }

    LaunchedEffect(ch.url) {
        attempts[0] = 0; err = null; info = true; srcIdx = 0; vinfo = ""
        edit { it.clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) }
        leveler.key = ch.url   // kanal başına ses seviyesi hafızası
        player.setMediaItem(MediaItem.fromUri(ch.url)); player.prepare(); player.playWhenReady = true
    }
    // Yayının gerçek çözünürlük/codec/bit hızı (bilgi çubuğu veya panel açıkken 1 sn'de bir)
    LaunchedEffect(info, panel) { while (info || panel) { vinfo = describeVideo(player.videoFormat); delay(1000) } }
    // 10 sn izlenen kanal "Son izlenenler"e eklenir
    LaunchedEffect(ch.url) { delay(10_000); vm.addRecent(ch) }
    // Bilgi çubuğu 4 sn sonra kapanır (kanal/favori değişince süre yenilenir)
    LaunchedEffect(info, ch.url, vm.favorites) { if (info) { delay(4000); info = false } }
    // Numara girişi: son rakamdan 1.5 sn sonra kanala atla
    LaunchedEffect(digits) {
        if (digits.isNotEmpty()) { delay(1500); vm.jump(digits.toInt()); digits = "" }
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) { attempts[0] = 0; err = null }
            }
            override fun onPlayerError(e: PlaybackException) {
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition(); player.prepare(); return
                }
                attempts[0]++
                // 3 başarısız denemeden sonra yedek kaynağa geç
                if (attempts[0] >= 3 && chNow.alts.isNotEmpty()) {
                    err = "${explain(e)} → yedek kaynağa geçiliyor"
                    switchSource(); return
                }
                if (attempts[0] > 20) { err = explain(e); return }
                err = "${explain(e)} — yeniden deneniyor (${attempts[0]})"
                scope.launch { delay(minOf(1000L * attempts[0], 8000L)); player.prepare() }
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release(); vm.saveLevels() }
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

    val audios = remember(tracks) { trackOpts(tracks, C.TRACK_TYPE_AUDIO, "Ses") }
    val subs = remember(tracks) { trackOpts(tracks, C.TRACK_TYPE_TEXT, "Altyazı") }
    val ai = audios.indexOfFirst { it.third }
    val si = subs.indexOfFirst { it.third }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (e.key == Key.Menu || e.key == Key.Settings) { panel = !panel; return@onPreviewKeyEvent true }
                if (panel) return@onPreviewKeyEvent false
                val d = digitOf(e.key)
                if (d != null) { if (digits.length < 4) digits += d; return@onPreviewKeyEvent true }
                when (e.key) {
                    Key.DirectionUp, Key.ChannelUp, Key.PageUp -> { vm.zap(1); true }
                    Key.DirectionDown, Key.ChannelDown, Key.PageDown -> { vm.zap(-1); true }
                    Key.DirectionLeft -> { vm.screen = Screen.List; true }
                    Key.Guide -> { vm.screen = Screen.Guide; true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (digits.isNotEmpty()) { vm.jump(digits.toInt()); digits = "" } else info = !info
                        true
                    }
                    Key.DirectionRight -> { vm.toggleFav(ch); info = true; true }
                    Key.MediaPlayPause -> { if (player.isPlaying) player.pause() else player.play(); true }
                    Key.MediaPlay -> { player.play(); true }
                    Key.MediaPause -> { player.pause(); true }
                    Key.MediaRewind -> { if (player.isCurrentMediaItemSeekable) player.seekTo(maxOf(0L, player.currentPosition - 30_000)); true }
                    Key.MediaFastForward -> { if (player.isCurrentMediaItemSeekable) player.seekTo(player.currentPosition + 30_000); true }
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
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xCC000000)).padding(24.dp)) {
                Text("${vm.numberOf(ch)}  ${if (ch.url in vm.favorites) "★ " else ""}${ch.name}",
                    style = MaterialTheme.typography.titleLarge, color = Color.White)
                val (now, next) = vm.nowNext(ch)
                if (now != null) Text("Şimdi: ${now.title}  (${hm(now.start)}–${hm(now.stop)})", color = Color.White)
                if (next != null) Text("Sonra: ${next.title}", color = Color.LightGray)
                if (vinfo.isNotEmpty()) Text("ℹ $vinfo", color = Color(0xFF90CAF9), style = MaterialTheme.typography.bodySmall)
                val e = err
                if (e != null) Text(e, color = Color(0xFFFFB74D))
                Text("→ favori   ← liste   MENU seçenekler   0-9 kanal no", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
        }
        if (digits.isNotEmpty())
            Text(digits, Modifier.align(Alignment.TopEnd).padding(32.dp), color = Color.White, style = MaterialTheme.typography.displayMedium)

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
                FocusRow(onClick = {
                    qIdx = (qIdx + 1) % qualities.size
                    val (_, w, h) = qualities[qIdx]
                    edit { it.setMaxVideoSize(w, h) }
                }) { Text("📺 Kalite: ${qualities[qIdx].first}") }
                if (ch.alts.isNotEmpty()) FocusRow(onClick = { switchSource() }) {
                    Text("⇄ Kaynak: ${srcIdx + 1}/${ch.alts.size + 1}")
                }
                if (vinfo.isNotEmpty()) Text("ℹ $vinfo", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = Color(0xFF90CAF9), style = MaterialTheme.typography.bodySmall)
                FocusRow(onClick = {
                    vm.toggleAfr()
                    player.setVideoChangeFrameRateStrategy(
                        if (vm.afr) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                    )
                }) { Text("🎞 Kare hızı eşleştir: ${if (vm.afr) "Açık" else "Kapalı"}") }
                FocusRow(onClick = { vm.cycleLevelLive() }) { Text("🔉 Ses eşitleme: ${LEVEL_NAMES[vm.levelLive]}") }
                FocusRow(onClick = { vm.cycleSleep() }) {
                    Text("⏲ Uyku: ${if (vm.sleepMin == 0) "Kapalı" else "${vm.sleepMin} dk"}")
                }
                FocusRow(onClick = { vm.toggleFav(ch) }) { Text(if (ch.url in vm.favorites) "★ Favoriden çıkar" else "☆ Favoriye ekle") }
                FocusRow(onClick = { panel = false; vm.screen = Screen.Guide }) { Text("📺 TV Rehberi") }
            }
        }
    }
}
