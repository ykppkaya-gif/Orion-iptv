package com.iptv.player

import android.util.Xml
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

object Net {
    const val UA = "VLC/3.0.20 LibVLC/3.0.20"
    val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true).build()

    /** URL'yi açar; gzip ise otomatik açar. */
    fun open(url: String): InputStream {
        val resp = client.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute()
        if (!resp.isSuccessful) { resp.close(); throw IOException("Sunucu hatası: HTTP ${resp.code}") }
        val body = resp.body ?: throw IOException("Boş yanıt")
        val bis = BufferedInputStream(body.byteStream(), 64 * 1024)
        bis.mark(2); val b1 = bis.read(); val b2 = bis.read(); bis.reset()
        return if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(bis) else bis
    }
}

object M3u {
    private val attr = Regex("([\\w-]+)=\"([^\"]*)\"")

    /** Döner: (kanallar, başlıktaki EPG linki) */
    fun parse(input: InputStream): Pair<List<Channel>, String?> {
        val out = ArrayList<Channel>()
        var epg: String? = null
        var name = ""; var logo: String? = null; var group = "Diğer"; var tvgId: String? = null
        var pending = false
        input.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                when {
                    line.startsWith("#EXTM3U") ->
                        epg = attr.findAll(line).firstOrNull { it.groupValues[1] == "url-tvg" || it.groupValues[1] == "x-tvg-url" }?.groupValues?.get(2)
                    line.startsWith("#EXTINF") -> {
                        val a = attr.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                        tvgId = a["tvg-id"]?.ifBlank { null }
                        logo = a["tvg-logo"]?.ifBlank { null }
                        group = a["group-title"]?.ifBlank { null } ?: "Diğer"
                        name = line.substringAfterLast(',').trim().ifBlank { a["tvg-name"] ?: "?" }
                        pending = true
                    }
                    line.isNotEmpty() && !line.startsWith("#") && pending -> {
                        out.add(Channel(line.hashCode().toString() + "_" + out.size, name, line, logo, group, tvgId))
                        pending = false
                    }
                }
            }
        }
        return out to epg
    }
}

object Xtream {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun base(c: SourceConfig): String {
        val u = c.url.trim().trimEnd('/')
        return if (u.startsWith("http")) u else "http://$u"
    }
    private fun api(c: SourceConfig, action: String) =
        "${base(c)}/player_api.php?username=${enc(c.user)}&password=${enc(c.pass)}&action=$action"

    fun epgUrl(c: SourceConfig) = "${base(c)}/xmltv.php?username=${enc(c.user)}&password=${enc(c.pass)}"

    private fun listOrEmpty(c: SourceConfig, action: String): JSONArray = try {
        JSONArray(Net.open(api(c, action)).bufferedReader().use { it.readText() })
    } catch (e: Exception) { JSONArray() }

