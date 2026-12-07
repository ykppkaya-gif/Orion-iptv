package com.iptv.player

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest

enum class Screen { Setup, List, Player, Lock, Guide, Remote, Activation, Vod, VodDetail, VodPlayer, Update }

const val FAV = "__fav__"
const val RECENT = "__recent__"

class MainVM(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    var screen by mutableStateOf(Screen.Setup)
    var config by mutableStateOf(store.loadConfig() ?: SourceConfig())
    var channels by mutableStateOf<List<Channel>>(emptyList())
    var groups by mutableStateOf<List<String>>(emptyList())
    var group by mutableStateOf<String?>(null)
    var current by mutableStateOf<Channel?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var epg by mutableStateOf<Map<String, List<Program>>>(emptyMap())
    var query by mutableStateOf("")
    var favorites by mutableStateOf(store.favorites())
    var pinHash by mutableStateOf(store.pinHash)
    var lockedGroups by mutableStateOf(store.lockedGroups())
    var unlocked by mutableStateOf(false)
    var pinError by mutableStateOf<String?>(null)
    var preview by mutableStateOf<Channel?>(null)
    var previewOn by mutableStateOf(store.preview)
    var afr by mutableStateOf(store.afr)
    var levelLive by mutableStateOf(store.levelLive)
    var levelVod by mutableStateOf(store.levelVod)
    var recents by mutableStateOf(store.recents())
    var sleepMin by mutableStateOf(0)
    var sleepAt by mutableStateOf(0L)
    var afterUnlock: Screen? = null

    // --- Cihaz kimliği + portal ---
    private val devId = Device.id(app, store)
    val mac = Device.mac(devId, app.packageName)
    val key = Device.key(devId)
    var portalUrl by mutableStateOf(if (PORTAL_URL.isNotBlank()) PORTAL_URL else store.portalUrl)
    var portalStatus by mutableStateOf<String?>(null)
    var portalMsg by mutableStateOf<String?>(null)
    var portalExpires by mutableStateOf<String?>(null)
    val portalOn: Boolean get() = portalUrl.isNotBlank()
    val portalLocked: Boolean get() = PORTAL_URL.isNotBlank()

    // --- Güncelleme ---
    private val appCtx = app
    val appVersion: String = "${Updater.versionName(app)} (${Updater.versionCode(app)})"
    var update by mutableStateOf<UpdateInfo?>(null)
    var updateProgress by mutableStateOf<Float?>(null)
    var updateMsg by mutableStateOf<String?>(null)
    var updateStatus by mutableStateOf<String?>(null)
    private val updateBase: String get() = if (UPDATE_URL.isNotBlank()) UPDATE_URL else portalUrl

    // --- Film & Dizi (VOD) ---
    var vod by mutableStateOf<List<VodItem>>(emptyList())
    var vodTab by mutableStateOf("movie")            // movie | series | continue
    var vodGroup by mutableStateOf<String?>(null)
    var vodQuery by mutableStateOf("")
    var vodSel by mutableStateOf<VodItem?>(null)
    var vodEpisodes by mutableStateOf<List<Episode>>(emptyList())
    var vodSeason by mutableStateOf(1)
    var vodInfo by mutableStateOf<Triple<String?, String?, String?>?>(null)
    var vodBusy by mutableStateOf(false)
    var vodErr by mutableStateOf<String?>(null)
    var vodPlay by mutableStateOf<VodPlay?>(null)
    var progress by mutableStateOf(store.loadProgress())
    private var vodReturn: Screen = Screen.Vod
    private val locking: Boolean get() = pinHash != null && !unlocked
    private var fails = 0
    private var blockedUntil = 0L

    private fun setChannels(l: List<Channel>) {
        channels = l; groups = l.map { it.group }.distinct().sorted()
    }

    fun connect(c: SourceConfig) { config = c; store.saveConfig(c); refresh() }

    fun refresh() {
        val c = config
        if (c.url.isBlank() || loading) return
        viewModelScope.launch {
            loading = true; error = null
            try {
                val r: Triple<List<Channel>, String?, List<VodItem>?> = withContext(Dispatchers.IO) {
                    if (c.type == "xtream") Triple(Xtream.load(c), Xtream.epgUrl(c), null)
                    else {
                        val (all, epgUrl) = Net.open(c.url.trim()).use { M3u.parse(it) }
                        val (live, films) = Vod.split(all)   // canlı / film / dizi ayrımı
                        Triple(live, epgUrl, films)
                    }
                }
                val films = r.third
                if (r.first.isEmpty() && c.type != "xtream" && films.isNullOrEmpty()) throw IOException("Kanal bulunamadı")
                val list = Clean.merge(r.first)   // adları sadeleştir, aynı kanalın kopyalarını yedek kaynak yap
                withContext(Dispatchers.IO) { store.saveChannels(list) }
                setChannels(list)
                if (films != null) setVod(films) else loadXtreamVod(c)
                if (screen == Screen.Setup || screen == Screen.Remote || screen == Screen.Activation) screen = Screen.List
                loadEpg(c.epg.ifBlank { r.second }, list)
            } catch (e: Exception) {
                error = e.message ?: "Bağlantı hatası"
            } finally { loading = false }
        }
    }

    private fun loadEpg(url: String?, list: List<Channel>) {
        if (url.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                val ids = list.mapNotNull { it.epgId }.toSet()
                if (ids.isEmpty()) return@launch
                epg = withContext(Dispatchers.IO) { Net.open(url).use { Epg.parse(it, ids) } }
            } catch (_: Exception) { /* EPG yoksa yayın yine çalışır */ }
        }
    }

    fun nowNext(ch: Channel): Pair<Program?, Program?> {
        val l = ch.epgId?.let { epg[it] } ?: return null to null
        val t = System.currentTimeMillis()
        val i = l.indexOfFirst { t >= it.start && t < it.stop }
        return if (i < 0) null to l.firstOrNull { it.start > t } else l[i] to l.getOrNull(i + 1)
    }

    private fun hash(p: String) = MessageDigest.getInstance("SHA-256")
        .digest("iptv:$p".toByteArray()).joinToString("") { "%02x".format(it) }

    /** PIN var ve henüz açılmadıysa kilitli gruplar gizlenir. */
    fun hidden(ch: Channel) = pinHash != null && !unlocked && ch.group in lockedGroups
    fun shownGroups() = groups.filter { !(pinHash != null && !unlocked && it in lockedGroups) }

    fun setPin(p: String): Boolean {
        if (p.length < 4) { pinError = "En az 4 rakam gerekli"; return false }
        pinHash = hash(p); store.pinHash = pinHash; unlocked = true; pinError = null; return true
    }
    fun tryUnlock(p: String): Boolean {
        val now = System.currentTimeMillis()
        if (now < blockedUntil) { pinError = "Çok fazla deneme. ${(blockedUntil - now) / 1000 + 1} sn bekle"; return false }
        if (hash(p) == pinHash) { unlocked = true; fails = 0; pinError = null; return true }
        fails++
        if (fails >= 5) { blockedUntil = now + 60_000; fails = 0; pinError = "5 yanlış deneme. 60 sn bekle" }
        else pinError = "Yanlış PIN"
        return false
    }
    fun addRecent(ch: Channel) {
        recents = (listOf(ch.url) + recents.filter { it != ch.url }).take(20); store.saveRecents(recents)
    }
    fun cycleSleep() {
        sleepMin = when (sleepMin) { 0 -> 30; 30 -> 60; 60 -> 90; else -> 0 }
        sleepAt = if (sleepMin == 0) 0L else System.currentTimeMillis() + sleepMin * 60_000L
    }
    /** PIN varsa ve kilitliyse Ayarlar'a girmeden önce PIN ister. */
    fun openSettings() {
        if (portalLocked) screen = Screen.Activation   // portal modunda kendi playlist'ini girmek yok
        else if (pinHash != null && !unlocked) { pinError = null; afterUnlock = Screen.Setup; screen = Screen.Lock }
        else screen = Screen.Setup
    }

    // ---------------- Güncelleme ----------------
    fun checkUpdate(manual: Boolean = false) {
        val b = updateBase
        if (b.isBlank()) { if (manual) updateStatus = "Güncelleme adresi tanımlı değil"; return }
        viewModelScope.launch {
            try {
                val u = withContext(Dispatchers.IO) { Updater.check(b, Updater.versionCode(appCtx)) }
                update = u
                if (manual) updateStatus = if (u == null) "✔ Güncel sürümdesin" else "Yeni sürüm: ${u.name}"
                if (u != null && u.mandatory) screen = Screen.Update   // zorunlu güncelleme
            } catch (e: Exception) { if (manual) updateStatus = "Kontrol edilemedi" }
        }
    }

    fun startUpdate(ctx: android.content.Context) {
        val u = update ?: return
        if (updateProgress != null) return
        viewModelScope.launch {
            updateProgress = 0f; updateMsg = null
            try {
                val f = withContext(Dispatchers.IO) { Updater.download(ctx, u) { updateProgress = it } }
                updateProgress = null
                if (!Updater.install(ctx, f))
                    updateMsg = "Önce bu uygulamaya \"bilinmeyen kaynaklardan yükleme\" izni ver (Ayarlar > Güvenlik), sonra tekrar dene."
            } catch (e: Exception) { updateProgress = null; updateMsg = e.message ?: "Güncelleme başarısız" }
        }
    }

    fun leaveUpdate() {
        screen = if (portalOn && !portalAllowed()) Screen.Activation else if (channels.isNotEmpty()) Screen.List else Screen.Setup
    }

    // ---------------- VOD ----------------
    private fun setVod(v: List<VodItem>) {
        vod = v
        viewModelScope.launch(Dispatchers.IO) { store.saveVod(v) }
    }

    private fun loadXtreamVod(c: SourceConfig) {
        viewModelScope.launch {
            try { setVod(withContext(Dispatchers.IO) { Xtream.loadVod(c) }) } catch (_: Exception) { }
        }
    }

    fun setVodTab(t: String) { vodTab = t; vodGroup = null }

    fun fraction(url: String): Float = progress[url]?.let { if (it.dur > 0) it.pos.toFloat() / it.dur else 0f } ?: 0f

    private fun continueItems(): List<VodItem> =
        progress.values.filter { it.dur > 0 && it.pos > 30_000 && it.pos < it.dur * 0.92 }
            .sortedByDescending { it.ts }
            .map { VodItem("c" + it.url.hashCode(), it.title, it.poster, "Devam", "movie", url = it.url) }

    fun vodVisible(): List<VodItem> {
        var l: List<VodItem> = if (vodTab == "continue") continueItems()
        else vod.filter { it.kind == vodTab && (vodGroup == null || it.group == vodGroup) }
        if (locking) l = l.filter { it.group !in lockedGroups }
        val q = vodQuery.trim()
        if (q.isNotEmpty()) l = l.filter { it.title.contains(q, ignoreCase = true) }
        return l
    }

    fun vodGroupsFor(tab: String): List<String> =
        vod.asSequence().filter { it.kind == tab }.map { it.group }.distinct().sorted()
            .filter { !(locking && it in lockedGroups) }.toList()

    /** Ebeveyn kilidinde seçilebilecek tüm gruplar (canlı + film + dizi kategorileri). */
    fun lockables(): List<String> = (groups + vod.map { it.group }).distinct().sorted()

    fun onVodClick(v: VodItem) {
        if (vodTab == "continue" && v.url != null) playVod(v.title, v.url, v.poster) else openVod(v)
    }

    fun openVod(item: VodItem) {
        vodSel = item; vodEpisodes = item.episodes
        vodSeason = item.episodes.minOfOrNull { it.season } ?: 1
        vodInfo = null; vodErr = null; screen = Screen.VodDetail
        val c = config
        if (c.type == "xtream" && item.xid != null) {
            viewModelScope.launch {
                vodBusy = true
                try {
                    if (item.kind == "series") {
                        val eps = withContext(Dispatchers.IO) { Xtream.episodes(c, item.xid) }
                        if (vodSel?.id == item.id) { vodEpisodes = eps; vodSeason = eps.minOfOrNull { it.season } ?: 1 }
                    } else {
                        val i = withContext(Dispatchers.IO) { Xtream.vodInfo(c, item.xid) }
                        if (vodSel?.id == item.id) vodInfo = i
                    }
                } catch (e: Exception) { vodErr = "Bilgi alınamadı" } finally { vodBusy = false }
            }
        }
    }

    fun playVod(title: String, url: String, poster: String?, epIdx: Int = -1, fromStart: Boolean = false) {
        vodReturn = if (screen == Screen.VodDetail) Screen.VodDetail else Screen.Vod
        vodPlay = VodPlay(title, url, poster, epIdx, fromStart); screen = Screen.VodPlayer
    }

    fun nextEpisode(): Episode? { val p = vodPlay ?: return null; return if (p.epIdx < 0) null else vodEpisodes.getOrNull(p.epIdx + 1) }

    fun playNext() {
        val p = vodPlay ?: return
        val n = vodEpisodes.getOrNull(p.epIdx + 1) ?: return
        vodSeason = n.season
        vodPlay = VodPlay("${vodSel?.title ?: ""} · S${n.season}E${n.num}", n.url, p.poster, p.epIdx + 1)
    }

    fun exitVod() { screen = vodReturn }

    fun saveProgress(url: String, title: String, poster: String?, pos: Long, dur: Long) {
        if (dur <= 0 || pos < 0) return
        val m = (progress + (url to Progress(url, title, poster, pos, dur, System.currentTimeMillis())))
            .entries.sortedByDescending { it.value.ts }.take(150).associate { it.key to it.value }
        progress = m; store.saveProgress(m)
    }

    /** Portal yoksa serbest; varsa aktif olmalı ya da son başarılı kontrolün 3 günlük ek süresi içinde olmalı. */
    fun portalAllowed() = !portalOn || portalStatus == "active" || store.portalOkUntil > System.currentTimeMillis()

    fun savePortalUrl(u: String) {
        if (portalLocked) return
        portalUrl = u.trim(); store.portalUrl = portalUrl; portalStatus = null; syncPortal()
    }

    fun syncPortal() {
        if (!portalOn) return
        viewModelScope.launch {
            try {
                val r = withContext(Dispatchers.IO) { Portal.fetch(portalUrl, mac, key) }
                portalStatus = r.status; portalMsg = r.message; portalExpires = r.expires
                val cfg = r.cfg
                if (r.status == "active" && cfg != null) {
                    store.portalOkUntil = System.currentTimeMillis() + 3 * 86_400_000L
                    if (cfg != config) connect(cfg)
                    else if (channels.isEmpty()) refresh()
                    else if (screen == Screen.Activation) screen = Screen.List
                } else revoke()
            } catch (e: Exception) {
                // Ağ hatası: ek süre varsa çalışmaya devam, yoksa kilitli kal
                if (!portalAllowed()) { portalStatus = "offline"; portalMsg = "Sunucuya ulaşılamıyor" }
            }
        }
    }

    /** Pasif/süresi dolmuş/engelli: hesabı ve kanal önbelleğini sil, aktivasyon ekranına dön. */
    private fun revoke() {
        store.portalOkUntil = 0L; store.clearChannels(); store.saveConfig(SourceConfig())
        config = SourceConfig(); setChannels(emptyList()); epg = emptyMap(); current = null
        vod = emptyList(); store.clearVod()
        screen = Screen.Activation
    }

    fun cycleLevelLive() { levelLive = (levelLive + 1) % 3; store.levelLive = levelLive; AppPrefs.levelLive = levelLive }
    fun cycleLevelVod() { levelVod = (levelVod + 1) % 3; store.levelVod = levelVod; AppPrefs.levelVod = levelVod }
    /** Öğrenilen kanal ses seviyelerini diske yaz (en fazla 500 kanal). */
    fun saveLevels() {
        val snap = LevelMemory.map.entries.take(500).associate { it.key to it.value }
        viewModelScope.launch(Dispatchers.IO) { store.saveLevels(snap) }
    }
    fun toggleAfr() { afr = !afr; store.afr = afr; AppPrefs.afr = afr }
    fun togglePreview() { previewOn = !previewOn; store.preview = previewOn }
    fun relock() { unlocked = false; group = null; query = ""; preview = null; vodGroup = null; vodSel = null }
    fun removePin() {
        pinHash = null; store.pinHash = null; lockedGroups = emptySet(); store.saveLocked(emptySet()); unlocked = false
    }
    fun toggleLock(g: String) {
        lockedGroups = if (g in lockedGroups) lockedGroups - g else lockedGroups + g
        store.saveLocked(lockedGroups)
    }

    private fun select(ch: Channel) { current = ch; store.lastUrl = ch.url }
    fun play(ch: Channel) { select(ch); screen = Screen.Player }

    fun toggleFav(ch: Channel) {
        favorites = if (ch.url in favorites) favorites - ch.url else favorites + ch.url
        store.saveFavorites(favorites)
    }

    /** Listede görünen kanallar (grup / favori / arama filtreli). Kanal numarası = bu listedeki sıra. */
    fun visible(): List<Channel> {
        var l = when (group) {
            null -> channels
            FAV -> channels.filter { it.url in favorites }
            RECENT -> recents.mapNotNull { u -> channels.firstOrNull { it.url == u } }
            else -> channels.filter { it.group == group }
        }.filter { !hidden(it) }
        val q = query.trim()
        if (q.isNotEmpty()) l = l.filter { it.name.contains(q, ignoreCase = true) }
        return l
    }

    fun numberOf(ch: Channel) = visible().indexOfFirst { it.url == ch.url } + 1

    fun zap(d: Int) {
        val l = visible()
        if (l.isEmpty()) return
        val i = l.indexOfFirst { it.url == current?.url }.coerceAtLeast(0)
        select(l[(i + d + l.size) % l.size])
    }

    fun jump(n: Int) { val l = visible(); if (n in 1..l.size) select(l[n - 1]) }

    init {
        val cached = store.loadChannels()
        if (cached.isNotEmpty()) {
            setChannels(cached)
            // Son izlenen kanalla doğrudan aç
            val last = cached.firstOrNull { it.url == store.lastUrl && !hidden(it) }
            if (last != null) { current = last; screen = Screen.Player } else screen = Screen.List
        }
        if (config.url.isNotBlank()) refresh()
        AppPrefs.afr = afr; AppPrefs.levelLive = levelLive; AppPrefs.levelVod = levelVod
        LevelMemory.map.putAll(store.loadLevels())
        viewModelScope.launch { vod = withContext(Dispatchers.IO) { store.loadVod() } }
        if (portalOn) {
            if (!portalAllowed()) { current = null; screen = Screen.Activation }
            syncPortal()
        }
        checkUpdate()
    }
}
