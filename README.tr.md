# ak7604dsp (`topway-ak7604-dsp`)

> 🌐 **Dil:** [English](README.md) | **Türkçe**

**ak7604dsp**, **AKM AK7604** DSP çipine sahip **Topway TS18** multimedya üniteleri için geliştirilmiş, **root gerektirmeyen**, koyu temalı özel DSP kontrol ve gerçek zamanlı Dinamik Loudness / Yüksek Ses Koruması uygulamasıdır.

Android framework içindeki `android.tw.john.TWUtil` sınıfına Java reflection ile bağlanarak doğrudan MCU ile haberleşir — **root, Magisk veya `android.uid.system` (`sharedUserId`) gerektirmez**.

---

## Doğrulanmış Donanım ve Uyumluluk

| Bileşen | Doğrulanmış Değer |
| :--- | :--- |
| **Platform** | Topway TS18 (`android.tw.john.TWUtil` içeren Android multimedya) |
| **MCU Sürümü** | `Ts18.1.1-100-10-A5489D-250605` |
| **DSP Çipi** | **AK7604** (`what=266` mesajından okunan çip kodu: `8`) |
| **Ses Aralığı** | `0..30` kademe (`what=515` üzerinden canlı MCU ana sesi) |

> **Uyumluluk Notu:**
> * Diğer Topway DSP çipleri (`ROHM`, `AK7602`, `SI47925`, `PT2313`) henüz **doğrulanmamıştır**.
> * Topway dışı (ör. **FYT / UIS7862**, MTK `ICarService` vb.) AK7604 kullanan cihazlarda `TWUtil` bulunmadığı için bu uygulama **çalışmaz**.

---

## Özellikler

* **Özelleştirilebilir Dinamik Loudness (Foreground Service — `+20 dB`'ye kadar Bas & Tiz):**
  * Custom EQ moduna geçer (`cmd 0 = 1`) ve `what=515` üzerinden MCU ana sesini arka planda sürekli dinler.
  * AK7604'ün **30 baytlık sabit noktalı IIR biquad katsayılarını** (`1..8`. bantlar çift hassasiyet, `9..16`. bantlar tek hassasiyet, `fs = 48 kHz`, `Q = 1.4`) gerçek zamanlı hesaplayıp gönderir.
  * **Birleşik Otomatik Hardware Loudness Üst Üste Bindirme (`0..+20 dB` Bas & Tiz, Headroom Shift Yok):** Orta sesleri/vokalleri kısmadan çalışır. `peakTarget = max(Bas, Tiz)` üzerinden yönetilir: `+12 dB`'ye kadar yalnızca EQ (`±12 dB`) kullanılır ve dahili Hardware Loudness kapalı (`write(257, 37, 0)`) kalır; `+12 dB` aşıldığında otomatik olarak Hardware Loudness Düşük (`cmd 37 = 1`, `12.1..+16 dB`) ve Yüksek (`cmd 37 = 2`, `16.1..+20 dB`) kademeleri EQ üzerine bindirilir (HW ofseti hem Bas hem Tiz EQ hedeflerinden düşülür), ses yükselince veya Yüksek Ses Koruması devreye girince otomatik kapatılır (önbellekli spam koruması).
  * **Düşük Ses Eğimi (`Vol 1 → Vol Başlangıç`):** İki kademeli eğri için isteğe bağlı `Vol 1 Tepe Bas` (`0.0..+20.0 dB`) ve `Vol 1 Tepe Tiz` (`0.0..+20.0 dB`, `0.5 dB` adım).
  * **Düşüş Hızı Modu:** **Otomatik (`Başlangıç–Bitiş`)** veya **Özel Eğim (`%1.0..%20.0 / kademe`)**.
  * **Eğri Şekli (Gamma):** `0.3..3.0` (`1.0` tam doğrusal, `< 1.0` başta hızlı, `> 1.0` başta yavaş).
  * **Canlı `0..+20 dB` Eğri Grafiği:** Bas (mavi) ve Tiz (turuncu) eğrilerini `0..+20 dB` ölçeğinde, `+12 dB` HW Loudness eşik çizgisini, kırılma noktasını, Yüksek Ses Koruması bölgesini ve anlık MCU ses noktasını canlı çizen `Canvas` grafik.
* **Yüksek Ses Koruması (Harman Modu — `Vol Bitiş` Üstü):**
  * **Dinamik HPF (`40–125 Hz`):** Ses `Vol Bitiş`'i geçip `30`'a doğru yükselirken Ön/Arka HPF'yi temel değerden hedefe (`40–125 Hz`) doğrusal olarak yükseltir (temel HPF'nin altına düşürmez; ses indiğinde temel değere geri döner).
  * **Alt Bas Kısma (`31–50 Hz`) & Mid-Bass Artışı (`80–125 Hz`):** Yüksek seste hoparlör zorlanmasını azaltırken vurucu mid-bass'ı korur (tizler `0 dB` kalır).
