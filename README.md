# IPTV Player (Android TV)
Kotlin + Jetpack Compose + Media3 (ExoPlayer). M3U, Xtream Codes, XMLTV EPG.

## Derleme
1. Android Studio (Koala+) ile klasörü aç, Gradle sync bitsin (wrapper'ı kendisi oluşturur).
2. Build > Build APK(s) → app/build/outputs/apk/. TV box'a ADB ile: `adb connect IP && adb install app-debug.apk`

## Kumanda
- Yukarı / CH+ : sonraki kanal   - Aşağı / CH- : önceki kanal
- OK : bilgi çubuğu   - Sağ : favori ekle/çıkar   - Sol / Menü / Geri : listeye dön
- 0-9 : kanal numarası gir (1.5 sn sonra veya OK ile atlar). Numara = listedeki sıra
- Listede OK'a uzun bas : favori ekle/çıkar

## Stabilite
- Kopmada otomatik yeniden bağlanma (artan bekleme, 20 deneme)
- 15–50 sn canlı tampon, decoder fallback, VLC user-agent
- Kanal listesi önbelleklenir: açılışta anında gelir, arkadan yenilenir
- EPG akış halinde okunur, sadece listendeki kanallar ve 36 saat tutulur (düşük RAM)

## Ek özellikler
- Favoriler (★ grubu), kanal arama (sol üst), numara tuşlarıyla kanal, açılışta son kanalla devam

## Ebeveyn kilidi
- Listede "Ebeveyn kilidi" > PIN belirle > kilitlenecek grupları seç
- Kilitli gruplar liste, arama, favori ve kanal geçişinden tamamen gizlenir
- Uygulama kapanınca otomatik kilitlenir; "Kilitle ve çık" ile elle de kilitlenir
- 5 yanlış PIN denemesinde 60 sn beklenir. PIN SHA-256 hash olarak saklanır

## TV Rehberi
- Listede "TV Rehberi" (veya oynatıcıda kumandadaki GUIDE tuşu): solda kanallar, sağda 12 saatlik zaman çizelgesi
- Sağ/sol ile programlar arasında gez, OK ile kanalı aç; şu an yayındaki program vurgulanır
- Listede her kanalın altında yayındaki programın ilerleme çubuğu görünür
- Rehber, listede seçili grup/favori/arama filtresini kullanır

## Canlı önizleme
- Kanal listesinde odaklanılan kanal sağdaki panelde sessiz oynar (0.8 sn bekler, en fazla 480p)
- Sol menüdeki "Önizleme" satırıyla kapatılabilir (bağlantı sayısı sınırlı hesaplar / zayıf box için)
- Tam ekran izlerken önizleme oynatıcısı kapanır, böylece tek bağlantı kullanılır

## Tur 2 özellikleri
- **Seçenekler paneli (MENU/Ayarlar tuşu, oynatıcıda):** ses dili, altyazı, kalite (1080/720/480), uyku zamanlayıcısı (30/60/90 dk), kaynak değiştirme, favori
- **Yedek kaynak:** aynı gruptaki aynı adlı kanallar (HD/FHD/SD kopyaları) tek kanalda birleşir; en kaliteli ana kaynak olur. Kanal 3 denemede açılmazsa otomatik yedeğe geçer
- **Ad sadeleştirme:** "TR: Show TV HD [RAW]" -> "Show TV" (liste ve aramada)
- **Telefondan kurulum:** Ayarlar > "Telefondan gir (QR)". Telefon aynı Wi-Fi'de QR'ı okutur, formu doldurur
- **Son izlenenler:** 10 sn izlenen kanallar, son 20 (sol menüde grup)
- **Hata nedeni:** yetki/bağlantı limiti/ulaşılamıyor/decoder hatası ekranda Türkçe yazar
- **Ayarlar PIN'li:** ebeveyn kilidi açıksa Ayarlar'a girmek için PIN gerekir
- **Geri sarma/duraklatma:** kumandadaki oynat/duraklat ve ±30 sn tuşları (HLS'te sunucunun sağladığı pencere kadar)

## Cihaz kimliği (MAC + Key) ve portal
- Uygulama MAC biçiminde kalıcı bir cihaz kimliği ve 8 karakterlik Key gösterir (sol menü: Cihaz kimliği)
- Gerçek donanım MAC adresi Android 10+ ile uygulamalara kapalıdır; bu yüzden cihaza özgü, yeniden kurulumda değişmeyen MAC biçimli kimlik üretilir
- Config.kt içindeki PORTAL_URL doluysa uygulama portal moduna kilitlenir (kendi playlist girişi yok); IPTVPortal sunucusu ayrı pakettir
- Aktif/süre/engel durumu 10 sn (aktivasyon ekranı) ve 30 dk (kullanım sırasında) aralıkla doğrulanır, sunucuya ulaşılamazsa 3 gün ek süre

## Film & Dizi (VOD)
- Sol menü: **🎬 Film & Dizi**. Sekmeler: Filmler, Diziler, Devam et; solda kategoriler, sağda afiş ızgarası, arama kutusu
- **Xtream:** film/dizi listesi panelden (get_vod_streams, get_series) gelir; film özeti ve dizi bölümleri açılınca çekilir
- **M3U:** `/movie/`, `/series/` yolu veya .mp4/.mkv/.avi vb. uzantılı girdiler film/dizi sayılır; "Show S01E02" ve "1. Sezon 2. Bölüm" adları dizilere toplanır. Uzantısız/HLS (.m3u8) filmler canlı sayılır
- Kaldığı yerden devam (her 10 sn kaydedilir), izlendi işareti, sonraki bölüme otomatik geçiş
- Oynatıcı: ◀▶ ±10 sn, ▲▼ ±1 dk, OK duraklat, MENU: ses / altyazı / hız / baştan / sonraki bölüm
- Ebeveyn kilidi film/dizi kategorilerini de kapsar

## 4K ve yayın bilgisi
- Kalite listesinde 2160p seçeneği (Otomatik'te zaten sınır yok)
- Bilgi çubuğu ve MENU panelinde yayının gerçek bilgisi: çözünürlük (4K etiketi), fps, codec (H.264/HEVC/AV1/VP9), HDR10/HLG, bit hızı
- "Cihaz kimliği" ekranında cihazın DONANIM çözücü yeteneği (H.264, HEVC, VP9, AV1 4K) görünür
- "Kare hızı eşleştir" (MENU): Açık = ekran hızını sorunsuz (karartmasız) uyarlar. Karartmalı gerçek 24/25/50 Hz geçişi için box'ın kendi Ekran ayarında "Otomatik kare hızı" açık olmalı

## Ses seviyesi eşitleme
- MENU > **🔉 Ses eşitleme** (Kapalı / Normal / Güçlü): kanallar arası ses farkını otomatik giderir (AGC). Canlı TV'de varsayılan Normal
- Kanal değişince yeni yayın ilk blokta ölçülüp hedefe çekilir, ilk ~2 sn hızlı (0.15 sn) uyarlanır; sessiz bölümlerde ses şişirilmez, tepeler yumuşak sınırlanır
- Kanal başına seviye hatırlanır (cihazda saklanır): daha önce izlenen kanala geçince ses baştan doğru gelir
- Film/dizi oynatıcıda aynı ayar "Gece modu" adıyla bulunur (varsayılan Kapalı: sinema dinamiği korunur)
- Kumandanın/TV'nin ses seviyesine uygulama dokunmaz. AC3/EAC3 passthrough (ham ses AV alıcıya) açıkken eşitleme çalışmaz

## Yayına hazırlık
**Ad / ikon:** Uygulama adı `res/values/strings.xml` içindeki `app_name`. İkon: `res/mipmap-*` ve `drawable/ic_launcher_foreground.xml`, TV banner: `res/drawable-xhdpi/banner.png` (640x360, adı görselin içinde yazılı; adı değiştirirsen banner'ı da yenile).
Paket adını (`applicationId`) değiştirirsen cihaz kimliği (MAC/Key) değişir ve eski kurulumlara güncelleme olarak kurulmaz; karar vereceksen YAYINDAN ÖNCE ver.

**1) İmza anahtarı (bir kez):**

    keytool -genkeypair -v -keystore iptv-release.jks -alias iptv -keyalg RSA -keysize 2048 -validity 10000

`keystore.properties.example` dosyasını `keystore.properties` olarak kopyala, şifreleri yaz. .jks dosyasını ve şifreleri YEDEKLE: kaybedersen mevcut kullanıcılara bir daha güncelleme gönderemezsin.

**2) Sürüm artır:** `app/build.gradle.kts` içinde `versionCode` (her yayında +1) ve `versionName`.

**3) İmzalı APK:** Android Studio > Build > Generate Signed App Bundle / APK > APK > release, ya da terminalde `./gradlew assembleRelease`. Çıktı: `app/build/outputs/apk/release/app-release.apk`. (`keystore.properties` yoksa debug anahtarıyla imzalanır, yayın için kullanma.)
R8 küçültme varsayılan kapalı. APK'yı bir cihazda iyice denedikten sonra `-Pminify=true` ile deneyebilirsin.

**4) Dağıtım:** Portal paneli > Sürümler'e APK'yı yükle (versionCode + ad + not). Cihazlar açılışta kontrol eder, "⬆ Yeni sürüm" çıkar. "Zorunlu" işaretlersen eski sürüm çalışmaz.
`Config.kt` içinde `PORTAL_URL` (veya sadece güncelleme için `UPDATE_URL`) dolu olmalı.

