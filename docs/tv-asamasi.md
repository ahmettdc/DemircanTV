# 2. aşama: TV

Bu not, TV aşamasına yeni bir oturumda başlamak için yazıldı. Tablet aşaması 0.1.31 ile kapandı.

## Cihaz

- **Model:** Philips 55PUS8057/62, Android TV 11 (API 30), 4K panel, 16 GB depolama, Dolby Vision/Atmos.
- **Ekran:** Uygulama 1920×1080 ve ~2 yoğunlukta çalışır, yani yaklaşık **960×540 dp**. Tablet ekranları bu boyuta 0.1.31'de uyarlandı ve `LaunchTest.onTheTvTheListStaysBesideThePicture` testiyle denetleniyor.
- **Güncelleme:** Android 11'de kendi kendine güncellemede her seferinde bir onay gerekir.

## Kumanda (Philips 2021–22)

Tuşlar: güç, Ambilight, YouTube, Rakuten TV, Prime Video, Netflix, SOURCES, Arama, INFO, yön tuşları ve OK, TV GUIDE, Home, Geri, ◀◀ ▶ ‖ ▶▶ ■, MENU, renk tuşları (kırmızı, yeşil, sarı, mavi), EXIT, CH ±, ses ± ve sessiz, 0–9, SUBTITLE, TEXT. **"Son kanal" tuşu yok.**

| Tuşlar | Beklenen KeyEvent | Not |
|---|---|---|
| Yön tuşları, OK | DPAD_* 19–22, DPAD_CENTER 23 | OK bazen ENTER 66 gelir |
| Geri, CH ± | BACK 4, CHANNEL_UP/DOWN 166/167 | |
| Rakamlar | 7–16 | |
| Renk tuşları | PROG_RED/GREEN/YELLOW/BLUE 183–186 | |
| Medya tuşları | MEDIA_PLAY 126, MEDIA_PAUSE 127, STOP 86, FF 90, REW 89 | Başka kumandalar için PLAY_PAUSE 85 de işlenir |
| **Cihazda denenecek** | INFO 165, GUIDE 172, MENU 82, CAPTIONS 175, TV_TELETEXT 233, SEARCH 84 | EXIT'in Android karşılığı yok |
| Sistemin tuşları | Home, ses ± ve sessiz, güç, SOURCES, uygulama tuşları | Uygulama bunları tüketmemeli |

**Tuş testi sonucu (0.1.35, Philips 55PUS8057):**
- Gelenler: yön tuşları 19–22, OK 23, REW 89, PLAY 126, FF 90, STOP 86, PAUSE 127, CH± 166/167, 0–9 (7–16), renk tuşları 183–186, SUBTITLE (CAPTIONS) 175, TEXT 233. scanCode'lar dolu (örn. renk tuşları 398–401), rakamlarda 0.
- **Gelmeyenler: INFO, TV GUIDE, MENU, Arama.** Bunları TV kendisi kullanıyor. Aşağıdaki eşlemede INFO'nun işi KIRMIZI'ya, TV GUIDE'ın işi başka bir tuşa (MAVİ ya da TEXT, 1. adımda karar) geçer.
- **Görüntü modu tek: 3840×2160 60 Hz.** `supportedModes` başka mod bildirmiyor; 2. adımdaki `preferredDisplayModeId` ile kare hızı eşleştirme bu cihazda çalışmayabilir. O adımdan önce `Surface.setFrameRate` ve TV'nin kendi ayarları (ör. "doğal hareket", otomatik kare hızı) araştırılacak.
- Dosya seçici var (`com.mobisystems.fileman` ve sistemin seçicisi). TV doğru algılanıyor.

Önerilen tuş eşlemesi. Eşleme tek bir tabloda (`RemoteKeys.kt`) tutulacak, tuş testinden sonra kesinleşecek:

- **Listeler:**
  - OK açar. Uzun OK, KIRMIZI ya da INFO seçenekleri açar.
  - YEŞİL favoriye ekler, SARI önceki kanala döner.
  - CH ± sayfa atlar, rakamla kanal numarasına gidilir, TV GUIDE rehberi açar.