* **Ayrı "Bas / Tiz" (Tone) Sekmesi:**
  * Sade, araç ekranına uygun **Bas (`-12.0..+12.0 dB`)** ve **Tiz (`-12.0..+12.0 dB`)** sürgüleri (`0.5 dB` adımlı, `− / +` butonlu) ve tek dokunuşla **Sıfırla (`0.0 dB`)** düğmesi.
  * Dinamik Loudness ve Yüksek Ses Koruması ile tek merkezi EQ hesabında ofset olarak birleşir (orta sesler kısılmaz, MCU `±12 dB` sınırında kırpılır), `SharedPreferences` içinde saklanır ve `BOOT_COMPLETED` / uyku-uyanma sonrası otomatik geri yüklenir.
* **Ayrıştırılmış 5 Sekmeli Araç Arayüzü (`Kesim` | `Subwoofer` | `Loudness` | `Bas / Tiz` | `Zaman & DAC`):**
  * **Ön & Arka Kesim Sekmesi (`Kesim`):** Yalnızca **Ön HPF (`cmd 42`)** ve **Arka HPF (`cmd 43`)** için `0..110` arası akıcı `SeekBar` + `− / +`, debounce koruması ve gerçek Hz + MCU değeri gösterimi.
* **Yeni Subwoofer Sekmesi (Varsayılan: Kapalı):**
  * **Güvenli Ana Kilit:** Varsayılan olarak kapalıdır; kullanıcı aktif edene kadar (açılış ve uyku-uyanma dönüşü dahil) MCU'ya hiçbir Subwoofer komutu (`cmd 38, 39, 44, 49, 54`) gönderilmez.
  * **AK7604 Donanım Kontrolleri:** **Sub Çıkış / Mute (`cmd 49`, `0..9`)**, **Sub Temel Kazanç (`cmd 38`, `0..120`)**, **Sub LPF (`cmd 39`, `25, 32, 40, 50, 63, 80, 100, 125, 160, 200, 250 Hz`)** ve kapı hoparlör faz bitlerini (`0..3`) koruyan **Sub Faz `0° / 180°` (`cmd 44`, Bit 5 = `32`)**. Tüm ayarlar `SharedPreferences` içinde saklanır ve yalnızca Subwoofer yönetimi açıkken `BOOT_COMPLETED` / uyku-uyanma sonrası otomatik uygulanır.
  * **Dinamik Sub Artışı (Opsiyonel, Varsayılan: Kapalı, `+0..+60` birim):** Düşük ses kademelerinde mevcut Dinamik Loudness eğrisine paralel olarak `SUB OUT` kazancını (`cmd 38`) kademeli artırır, ses yükseldikçe temel seviyeye indirir ve arka plan bildirim satırında anlık aktif Sub kazancını gösterir.
* **Zaman Hizalama & AK7604 DAC Dijital Filtresi:**
  * Kanal bazlı gecikme (`FL/FR/RL/RR/Sub`, `cmd 50..54`, `0..12` adım, `1 adım = 0.5 ms / 17 cm`) ve tek tuşla sıfırlama.
  * AK7604 DAC roll-off filtre seçici (`cmd 55`: Sharp, Slow, Short Delay Sharp, Short Delay Slow).
* **Açılışta Otomatik Başlama & Uyku-Uyanma MCU Senkronizasyonu:**
  * `BootReceiver` ile `BOOT_COMPLETED`, `LOCKED_BOOT_COMPLETED` ve `QUICKBOOT_POWERON` yayınlarında otomatik başlar.
  * `START_STICKY` ve sessiz (`IMPORTANCE_LOW`) ön plan servisi, `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT` sonrası `1500 ms` bekleyip `TWUtil` bağlantısını doğrular/yeniler, `write(257, 255)` gönderir ve kayıtlı tüm DSP ayarlarını + aktif ses eğrisini MCU'ya yeniden uygular.
