# DemircanTV

Kendi kullanımım için yerel Kotlin ile yazılmış IPTV oynatıcı. Google Play'e konmaz, APK olarak yüklenir.

- **Tablet:** Samsung Galaxy Tab S11 Ultra (Android 16)
- **TV:** Philips 55PUS8057 (Android TV 11)

Tek APK iki cihazda da çalışır. 1. aşamada her yerde dokunmatik arayüz açılır; TV'ye özel kumanda arayüzü 2. aşamada gelir.

## Aşamalar

| Aşama | İçerik | Durum |
|---|---|---|
| 1 | Tablet: M3U yükleme, canlı/film/dizi ayrımı, kaynak birleştirme ve yedeğe geçiş, oynatıcı, kare hızı ipucu, otomatik güncelleme | İskelet hazır |
| 2 | TV arayüzü (kumanda), ev ağında tablet ↔ TV eşitleme, kare hızı eşleştirme | Sırada |
| 3 | EPG, Xtream, geri sarma (catch-up), TMDB bilgileri | Sonra |

## Şu an ne çalışıyor

- İlk açılış: M3U bağlantısı ya da cihazdaki dosya. Adres cihazda şifreli saklanır (Android Keystore).
- Yükleme ekranı: indirme, okuma, ayırma adımları ve sonuç sayıları.
- Canlı TV: arama, gruplar, favoriler, küçük oynatıcı, tam ekran, önceki/sonraki kanal.
- Aynı kanalın kaynakları birleşir (4K > FHD > HD > SD); biri açılmazsa sıradakine geçilir.
- Filmler ve diziler: ızgara, sezon ve bölüm listesi.
- Ayarlar: liste yenileme/değiştirme, grupların tahmin edilen türü.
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

1. Tablette *Ayarlar › Uygulamalar › Özel erişim › Bilinmeyen uygulamaları yükle* altında dosya yöneticisine izin ver.
2. APK'yı tablete at ve aç. Ya da USB hata ayıklama açıkken:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug sürümü **DemircanTV Dev** adıyla, imzalı sürümün yanına ayrı uygulama olarak kurulur.

## GitHub Actions

- `main`'e her gönderimde: testler çalışır, debug APK derlenir. APK, Actions sekmesindeki çalıştırmanın altında *DemircanTV-debug* olarak indirilir.
- `v0.1.0` gibi bir etiket atınca: imzalı APK derlenir ve **Releases**'e konur. Otomatik güncelleme buradan okuyacak.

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
