package com.iptv.player

/**
 * Yayın sürümünde kendi portal adresini yaz, örn. "https://portal.siten.com".
 * Doluysa uygulama portal moduna KİLİTLENİR: kanallar sadece portalın verdiği hesaptan gelir,
 * kullanıcı kendi playlist'ini giremez ve portal adresini değiştiremez.
 * Boşsa (geliştirme) portal adresi Aktivasyon ekranından elle girilebilir.
 */
const val PORTAL_URL = ""

/** Oynatıcıların okuduğu ortak ayarlar. */
object AppPrefs {
    @Volatile var afr = true
    @Volatile var levelLive = 1   // 0 Kapalı, 1 Normal, 2 Güçlü (canlı TV)
    @Volatile var levelVod = 0    // film/dizi: varsayılan kapalı (sinema dinamiği korunur)
}
val LEVEL_NAMES = listOf("Kapalı", "Normal", "Güçlü")

/** Güncelleme sunucusu. Boşsa portal adresi kullanılır (IPTVPortal /api/update sağlar). */
const val UPDATE_URL = ""