* **Sıfır Bağımlılıklı Uygulama İçi Otomatik Güncelleyici:**
  * Açılışta oturum başına 1 kez GitHub `releases/latest` sürümünü sessizce kontrol eder (saf `HttpURLConnection` + `org.json`, harici kütüphane yok) ve Sistem kartında manuel **"Güncelleme Kontrol Et"** butonu sunar.
  * Yeni sürüm bulunduğunda `ak7604dsp.apk` dosyasını canlı indirme yüzdesiyle önbelleğe indirir ve harici kütüphanesiz `ApkFileProvider` (`ContentProvider`, `INTERNET` ve `REQUEST_INSTALL_PACKAGES` izinleri) üzerinden sistem kurulumunu doğrudan başlatır.

---

## Kurulum

1. Güncel **`ak7604dsp.apk`** dosyasını [GitHub Releases](https://github.com/stqlthd/topway-ak7604-dsp/releases) sayfasından indirip teybe kurun (`adb install -r ak7604dsp.apk` veya USB dosya yöneticisi ile).
2. Arka plan servisinin kapatılmaması için Android Ayarları'ndan `ak7604dsp` için **pil optimizasyonunu / kısıtlamasını kaldırın**.
3. Kontağı kapatıp açtıktan (uyku modundan uyandıktan) sonra MCU senkronizasyonunun kesintisiz çalışması için `ak7604dsp` uygulamasını **Topway Uyku Beyaz Listesine (Sleep Whitelist)** ekleyin.

---

## Ekran Görüntüleri

> Ekran görüntüleri [`docs/screenshots/`](docs/screenshots/) klasörüne eklenecektir.

---

## Kaynak Koddan Derleme (`build.ps1`)

Gradle gerektirmez; doğrudan Android SDK (`aapt2`, `d8`, `zipalign`, `apksigner`) ve JDK 8+ ile PowerShell üzerinden derlenir:

```powershell
# Yerel hata ayıklama (debug) derlemesi (ANDROID_HOME / JAVA_HOME otomatik algılanır)
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

Sürüm (release) imzası için anahtar bilgilerini ortam değişkenleriyle verin (keystore ve şifreleri asla repoya eklemeyin):

```powershell
$env:AK7604DSP_KEYSTORE   = "C:\yol\release.keystore"
$env:AK7604DSP_KEY_ALIAS  = "alias-adiniz"
$env:AK7604DSP_STORE_PASS = "keystore-sifresi"
$env:AK7604DSP_KEY_PASS   = "anahtar-sifresi"
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

Çıktı APK: `ak7604dsp.apk` (`minSdk 26`, `targetSdk 33`).

---

## Topluluk Uyumluluk Geri Bildirimi

Uygulamayı farklı bir Topway ünitede denerseniz lütfen şu bilgilerle bir Issue açın:
* Tam **MCU sürüm metni** (`what=266`, ör. `Ts18.1.1-100-10-A5489D-250605`)
* **DSP çip kodu** (`what=266` içindeki 4. parçanın 4. hex karakteri, ör. `8 = AK7604`)
* **Maksimum ses değeri** (`what=515` `arg2`, ör. `30`)
* **Android sürümü** (ör. Android 10 / 12 / 13)

---

## Sorumluluk Reddi

Bu yazılım doğrudan araç multimedya ünitesinin MCU'suna donanım DSP/EQ/kesim komutları gönderir. **Kullanım tamamen kendi sorumluluğunuzdadır.** Yüksek seste aşırı bas artışı veya hatalı HPF/LPF ayarları hoparlörlerinize, amfinize veya işitme sağlığınıza zarar verebilir. Düşük değerlerle başlayıp kademeli test etmeniz önerilir.

## Lisans

[PolyForm Noncommercial License 1.0.0](LICENSE) altında lisanslanmıştır. Kişisel ve ticari olmayan kullanım, değiştirme ve geliştirme serbesttir; satış ve ticari dağıtım yasaktır.