- **Canlı yayın:**
  - OK bilgi bandını, ikinci OK kanal listesini açar.
  - ▲▼ ve CH ± kanal değiştirir. ◀ kanal çekmecesini, ▶ hızlı menüyü açar.
  - Rakamla kanal numarası girilir (1,5 sn bekler). **0 ya da SARI önceki kanala döner.**
  - KIRMIZI kaynakları açar, YEŞİL favoriye ekler, MAVİ görüntüyü sığdırır/doldurur. SUBTITLE ses ve altyazı penceresini açar.
  - Geri önce bandı kapatır, sonra listeye döner.
- **Film, dizi ve arşiv:**
  - OK oynatır/duraklatır. ◀▶ ±10 sn sarar (basılı tutunca hızlanır), FF/REW ±60 sn sarar.
  - ■ kaldığı yeri kaydedip çıkar. CH ± önceki/sonraki bölüme geçer.
- **Rehber:**
  - Yön tuşları programlar arasında gezer, OK program penceresini açar.
  - CH ± sayfa atlar, FF/REW ±2 saat kaydırır.
  - KIRMIZI hatırlatma kurar, YEŞİL arşivden izletir.

## Sıra

Her madde bir sürüm.

0. **Deneme sürümü** (yapıldı, tuş testi sonucu yukarıda)
   - Ayarlar › Hakkında › **Tuş testi**: son 6 basış (ad, keyCode, scanCode, tekrar), basılan tuşların listesi, görüntü modları (✓ kullanılan), dosya seçici, TV algılandı mı. Tuşların hepsini tutar (sistemin ses/Home/güç tuşları hariç); Geri'ye 2 sn içinde ikinci basış çıkar. Sayfa TV'de kaydırılamadığı için tam sayfa açılır, küçük oynatıcı gizlenir.
   - TV algılama `isTelevision()` (`ui/RemoteKeys.kt`). "TV arayüzünü zorla" yalnız tablette, Tuş testi sayfasında görünür (`force_tv_ui`). Şimdilik tek etkisi: tam ekranda hareket tanıtımı çıkmaz. Resim içinde resim yalnız gerçek TV'de kapalı.
   - Tuşlar `MainActivity.dispatchKeyEvent` → `RemoteKeyDispatch` ile dinleyen ekrana gider (odak gerekmez). Alınan basışın bırakılışı da alınır, böylece Geri iki iş yapmaz.
   - Oynatıcı (`RemoteKeys.player`): kontroller kapalıyken OK kontrolleri açar, canlıda CH ± ve ▲▼ kanal değiştirir (▲ = CH+), filmde ◀▶ ±10 sn sarar (8 tekrardan sonra ±30 sn). Kontroller açıkken yön tuşları düğmeler arasında gezer ve OK odaktaki düğmeye basar; odak oynat/duraklat'ta başlar (0.1.36'da düzeltildi: önceden ▶ düğmelere gitmek yerine sarıyordu). CH ± ve FF/REW (±60 sn) her zaman çalışır. PLAY/PAUSE/PLAY_PAUSE her yerde; STOP filmde kaldığı yeri saklayıp çıkar, canlıda duraklatır. Geri önce kontrolleri kapatır. Kanal çekmecesi, tanıtım ve hata kartı açıkken yön tuşları, OK ve Geri onlara kalır; kilitte hiçbir tuş çalışmaz.
   - **Arayüz ölçeği** (Ayarlar › Görünüm): %100/90/85/80/70, `LocalDensity` ile bütün arayüze uygulanır. Seçilmemişse TV'de %85, tablette %100.
   - TV'de arama kutusu (`SearchField`) oklarla geçilir; klavye yalnız OK ile açılır, odak kutudan çıkınca kapanır (`LocalTvUi`). Klavyenin ✓'si yazmayı bitirir; yazmıyorken ▶ X'e (temizle) gider.
   - **Odak çerçevesi** (`FocusRing`): TV'de varsayılan göstergeyi kullanan her tıklanabilir öğe odaktayken açık zemin ve beyaz çerçeve alır. Material düğmeleri (Button, IconButton) kendi göstergelerini kullanır; 1. adımda tv-material ile gözden geçirilecek.
   - TV'de küçük oynatıcı yok: canlı yayının görüntüsünden çıkınca (başka sekme, dizi, giriş ekranı) yayın durur. İlk liste yüklenince "İzlemeye başla" giriş ekranını açar.
   - **Telefonla Xtream girişi (QR):** TV'de (ya da zorlanmış TV arayüzünde) Xtream formunun başında QR çıkar. Telefon, TV'nin ev ağında açtığı tek kullanımlık sayfaya gider (`core/phone/PhoneForm.kt`; adreste rastgele 128 bit anahtar, başka yol 404, form kapanınca durur). Gelen bilgiler yalnız forma yazılır, "Kaydet ve yükle"ye TV'den basılır. Trafik ev ağında şifresiz http'dir; 3. adımdaki eşleştirme şifreli olacak.
