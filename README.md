# DemircanTV

Kendi kullanımım için yerel Kotlin ile yazılmış IPTV oynatıcı. Google Play'e konmaz, APK olarak yüklenir.

- **Tablet:** Samsung Galaxy Tab S11 Ultra (Android 16)
- **TV:** Philips 55PUS8057 (Android TV 11)

Tek APK iki cihazda da çalışır. 1. aşamada her yerde dokunmatik arayüz açılır; TV'ye özel kumanda arayüzü 2. aşamada gelir.

## Aşamalar

| Aşama | İçerik | Durum |
|---|---|---|
| 1 | Tablet: M3U yükleme, canlı/film/dizi ayrımı, kaynak birleştirme ve yedeğe geçiş, oynatıcı, kare hızı ipucu, otomatik güncelleme | Bitti (0.1.31) |
| 2 | TV arayüzü (kumanda), ev ağında tablet ↔ TV eşitleme, kare hızı eşleştirme; plan: [docs/tv-asamasi.md](docs/tv-asamasi.md) | Sürüyor (0. adım) |
| 3 | EPG, Xtream, geri sarma (catch-up), TMDB bilgileri | Sonra |

## Şu an ne çalışıyor

- İlk açılış: M3U bağlantısı ya da cihazdaki dosya. Adres cihazda şifreli saklanır (Android Keystore).
- Yükleme ekranı: indirme, okuma, ayırma adımları ve sonuç sayıları.
- Canlı TV: arama, gruplar, favoriler, küçük oynatıcı, tam ekran, önceki/sonraki kanal.
- Aynı kanalın kaynakları birleşir (4K > FHD > HD > SD); biri açılmazsa sıradakine geçilir.
- Filmler ve diziler: ızgara, sezon ve bölüm listesi.
- Favoriler: kanal, film ve dizinin favorileri ayrı; her sekmenin kendi "Favoriler" çipi yalnızca kendi türünü gösterir. Film ve dizide afişteki yıldız ya da afişe basılı tutma, dizide ayrıca dizi sayfasındaki düğme.
- Ayarlar: liste yenileme/değiştirme, grupların tahmin edilen türü.
- TV deneme: Ayarlar › Hakkında › Tuş testi; tam ekran oynatıcıda kumandanın temel tuşları (OK, CH ±, yön tuşları, oynat/duraklat/durdur, Geri).
- Her açılışta listeyi arka planda yeniler; açılmazsa son kayıtlı liste kullanılır.

## Derleme

Gerekenler: JDK 17 veya üstü, Android SDK. Android Studio ile açmak yeterli.

```bash
./gradlew :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

Testler (çekirdek mantık + uygulamanın açılış testi):

```bash
./gradlew :core:test :app:testDebugUnitTest
```

Açılış testi uygulamayı emülatör olmadan bilgisayarda çalıştırır, her ekranın görüntüsünü `app/build/screenshots/` altına kaydeder.

## Tablete yükleme

En son sürüm her zaman bu bağlantıda (doğrudan .apk, giriş gerekmez):

**https://github.com/ahmettdc/DemircanTV/releases/download/son-surum/DemircanTV.apk**

1. Samsung'da *Ayarlar › Güvenlik ve gizlilik › Otomatik Engelleyici* kapalı olmalı.
2. Bağlantıyı tablette aç, inen dosyaya dokun. Tarayıcı izin isterse *Bilinmeyen uygulamaları yükle* iznini ver.

Bilgisayardan USB hata ayıklama açıkken:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug sürümü **DemircanTV Dev** adıyla, imzalı sürümün yanına ayrı uygulama olarak kurulur.

## GitHub Actions

- `main`'e her gönderimde: testler çalışır, APK derlenir ve yukarıdaki sabit bağlantıya (**son-surum**) konur. Sürüm numarası her derlemede artar (0.1.1, 0.1.2…).
  - İmza anahtarı eklendiyse imzalı APK konur: yeni sürüm eskisinin üzerine kurulur, ayarlar korunur.
  - Anahtar yoksa deneme APK'sı (DemircanTV Dev) konur: GitHub her derlemede yeni bir deneme anahtarı ürettiği için her sürümde önce eskisini silmek gerekir.
- `v1.0.0` gibi bir etiket atınca: imzalı APK kendi sürüm sayfasına konur. Otomatik güncelleme buradan okuyacak.

### İmza anahtarı (bir kez)

İmzalı sürüm için bir anahtar gerekir. **Bu dosyayı asla repoya koyma** (`.gitignore` zaten engelliyor) ve yedeğini sakla: kaybolursa uygulama güncellenemez, silip yeniden kurmak gerekir.

```bash
keytool -genkeypair -v -keystore demircantv.jks -alias demircantv -keyalg RSA -keysize 4096 -validity 10000
```

Dosyayı metne çevir (Linux/macOS):

```bash
base64 -w0 demircantv.jks > demircantv.jks.txt
```

Windows PowerShell'de:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("demircantv.jks")) | Out-File demircantv.jks.txt
```

GitHub'da *Settings › Secrets and variables › Actions* altına dört gizli değer ekle:

| Ad | Değer |
|---|---|
| `KEYSTORE_BASE64` | `demircantv.jks.txt` dosyasının içeriği |
| `KEYSTORE_PASSWORD` | anahtar deposu şifresi |
| `KEY_ALIAS` | `demircantv` |
| `KEY_PASSWORD` | anahtar şifresi |

Sonra `demircantv.jks.txt` dosyasını sil.

Debug ve imzalı sürüm farklı anahtarla imzalanır: biri diğerinin üstüne güncelleme olarak kurulamaz.

## Yapı

```
core/   Saf Kotlin, Android'siz: M3U okuma, canlı/film/dizi ayrımı, kaynak birleştirme, kütüphane, adres gizleme. Testleri burada.
app/    Android uygulaması: veri (DataStore, Keystore, indirme), oynatıcı (Media3), tablet arayüzü (Compose).
```

## Gizlilik

- Liste adresi ve hesap bilgileri repoda hiç yer almaz; cihazda şifreli durur.
- Hata mesajlarında ve kayıtlarda adresteki kullanıcı adı, şifre ve token gizlenir.
- Uygulama yedeklenmez; adres cihazdan çıkmaz.
