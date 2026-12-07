@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iptv.player

import android.media.MediaCodecList
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.Format
import kotlin.math.roundToInt

/** Oynayan videonun gerçek özellikleri, örn. "4K 3840×2160 · 50 fps · HEVC · HDR10 · 18.2 Mbps" */
fun describeVideo(f: Format?): String {
    if (f == null) return ""
    val parts = ArrayList<String>()
    if (f.width > 0 && f.height > 0) {
        val res = "${f.width}×${f.height}"
        parts.add(if (f.width >= 3800 || f.height >= 2100) "4K $res" else res)
    }
    if (f.frameRate > 0) parts.add("${f.frameRate.roundToInt()} fps")
    val codec = when (f.sampleMimeType) {
        "video/avc" -> "H.264"
        "video/hevc" -> "HEVC"
        "video/av01" -> "AV1"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/mpeg2" -> "MPEG-2"
        "video/dolby-vision" -> "Dolby Vision"
        else -> f.sampleMimeType?.substringAfter('/')?.uppercase()
    }
    if (codec != null) parts.add(codec)
    val hdr = when (f.colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> "HDR10"
        C.COLOR_TRANSFER_HLG -> "HLG"
        else -> null
    }
    if (hdr != null) parts.add(hdr)
    if (f.bitrate > 0) parts.add("%.1f Mbps".format(f.bitrate / 1_000_000f))
    return parts.joinToString(" · ")
}

/** Cihazın DONANIM video çözücüsü hangi biçimleri taşıyor? (yazılım çözücüler 4K'da kasar, sayılmaz) */
fun deviceCaps(): List<String> {
    val infos = try { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos } catch (e: Exception) { return emptyList() }
    fun can(mime: String, w: Int, h: Int): Boolean = infos.any { info ->
        val hw = if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated
        else !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android.")
        !info.isEncoder && hw && info.supportedTypes.any { it.equals(mime, true) } &&
            try { info.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(w, h) == true } catch (e: Exception) { false }
    }
    return listOf(
        "H.264 1080p" to can("video/avc", 1920, 1080),
        "H.264 4K" to can("video/avc", 3840, 2160),
        "HEVC 4K" to can("video/hevc", 3840, 2160),
        "VP9 4K" to can("video/x-vnd.on2.vp9", 3840, 2160),
        "AV1 4K" to can("video/av01", 3840, 2160)
    ).map { (name, ok) -> (if (ok) "✔ " else "✘ ") + name }
}