1. **TV iskeleti** (ilk sürüm yapıldı: 0.1.41)
   - Yapılan: `ui/tv/TvHome.kt` (tv-material 1.1.0 NavigationDrawer, odak gelince açılır; kenarlarda 48/27 dp) ve `ui/tv/TvLiveScreen.kt` (gruplar · kanallar · önizleme; `focusRestorer`, tv `ListItem` odakta açık zemin). OK oynatır, oynayanda OK tam ekran; Yeşil favori, Kırmızı (ya da uzun OK) seçenekler. Tam ekranda ekran kilidi TV'de gizli. `HomeScreen` TV'de `TvHome`'a geçer; diyaloglar (PIN dahil) `TabletContent`'te çizilmeye devam eder.
   - Filmler ve Diziler (`ui/tv/TvVodScreens.kt`): gruplar solda, afiş ızgarası sağda (tv `Card`, odakta %8 büyür), başta "İzlemeye devam et" satırı. OK açar (film oynar, dizi sayfası açılır), Yeşil favori, Kırmızı ya da uzun OK seçenekler (izlendi, favori; devam satırında "kaldır").
   - Dizi sayfası (`ui/tv/TvSeriesPage.kt`): solda afiş, "S1 B3 devam et/izle" (ilk izlenmemiş bölüm; odak burada başlar) ve favori; sağda sezon düğmeleri, sezonu izlendi işaretleme ve bölüm listesi. OK oynatır, Kırmızı ya da uzun OK: izlendi / buraya kadar hepsi.
   - Ayarlar (`ui/tv/TvSettings.kt`): bölümler solda (tv `ListItem`), odaktaki bölüm sağda hemen açılır (OK gerekmez). Bölüm içerikleri tabletinkiyle aynı (`Section`), anahtar ve düğmeler odak çerçevesiyle gezilir. Eşitleme 3. adımla gelecek.
   - Rehber (`ui/tv/TvGuideScreen.kt`): tabletteki zaman ızgarası yerine gruplar · kanallar · odaktaki kanalın güne göre yayın akışı (açılışta "şimdi"ye kaydırılır). OK programda program penceresini (hatırlatma, arşivden izle), kanalda tam ekranı açar. Plan 6. adımdaki saat şeridi ve FF/REW ±2 saat bu düzende gerekmedi.
   - Uzun OK (`ui/tv/TvKeys.kt`, `OkPress`): seçenekler penceresi OK bırakılınca açılır; önceden basılıyken açılıyor, bırakma pencereyi kapatıyordu.
   - Bilinen: tv-material satırları dokunmaya cevap vermez; "TV arayüzünü zorla" ile tablette yalnız klavye/kumanda ile denenir. Bütün sekmeler TV görünümünde (TV çekmecesinin yanında).
   - Kalan (eski plan maddeleri):
   - `androidx.tv:tv-material` (güncel sürümüne bakılacak): odakta büyüyen Surface/Card/Button ve NavigationDrawer.
   - Listeler düz Compose LazyColumn/LazyRow ile, `focusRestorer()` ve `focusGroup()` kullanılarak.
   - Kenarlarda 48/27 dp güvenli boşluk.
   - Bu sürümde canlı kanal listesi ve tam ekran oynatıcı.