    private fun cats(c: SourceConfig, action: String): Map<String, String> {
        val a = listOrEmpty(c, action); val m = HashMap<String, String>()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); m[o.optString("category_id")] = o.str("category_name") ?: "Diğer" }
        return m
    }

    /** Film + dizi listesi (hesapta VOD yoksa boş döner). */
    fun loadVod(c: SourceConfig): List<VodItem> {
        val out = ArrayList<VodItem>()
        val mc = cats(c, "get_vod_categories")
        val movies = listOrEmpty(c, "get_vod_streams")
        for (i in 0 until movies.length()) {
            val o = movies.getJSONObject(i); val id = o.str("stream_id") ?: continue
            out.add(VodItem("m$id", o.str("name") ?: "?", o.str("stream_icon"), mc[o.optString("category_id")] ?: "Diğer", "movie",
                url = "${base(c)}/movie/${c.user}/${c.pass}/$id.${o.str("container_extension") ?: "mp4"}", xid = id, rating = o.str("rating")))
        }
        val sc = cats(c, "get_series_categories")
        val series = listOrEmpty(c, "get_series")
        for (i in 0 until series.length()) {
            val o = series.getJSONObject(i); val id = o.str("series_id") ?: continue
            out.add(VodItem("s$id", o.str("name") ?: "?", o.str("cover"), sc[o.optString("category_id")] ?: "Diğer", "series",
                xid = id, year = o.str("releaseDate")?.take(4), rating = o.str("rating"), plot = o.str("plot")))
        }
        return out
    }

    /** Bir dizinin tüm bölümleri. */
    fun episodes(c: SourceConfig, seriesId: String): List<Episode> {
        val o = JSONObject(Net.open(api(c, "get_series_info") + "&series_id=" + enc(seriesId)).bufferedReader().use { it.readText() })
        val out = ArrayList<Episode>()
        fun add(arr: JSONArray?, season: Int) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val id = e.str("id") ?: continue
                val num = e.optInt("episode_num", i + 1)
                out.add(Episode(e.str("title") ?: "Bölüm $num", e.optInt("season", season).takeIf { it > 0 } ?: season, num,
                    "${base(c)}/series/${c.user}/${c.pass}/$id.${e.str("container_extension") ?: "mp4"}", e.optJSONObject("info")?.str("plot")))
            }
        }
        when (val ev = o.opt("episodes")) {
            is JSONObject -> for (k in ev.keys()) add(ev.optJSONArray(k), k.toIntOrNull() ?: 1)
            is JSONArray -> for (i in 0 until ev.length()) add(ev.optJSONArray(i), i + 1)
        }
        return out.sortedWith(compareBy({ it.season }, { it.num }))
    }

    /** Film ayrıntısı: (özet, yıl, puan) */
    fun vodInfo(c: SourceConfig, id: String): Triple<String?, String?, String?> {
        val o = JSONObject(Net.open(api(c, "get_vod_info") + "&vod_id=" + enc(id)).bufferedReader().use { it.readText() })
        val i = o.optJSONObject("info") ?: return Triple(null, null, null)
        return Triple(i.str("plot") ?: i.str("description"), i.str("releasedate")?.take(4), i.str("rating"))
    }

    fun load(c: SourceConfig): List<Channel> {
        val cats = JSONArray(Net.open(api(c, "get_live_categories")).bufferedReader().use { it.readText() })
        val names = HashMap<String, String>()
        for (i in 0 until cats.length()) {
            val o = cats.getJSONObject(i); names[o.optString("category_id")] = o.optString("category_name")
        }
        val arr = JSONArray(Net.open(api(c, "get_live_streams")).bufferedReader().use { it.readText() })
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val id = o.optString("stream_id")
            Channel(id, o.optString("name"), "${base(c)}/live/${c.user}/${c.pass}/$id.m3u8",
                o.str("stream_icon"),
                names[o.optString("category_id")] ?: "Diğer",
                o.str("epg_channel_id"))
        }
    }
}

object Epg {
    private fun ts(df: SimpleDateFormat, s: String?): Long {
        if (s == null) return 0L
        val t = s.trim().let { if (it.length == 14) "$it +0000" else it }
        return try { df.parse(t)!!.time } catch (e: Exception) { 0L }
    }

    /** Akış halinde okur; sadece bizim kanallarımızın, önümüzdeki 36 saatlik programlarını tutar. */
    fun parse(input: InputStream, wanted: Set<String>): Map<String, List<Program>> {
        val now = System.currentTimeMillis(); val limit = now + 36 * 3600_000L
        val p = Xml.newPullParser(); p.setInput(input, null)
        val df = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
        val res = HashMap<String, MutableList<Program>>()
        var ch: String? = null; var start = 0L; var stop = 0L; var title = ""
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                if (p.name == "programme") {
                    ch = p.getAttributeValue(null, "channel")
                    start = ts(df, p.getAttributeValue(null, "start"))
                    stop = ts(df, p.getAttributeValue(null, "stop")); title = ""
                } else if (p.name == "title" && ch != null && title.isEmpty()) {
                    title = p.nextText()
                }
            } else if (ev == XmlPullParser.END_TAG && p.name == "programme") {
                val c = ch
                if (c != null && c in wanted && stop > now && start < limit && title.isNotEmpty())
                    res.getOrPut(c) { ArrayList() }.add(Program(start, stop, title))
                ch = null
            }
            ev = p.next()
        }
        return res.mapValues { e -> e.value.sortedBy { it.start } }
    }
}

object Clean {
    private val brackets = Regex("\\[[^\\]]*\\]")
    private val prefix = Regex("^\\s*[A-Za-z]{2,3}\\s*[:|]\\s*")
    private val tags = Regex("\\b(FHD|UHD|HD|SD|4K|8K|HEVC|H265|RAW)\\b", RegexOption.IGNORE_CASE)
    private val spaces = Regex("\\s+")
    private val r4k = Regex("\\b(4K|UHD|8K)\\b", RegexOption.IGNORE_CASE)
    private val rfhd = Regex("\\bFHD\\b", RegexOption.IGNORE_CASE)
    private val rhd = Regex("\\bHD\\b", RegexOption.IGNORE_CASE)

    /** "TR: Show TV HD [RAW]" -> "Show TV" */
    fun name(raw: String): String =
        raw.replace(brackets, " ").replace(prefix, "").replace(tags, " ").replace(spaces, " ").trim().ifBlank { raw.trim() }

