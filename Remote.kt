package com.iptv.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import fi.iki.elonen.NanoHTTPD
import java.net.Inet4Address
import java.net.NetworkInterface

/** Aynı Wi-Fi'deki telefondan kaynak bilgisi almak için geçici mini web sunucusu. */
class RemoteServer(port: Int, private val token: String, private val onSave: (SourceConfig) -> Unit) : NanoHTTPD(port) {
    private fun page(body: String) = NanoHTTPD.newFixedLengthResponse(
        NanoHTTPD.Response.Status.OK, "text/html; charset=utf-8",
        "<meta name=viewport content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;padding:20px'>$body</body>"
    )

    override fun serve(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        if (session.method == NanoHTTPD.Method.POST) {
            try { session.parseBody(HashMap<String, String>()) } catch (e: Exception) { }
            fun f(n: String) = session.parameters[n]?.firstOrNull().orEmpty().trim()
            if (f("k") != token) return page("Geçersiz oturum. TV'deki QR'ı yeniden okut.")
            onSave(SourceConfig(f("type").ifEmpty { "m3u" }, f("url"), f("user"), f("pass"), f("epg")))
            return page("<h2>✔ Gönderildi</h2>TV'ye bak, kanallar yükleniyor.")
        }
        if (session.parameters["k"]?.firstOrNull() != token) return page("Geçersiz bağlantı. TV'deki QR'ı okut.")
        return page(
            """<h2>IPTV Player kurulum</h2>
<form method=post>
<input type=hidden name=k value='$token'>
<p>Tür:<br><select name=type style='width:100%;font-size:18px'><option value=m3u>M3U linki</option><option value=xtream>Xtream Codes</option></select></p>
<p>Link / Sunucu:<br><input name=url style='width:100%;font-size:18px' placeholder='http://...'></p>
<p>Kullanıcı (Xtream):<br><input name=user style='width:100%;font-size:18px'></p>
<p>Şifre (Xtream):<br><input type=password name=pass style='width:100%;font-size:18px'></p>
<p>EPG linki (isteğe bağlı):<br><input name=epg style='width:100%;font-size:18px'></p>
<button style='font-size:20px;padding:10px 24px'>TV'ye gönder</button></form>"""
        )
    }
}

fun localIp(): String? = try {
    NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
        .firstOrNull { !it.isLoopbackAddress && it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
} catch (e: Exception) { null }

fun qrBitmap(text: String, size: Int = 512): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    for (x in 0 until size) for (y in 0 until size)
        bmp.setPixel(x, y, if (m.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    return bmp
}

@Composable
fun RemoteScreen(vm: MainVM) {
    val ip = remember { localIp() }
    val token = remember { (100000..999999).random().toString() }
    val url = "http://$ip:8080/?k=$token"
    val qr = remember(url) { if (ip != null) qrBitmap(url) else null }
    BackHandler { vm.screen = Screen.Setup }
    DisposableEffect(Unit) {
        val srv = RemoteServer(8080, token) { cfg -> Handler(Looper.getMainLooper()).post { vm.connect(cfg) } }
        try { srv.start() } catch (e: Exception) { }
        onDispose { srv.stop() }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("📱 Telefondan gir", style = MaterialTheme.typography.headlineMedium)
            if (qr == null) Text("Ağ bağlantısı bulunamadı. Box'u Wi-Fi/Ethernet'e bağla.")
            else {
                Text("Telefon ve TV aynı ağda olmalı. Kamerayla QR'ı okut:")
                Image(qr.asImageBitmap(), null, Modifier.size(240.dp))
                Text(url, style = MaterialTheme.typography.bodySmall)
            }
            if (vm.loading) Text("Yükleniyor…")
            vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