2. **Kare hızı eşleştirme** (yapıldı: 0.1.47; bu TV'de etkisi yok, aşağıya bak)
   - Yapılan: `core/display/FrameRateMatch.kt` (saf, testli): aynı çözünürlükte, yenileme hızı kare hızının tam katı olan mod; 47 Hz ve üstünün en düşüğü, yoksa en yükseği (25 → 50, 23.976 → 24, 30 → 60). Tam ekran oynatıcı `preferredDisplayModeId` ile geçer, çıkarken 0'a döner; geçiş yapılırken Media3'ün ipucu kapalı. Ayar üç seçenekli: Her zaman / Film ve dizide / Kapalı (eski açık/kapalı değeri taşındı). ⋮ › Teknik bilgi'de "Ekran: 60 Hz · 25 fps: ekran başka mod sunmuyor" gibi durum satırı.
   - **Philips 55PUS8057'de geçiş olmaz:** TV uygulamalara yalnız 3840×2160 60 Hz bildiriyor (tuş testi). Forumlarda Philips Android TV'lerde Kodi'nin de yalnız 60 Hz gördüğü anlatılıyor. 25/50 fps takılması için TV'nin kendi hareket (motion) ayarları denenebilir. TV ileride başka mod bildirirse kod değişmeden çalışır.
   - Yapılmayan (gerek kalmadı ya da bu TV'de denenemez): ilk ~30 karenin zaman damgasından hız hesabı, HLS FRAME-RATE okuma, DisplayListener ile geçişin beklenmesi.
   - Eski plan:
   - Format.frameRate okunur; yoksa HLS FRAME-RATE; o da yoksa ilk ~30 karenin zaman damgalarından hesaplanır.
   - Eşleme: 25/50 → 50 Hz, 24 → 24 Hz, 30/60 → 60 Hz. Aynı çözünürlükteki mod `preferredDisplayModeId` ile seçilir; çıkarken 0'a dönülür.
   - Ekran geçişi DisplayListener ile beklenir; bu sırada Media3'ün kendi kare hızı ipucu kapatılır.
   - Mod seçimi core'da saf, testli bir fonksiyon olacak.
   - Ayar açık/kapalı yerine üç seçenekli olacak: Her zaman / Yalnız film ve dizi / Kapalı. Eski değer yeni ayara taşınacak.
3. **Eşleştirme ve "Tabletten listeyi gönder"** (ilk sürüm yapıldı: 0.1.48)
   - Yapılan: `core/pair/Pairing.kt` (saf, testli) ve `app/data/ListTransfer.kt`. TV: Ayarlar › Listeler › Tabletten al (ve TV'nin ilk formunda turuncu düğme) dinler, NSD ile `_demircantv._tcp` duyurur, elle yazmak için IP:port gösterir. Tablet: Ayarlar › Listeler › TV'ye gönder, TV'leri bulur ya da adresi alır.
   - **Protokol değişti:** plandaki "ECDH + koda bağlı HKDF + HMAC" aktif araya girene karşı zayıftı (araya giren, yakaladığı tek bir doğrulama değerinden 6 haneli kodu bilgisayarda çözebilirdi). Yerine taahhütlü kısa doğrulama kodu (ZRTP / Bluetooth sayısal karşılaştırma gibi): tablet önce P-256 anahtarının özetini gönderir, TV anahtarını, tablet sonra anahtarını açar; iki taraf ECDH sırrı ve bütün konuşmadan aynı 6 haneyi türetir. TV gösterir, kullanıcı tablete yazar; tablet yanlışta hiçbir şey göndermez (3 deneme). Sonra tablet kanıtlar, TV kanıtlar, listeler tek AES-GCM çerçevede gider. TV 3 yanlış kanıtta kilitlenir.
   - Giden: dosya olmayan listeler (ad, adres ya da Xtream hesabı, rehber adresi) ve kullanılan liste. TV yeni olanları ekler (aynı adres varsa atlar), kendi kullandığını korur; hiç listesi yoksa gelen kullanılanı açar.
   - Yapılmayan: eşleştirme anahtarının saklanması (SecretBox) ve sürekli eşitleme; 7. adımda. Tabletten TV'ye QR (kamera) yok; kod elle yazılır.
   - Eski plan:
   - NsdManager `_demircantv._tcp`; TV 6 haneli bir kod gösterir.
   - ECDH P-256 ile anahtar anlaşması, koda bağlı HKDF ve HMAC; 3 yanlış denemede kilit.
   - Anahtar SecretBox'ta saklanır, trafik AES-GCM ile şifrelenir. IP adresi elle de girilebilir.
4. **Oynatıcı katmanı:** bilgi bandı, kanal çekmecesi, renk tuşları, numarayla kanal, kaynak/ses/altyazı/uyku, rakamla PIN.
5. **Film, dizi ve "devam et":** uzun basma yerine INFO ya da KIRMIZI ile menü.
6. **TV rehberi:** saat şeridi odaklanan programa kayar. Uygulama içi hatırlatma bandı zaten var (ReminderBanner).
7. **Sürekli eşitleme**
   - Son yazan kazanır, silinenler iz bırakır (HLC saati).
   - Eşitlenenler: favoriler (sıralı), kendi kategoriler, gizli gruplar, kaynak tercihleri, izleme ilerlemesi.
8. **Son rötuşlar:** Ayarlar ve güncelleme akışı; resim içinde resim TV'de kapalı.

## Başlamadan önce bilinenler

- `MainViewModel` büyük ve tablet gezinmesiyle iç içe: `Screen`/`HomeTab`, diyalog bayrakları, `fillVideo`, `zapOrder`. TV arayüzü eklenmeden önce ortak parçalar `ui/common`'a alınmalı ve gezinme arayüze ait olmalı.
  - Bir TV ekranı `pinRequest` diyaloğunu çizmezse kilitli kanal hiç açılmaz.
- Ortak mantık yanlış pakette duruyor (`ui.tablet`): `liveChips`, `inLiveGroup`, `rememberRecent`, `filterItems`, `VideoSurface`, `SubtitleLook`.
- **Eşitleme için veri eksikleri:** favoriler sırasız bir küme; kategoriler, gizli gruplar ve kaynak sırasında zaman damgası yok.

## 0.1.31'den ertelenenler

- `LaunchTest` yalıtımı: ayar deposu testler arasında taşınıyor ve sonuç test sırasına bağlı kalıyor.
- Xtream dizi ve bölüm kimlikleri listeye özgü değil (`sr:x:<id>`). İki Xtream listesi olursa izleme kayıtları karışır.
- Android 12 öncesi alarm dalı için sdk-30 `ReminderTest`.
- Rehber kullanıcıda hâlâ boş. Listenin url-tvg adresi, kanallardan farklı ve tabletten ulaşılamayan bir sunucuda. Ayarlar › Rehber ekranındaki kaynak nedenleri henüz görülmedi.

## Çalışma düzeni

- **Derleme:** `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`. CI aynısını çalıştırır; lint'te NewApi ve InlinedApi hata sayılır.
- **Sürüm:** `main`'e her gönderim imzalı APK'yı `son-surum` sürümüne koyar. versionCode = run_number + 1000.
- **Belge değişikliği:** Yalnız belge değişen gönderimlerde commit mesajına `[skip ci]` eklenir, böylece gereksiz sürüm çıkmaz.
- **Gizlilik:** Depo herkese açık. Gerçek sağlayıcı adresi ya da giriş bilgisi hiçbir dosyaya yazılmaz; testler yalnız `.invalid` adresleri kullanır.