**Güncelleme güvenliği:** Android, güncelleme APK'sının imzasını kurulu uygulamayla karşılaştırır; aynı .jks ile imzalanmamış APK kurulmaz. Ayrıca sha256 doğrulanır. İlk kurulumda kullanıcıdan "bilinmeyen kaynaklardan yükleme" izni istenir.

## Bilgisayarda Android Studio olmadan APK (GitHub Actions)
1. github.com'da ücretsiz hesap aç, **Private** yeni bir repo oluştur (ör. iptv-player).
2. Bu klasörün içindekileri (zip'i açıp) repoya yükle: "Add file > Upload files". `.github` klasörü de dahil olmalı.
3. Repo > **Actions** sekmesi > "APK derle" > **Run workflow**. 5-10 dakika sürer.
4. Bitince çalıştırmanın sayfasında alttaki **Artifacts** bölümünden `IPTVPlayer-debug-apk` zip'ini indir, içindeki `app-debug.apk`'yı box'a kur.
5. Kırmızı hata olursa log'daki "error:" satırlarını bana yapıştır, düzeltip yeni zip veririm.
**İmzalı yayın APK'sı için:** repo > Settings > Secrets and variables > Actions'a şunları ekle: `KEYSTORE_B64` (anahtar dosyasının base64'ü: `base64 -w0 iptv-release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Sonraki çalıştırma `IPTVPlayer-release-apk` de üretir.
