package com.iptv.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class UpdateInfo(val code: Int, val name: String, val apkUrl: String, val notes: String, val mandatory: Boolean, val sha256: String)

/**
 * Kendi sunucundan güncelleme. Güvenlik: Android, güncelleme APK'sının imzasını kurulu uygulamayla karşılaştırır;
 * aynı anahtarla imzalanmamış bir APK güncelleme olarak ASLA kurulmaz. Ayrıca indirilen dosyanın sha256'sı doğrulanır.
 */
object Updater {
    fun versionCode(ctx: Context): Int =
        PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0)).toInt()

    fun versionName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    /** Yeni sürüm varsa bilgisini, yoksa null döner. */
    fun check(base: String, currentCode: Int): UpdateInfo? {
        val url = base.trim().trimEnd('/') + "/api/update?code=$currentCode"
        val o = JSONObject(Net.open(url).bufferedReader().use { it.readText() })
        if (!o.optBoolean("update", false)) return null
        val code = o.optInt("code", 0)
        if (code <= currentCode) return null
        return UpdateInfo(code, o.optString("name"), o.optString("url"), o.optString("notes"),
            o.optBoolean("mandatory", false), o.optString("sha256").lowercase())
    }

    fun download(ctx: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates"); dir.mkdirs(); dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "update.apk")
        val req = Request.Builder().url(info.apkUrl).header("User-Agent", Net.UA).build()
        Net.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("İndirme hatası: HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("Boş yanıt")
            val total = body.contentLength()
            val md = MessageDigest.getInstance("SHA-256")
            body.byteStream().use { input ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024); var done = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        os.write(buf, 0, n); md.update(buf, 0, n); done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (info.sha256.isNotEmpty() && hex != info.sha256) { out.delete(); throw IOException("Dosya doğrulanamadı (sha256 uyuşmuyor)") }
        }
        return out
    }

    /** true: kurulum ekranı açıldı. false: önce "bilinmeyen kaynaklar" izni gerekiyor (ayar ekranı açıldı veya mesaj gösterilmeli). */
    fun install(ctx: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            try {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) { /* bazı TV box'larda bu ekran yok */ }
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}