    private fun rank(raw: String) = when {
        r4k.containsMatchIn(raw) -> 3
        rfhd.containsMatchIn(raw) -> 2
        rhd.containsMatchIn(raw) -> 1
        else -> 0
    }

    /** Aynı grupta aynı (temizlenmiş) ada sahip kanalları birleştirir; en kaliteli ana, diğerleri yedek kaynak olur. */
    fun merge(list: List<Channel>): List<Channel> {
        val map = LinkedHashMap<String, MutableList<Pair<Int, Channel>>>()
        for (c in list) {
            val n = name(c.name)
            map.getOrPut(c.group + "|" + n.lowercase()) { ArrayList() }.add(rank(c.name) to c.copy(name = n))
        }
        return map.values.map { g ->
            val s = g.sortedByDescending { it.first }.map { it.second }
            s[0].copy(alts = s.drop(1).map { it.url }.filter { it != s[0].url }.distinct())
        }
    }
}

/** JSON null / boş değerleri "null" metni yerine gerçek null yapar. */
internal fun JSONObject.str(k: String): String? =
    if (isNull(k)) null else optString(k).trim().takeIf { it.isNotEmpty() && it != "null" }

object Vod {
    private val vodExt = Regex("\\.(mp4|mkv|avi|mov|wmv|flv|m4v|webm)$", RegexOption.IGNORE_CASE)
    private val seriesGrp = Regex("series|serie|dizi|season|sezon|tv show", RegexOption.IGNORE_CASE)
    private val sxe = Regex("^(.*?)[\\s._-]*[Ss](\\d{1,2})[\\s._-]*[Ee](\\d{1,3})")
    private val trEp = Regex("^(.*?)[\\s._-]*(\\d{1,2})\\.?\\s*[Ss]ezon[\\s._-]*(\\d{1,3})\\.?\\s*[Bb][öo]l[üu]m")

    /** "Show S01E02" / "Show 1. Sezon 2. Bölüm" -> (dizi adı, sezon, bölüm) */
    private fun episodeOf(name: String): Triple<String, Int, Int>? {
        sxe.find(name)?.let { m -> return Triple(m.groupValues[1].trim().ifBlank { name }, m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
        trEp.find(name)?.let { m -> return Triple(m.groupValues[1].trim().ifBlank { name }, m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
        return null
    }

    /** Canlı yayını yanlışlıkla VOD sanmamak için temkinli: sadece /movie/, /series/ yolu veya video dosya uzantısı. */
    private fun kind(c: Channel): String {
        val u = c.url.lowercase()
        if ("/live/" in u) return "live"
        if ("/movie/" in u) return "movie"
        if ("/series/" in u) return "series"
        val path = u.substringBefore('?').substringBefore('#')
        if (vodExt.containsMatchIn(path))
            return if (seriesGrp.containsMatchIn(c.group) || episodeOf(c.name) != null) "series" else "movie"
        return "live"
    }

    /** M3U girdilerini canlı / film / dizi olarak ayırır; dizi bölümlerini ada göre dizilere toplar. */
    fun split(all: List<Channel>): Pair<List<Channel>, List<VodItem>> {
        val live = ArrayList<Channel>()
        val out = ArrayList<VodItem>()
        val shows = LinkedHashMap<String, MutableList<Triple<Channel, Int, Int>>>()
        val showName = HashMap<String, String>()
        for (c in all) {
            when (kind(c)) {
                "live" -> live.add(c)
                "movie" -> out.add(VodItem("m" + c.url.hashCode(), Clean.name(c.name), c.logo, c.group, "movie", url = c.url))
                else -> {
                    val e = episodeOf(c.name)
                    if (e == null) out.add(VodItem("m" + c.url.hashCode(), Clean.name(c.name), c.logo, c.group, "movie", url = c.url))
                    else {
                        val title = Clean.name(e.first)
                        val key = c.group + "|" + title.lowercase()
                        showName[key] = title
                        shows.getOrPut(key) { ArrayList() }.add(Triple(c, e.second, e.third))
                    }
                }
            }
        }
        for ((key, list) in shows) {
            val sorted = list.sortedWith(compareBy({ it.second }, { it.third }))
            val first = sorted[0].first
            out.add(VodItem("s" + key.hashCode(), showName[key] ?: key, sorted.firstNotNullOfOrNull { it.first.logo }, first.group, "series",
                episodes = sorted.map { (ch, s, n) -> Episode(ch.name, s, n, ch.url) }))
        }
        return live to out
    }
}
