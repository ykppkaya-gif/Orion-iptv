package com.iptv.player

data class Channel(
    val id: String, val name: String, val url: String,
    val logo: String?, val group: String, val epgId: String?,
    val alts: List<String> = emptyList()   // yedek kaynak URL'leri
)
data class Program(val start: Long, val stop: Long, val title: String)
/** type: "m3u" veya "xtream" */
data class SourceConfig(
    val type: String = "m3u", val url: String = "",
    val user: String = "", val pass: String = "", val epg: String = ""
)

data class Episode(val title: String, val season: Int, val num: Int, val url: String, val plot: String? = null)

/** kind: "movie" | "series". Xtream dizilerinde bölümler açılınca yüklenir (episodes boş), M3U'da hazır gelir. */
data class VodItem(
    val id: String, val title: String, val poster: String?, val group: String, val kind: String,
    val url: String? = null, val xid: String? = null,
    val year: String? = null, val rating: String? = null, val plot: String? = null,
    val episodes: List<Episode> = emptyList()
)
data class Progress(val url: String, val title: String, val poster: String?, val pos: Long, val dur: Long, val ts: Long)
data class VodPlay(val title: String, val url: String, val poster: String?, val epIdx: Int, val fromStart: Boolean = false)
