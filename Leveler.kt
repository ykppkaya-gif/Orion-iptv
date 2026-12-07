@file:OptIn(UnstableApi::class)

package com.iptv.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tanh

/** Kanal başına öğrenilen ses seviyesi (kanal URL'si -> yumuşatılmış RMS). Tekrar girince anında doğru seviye. */
object LevelMemory { val map = ConcurrentHashMap<String, Float>() }

/**
 * Otomatik ses seviyesi eşitleyici (AGC). Kanallar arası ses farkını giderir, kumandadaki sese dokunmaz:
 * hangi kanalda olursan ol, aynı kumanda ayarında aynı yükseklikte duyarsın.
 *
 * - Yeni kanalda ilk blokta seviyeyi hemen oturtur, ilk ~2 sn hızlı (0.15 sn), sonra yavaş uyarlar.
 * - Daha önce izlenen kanalın seviyesini hatırlar (LevelMemory): geçişte ayar baştan doğru olur.
 * - Sadece çözülmüş PCM 16-bit sesi işler; AC3/EAC3 passthrough etkilenmez.
 */
class LoudnessLeveler(private val live: Boolean) : BaseAudioProcessor() {
    /** Oynatıcı, kanalı açmadan önce bunu kanal URL'sine ayarlar. */
    @Volatile var key: String? = null
    private var activeKey: String? = null
    private var sampleRate = 48_000
    private var channels = 2
    private var level = -1f     // yumuşatılmış giriş seviyesi (RMS 0..1); -1 = ölçülmedi
    private var gain = 1f       // -1 = seviyeden hesaplanacak
    private var settle = 2f     // saniye: kalan hızlı oturma süresi
    private var sinceSave = 0f

    private fun startChannel(k: String?) {
        activeKey = k; sinceSave = 0f
        val m = if (k != null) LevelMemory.map[k] else null
        if (m != null) { level = m; gain = -1f; settle = 0.5f }
        else { level = -1f; gain = 1f; settle = 2f }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET // devre dışı
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun onFlush() { startChannel(key) }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size).order(ByteOrder.nativeOrder())
        val mode = if (live) AppPrefs.levelLive else AppPrefs.levelVod
        val src = inputBuffer.asReadOnlyBuffer().order(ByteOrder.nativeOrder()).asShortBuffer()
        val n = src.remaining()
        if (mode == 0 || n == 0) { out.put(inputBuffer); out.flip(); return }
        if (key != activeKey) startChannel(key)   // flush gelmese de kanal değişimini yakala

        var sum = 0.0
        for (i in 0 until n) { val s = src.get(i).toInt(); sum += (s * s).toDouble() }
        val rms = (sqrt(sum / n) / 32768.0).toFloat()
        val dt = (n / channels.coerceAtLeast(1)).toFloat() / sampleRate

        // 1 = Normal, 2 = Güçlü
        val target = if (mode == 1) 0.10f else 0.09f
        val maxGain = if (mode == 1) 4f else 6f
        val minGain = if (mode == 1) 0.35f else 0.25f
        val release = if (mode == 1) 3f else 1.5f

        if (rms > 0.003f) { // sessizlikte seviye güncelleme: gürültü şişmesin
            if (level < 0f) {
                level = rms
                gain = (target / level).coerceIn(minGain, maxGain) // ilk blokta hemen oturt
            } else {
                val tau = if (settle > 0f) 0.15f else if (rms > level) 0.4f else release
                level += (rms - level) * (1f - exp(-dt / tau))
            }
        }
        if (gain < 0f) gain = if (level > 0f) (target / level).coerceIn(minGain, maxGain) else 1f // hafızadan geldi
        val desired = if (level > 0f) (target / level).coerceIn(minGain, maxGain) else 1f
        val g0 = gain
        gain += (desired - gain) * (1f - exp(-dt / (if (settle > 0f) 0.1f else 0.3f)))
        val g1 = gain

        if (settle > 0f) settle -= dt
        val k = activeKey
        if (k != null && settle <= 0f && level > 0f) { // oturduktan sonra 2 sn'de bir hafızaya yaz
            sinceSave += dt
            if (sinceSave >= 2f) {
                sinceSave = 0f
                val old = LevelMemory.map[k]
                LevelMemory.map[k] = if (old == null) level else old * 0.6f + level * 0.4f
            }
        }

        for (i in 0 until n) {
            val g = g0 + (g1 - g0) * (i.toFloat() / n)
            var v = src.get(i) * g
            val a = abs(v)
            if (a > 28_000f) v = sign(v) * (28_000f + 4_767f * tanh((a - 28_000f) / 4_767f)) // yumuşak sınırlayıcı
            out.putShort(v.roundToInt().coerceIn(-32768, 32767).toShort())
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}
