package com.iptv.player

import android.content.Context
import android.provider.Settings
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Cihaz kimliği. Android 10+ gerçek MAC adresini uygulamalara vermediği için, cihaza özgü ve kalıcı
 * (yeniden kurulumda aynı kalan) MAC biçiminde bir kimlik üretilir. İlk bayt 02 = yerel atanmış adres,
 * yani gerçek bir donanım MAC'iyle karışmaz.
 */
object Device {
    private const val ALPHA = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // 32 karakter, I/O/0/1 yok

    fun id(ctx: Context, store: Store): String =
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID)?.takeIf { it.isNotBlank() }
            ?: store.fallbackId()

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())

    fun mac(id: String, pkg: String): String {
        val h = sha("mac:$id:$pkg")
        return (listOf(0x02) + h.take(5).map { it.toInt() and 0xFF }).joinToString(":") { "%02X".format(it) }
    }

    fun key(id: String): String {
        val h = sha("key:$id")
        val s = (0 until 8).map { ALPHA[h[it].toInt() and 31] }.joinToString("")
        return s.substring(0, 4) + "-" + s.substring(4)
    }
}

data class PortalResult(val status: String, val cfg: SourceConfig?, val expires: String?, val message: String?)

object Portal {
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    fun fetch(base: String, mac: String, key: String): PortalResult {
        val url = base.trim().trimEnd('/') + "/api/device?mac=${enc(mac)}&key=${enc(key)}"
        val o = JSONObject(Net.open(url).bufferedReader().use { it.readText() })
        val st = o.optString("status", "unknown")
        val cfg = if (st == "active")
            SourceConfig(o.optString("type", "m3u"), o.optString("url"), o.optString("user"), o.optString("pass"), o.optString("epg"))
        else null
        return PortalResult(st, cfg, o.optString("expires").ifBlank { null }, o.optString("message").ifBlank { null })
    }
}
