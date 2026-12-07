package com.iptv.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Ayarlar + kanal önbelleği (açılışta anında liste göstermek için). */
class Store(ctx: Context) {
    private val sp = ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
    private val cache = File(ctx.filesDir, "channels.json")
    private val vodFile = File(ctx.filesDir, "vod.json")
    private val progFile = File(ctx.filesDir, "progress.json")
    private val lvlFile = File(ctx.filesDir, "levels.json")

    fun loadConfig(): SourceConfig? {
        val u = sp.getString("url", null) ?: return null
        return SourceConfig(
            sp.getString("type", "m3u")!!, u,
            sp.getString("user", "")!!, sp.getString("pass", "")!!, sp.getString("epg", "")!!
        )
    }
    fun saveConfig(c: SourceConfig) {
        sp.edit().putString("type", c.type).putString("url", c.url)
            .putString("user", c.user).putString("pass", c.pass).putString("epg", c.epg).apply()
    }
    fun favorites(): Set<String> = sp.getStringSet("fav", emptySet())!!.toSet()
    fun saveFavorites(s: Set<String>) { sp.edit().putStringSet("fav", s).apply() }
    var lastUrl: String?
        get() = sp.getString("last", null)
        set(v) { sp.edit().putString("last", v).apply() }

    var pinHash: String?
        get() = sp.getString("pin", null)
        set(v) { sp.edit().apply { if (v == null) remove("pin") else putString("pin", v) }.apply() }
    fun lockedGroups(): Set<String> = sp.getStringSet("locked", emptySet())!!.toSet()
    fun saveLocked(s: Set<String>) { sp.edit().putStringSet("locked", s).apply() }

    var preview: Boolean
        get() = sp.getBoolean("preview", true)
        set(v) { sp.edit().putBoolean("preview", v).apply() }

    fun recents(): List<String> = try {
        val a = JSONArray(sp.getString("recent", "[]")); List(a.length()) { a.getString(it) }
    } catch (e: Exception) { emptyList() }
    fun saveRecents(l: List<String>) { sp.edit().putString("recent", JSONArray(l).toString()).apply() }

    var portalUrl: String
        get() = sp.getString("portal", "") ?: ""
        set(v) { sp.edit().putString("portal", v).apply() }
    var portalOkUntil: Long
        get() = sp.getLong("portal_ok", 0L)
        set(v) { sp.edit().putLong("portal_ok", v).apply() }
    fun fallbackId(): String = sp.getString("fid", null)
        ?: java.util.UUID.randomUUID().toString().also { sp.edit().putString("fid", it).apply() }
    fun clearChannels() { cache.delete() }

    fun saveVod(l: List<VodItem>) {
        val arr = JSONArray()
        for (v in l) {
            val eps = JSONArray()
            v.episodes.forEach { e -> eps.put(JSONObject().put("t", e.title).put("s", e.season).put("n", e.num).put("u", e.url)) }
            arr.put(JSONObject().put("i", v.id).put("t", v.title).put("p", v.poster ?: "").put("g", v.group).put("k", v.kind)
                .put("u", v.url ?: "").put("x", v.xid ?: "").put("y", v.year ?: "").put("r", v.rating ?: "")
                .put("l", v.plot ?: "").put("e", eps))
        }
        vodFile.writeText(arr.toString())
    }
    fun loadVod(): List<VodItem> {
        if (!vodFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(vodFile.readText())
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val ea = o.optJSONArray("e")
                VodItem(o.getString("i"), o.getString("t"), o.optString("p").ifEmpty { null }, o.getString("g"), o.getString("k"),
                    o.optString("u").ifEmpty { null }, o.optString("x").ifEmpty { null }, o.optString("y").ifEmpty { null },
                    o.optString("r").ifEmpty { null }, o.optString("l").ifEmpty { null },
                    if (ea == null) emptyList() else List(ea.length()) { j ->
                        val e = ea.getJSONObject(j); Episode(e.getString("t"), e.getInt("s"), e.getInt("n"), e.getString("u"))
                    })
            }
        } catch (e: Exception) { emptyList() }
    }
    fun clearVod() { vodFile.delete() }

    fun loadProgress(): Map<String, Progress> = try {
        val a = JSONArray(if (progFile.exists()) progFile.readText() else "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.associate { o ->
            o.getString("u") to Progress(o.getString("u"), o.getString("t"), o.optString("p").ifEmpty { null },
                o.getLong("s"), o.getLong("d"), o.getLong("a"))
        }
    } catch (e: Exception) { emptyMap() }
    fun saveProgress(m: Map<String, Progress>) {
        val a = JSONArray()
        m.values.forEach { a.put(JSONObject().put("u", it.url).put("t", it.title).put("p", it.poster ?: "").put("s", it.pos).put("d", it.dur).put("a", it.ts)) }
        progFile.writeText(a.toString())
    }

    var levelLive: Int
        get() = sp.getInt("lvl_live", 1)
        set(v) { sp.edit().putInt("lvl_live", v).apply() }
    var levelVod: Int
        get() = sp.getInt("lvl_vod", 0)
        set(v) { sp.edit().putInt("lvl_vod", v).apply() }

    var afr: Boolean
        get() = sp.getBoolean("afr", true)
        set(v) { sp.edit().putBoolean("afr", v).apply() }

    fun loadLevels(): Map<String, Float> = try {
        val o = JSONObject(if (lvlFile.exists()) lvlFile.readText() else "{}")
        o.keys().asSequence().associateWith { o.getDouble(it).toFloat() }
    } catch (e: Exception) { emptyMap() }
    fun saveLevels(m: Map<String, Float>) {
        val o = JSONObject(); m.forEach { (k, v) -> o.put(k, v.toDouble()) }
        lvlFile.writeText(o.toString())
    }

    fun saveChannels(list: List<Channel>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("i", it.id).put("n", it.name).put("u", it.url)
                .put("l", it.logo ?: "").put("g", it.group).put("e", it.epgId ?: "").put("a", JSONArray(it.alts)))
        }
        cache.writeText(arr.toString())
    }
    fun loadChannels(): List<Channel> {
        if (!cache.exists()) return emptyList()
        return try {
            val arr = JSONArray(cache.readText())
            List(arr.length()) {
                val o = arr.getJSONObject(it)
                Channel(o.getString("i"), o.getString("n"), o.getString("u"),
                    o.optString("l").ifEmpty { null }, o.getString("g"), o.optString("e").ifEmpty { null },
                    o.optJSONArray("a").let { a -> if (a == null) emptyList() else List(a.length()) { j -> a.getString(j) } })
            }
        } catch (e: Exception) { emptyList() }
    }
}
