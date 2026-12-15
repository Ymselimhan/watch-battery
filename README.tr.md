[🇬🇧 English](README.md) | [🇹🇷 Türkçe](README.tr.md)

# Watch Battery Analyzer (`v1.1.2`)

**Wear OS 4 / 5 / 6** akıllı saatler için Jetpack Compose for Wear OS ile geliştirilmiş, telefon uygulamasına ihtiyaç duymadan saatin üzerinde bağımsız çalışan minimalist siyah-beyaz **pil telemetrisi, deşarj analizi ve uygulama tüketim izleyici** uygulaması.

Anlık elektriksel pil değerlerini, gerçek zamanlı deşarj grafiğini, uygulama bazlı pil tüketim analizini, Wear OS Tile, Saat Kadranı Komplikasyonu ve Now Bar (Ongoing Activity) entegrasyonunu tek bir hafif uygulamada sunar.

---

## Özellikler

### 1. Canlı Pil & Elektriksel Telemetri (Sayfa 1)
- **Çevresel Pil Halkası & Kapasite**: Güncel pil yüzdesini (`%`) ve kalan/toplam kapasiteyi (`mAh`) gösterir.
- **Şarj & Deşarj İstatistikleri**: Son şarj zamanı, pilde geçen süre, saatlik deşarj hızı (`%/saat`) ve tahmini kalan kullanım süresi.
- **Gerçek Zamanlı Sensör Okumaları**: Anlık pil akımı (`mA`), voltaj (`V`) ve pil sıcaklığı (`°C`).
- **Hızlı Yenileme & Now Bar Anahtarı**: Titreşimli manuel yenileme için pil yüzdesine dokunun veya ana ekrandaki butonla **Now Bar** (Ongoing Activity) servisini açıp kapatın.

### 2. Deşarj Eğrisi & Ekran/Doze Süreleri (Sayfa 2)
- **Deşarj Grafiği (`BatteryDischargeChart`)**: Başlangıç seviyesinden mevcut seviyeye kadar olan gerçek pil düşüşünü ve harcanan toplam `mAh` miktarını çizer.
- **Durum Süreleri**: **Ekran Açık**, **Ekran Kapalı** ve **Derin Uyku (Deep Doze)** sürelerini tahmini `mAh` tüketimleriyle birlikte sunar.

### 3. Uygulama Bazlı Pil Tüketimi & Ayarlar'dan Hızlı Durdurma (Sayfa 3)
- **Kullanım & Güç Analizi**: Yüklü uygulamaları tahmini pil tüketimine (`%`), ön plan ekran süresine, CPU süresine ve uyanık tutma (`WL` / wakelock) süresine göre sıralar.
- **Hızlı Durdurma / Uygulama Ayarları Kısayolu**:
  - Listeden bir uygulamaya **dokunduğunuzda** hızlı **Zorla Durdur (Force Stop)** işlemi için doğrudan sistem Uygulama Bilgileri ekranını açar (Wear OS 5+ / API 34+ sürümlerinde; daha eski sürümlerde arka plan süreçlerini sonlandırır).
  - Herhangi bir uygulamaya **uzun basarak** da doğrudan sistem Uygulama Ayarları sayfasını açabilirsiniz.
  - Çekirdek sistem bileşenleri (`android`, `com.android.systemui`, `com.google.android.gms`, UID `1000`) güvenli şekilde korunur.

### 4. Wear OS Ekosistem Entegrasyonları
- **Wear OS Tile (`WatchBatteryTileService`)**: Kadranı kaydırarak anlık pil `%`, akım (`mA`), deşarj hızı, kalan süre ve en çok pil tüketen uygulamayı tek bakışta görme; dokunarak uygulamayı açma.
- **Saat Kadranı Komplikasyonu (`WatchBatteryComplicationService`)**: `SHORT_TEXT`, `RANGED_VALUE` ve `LONG_TEXT` komplikasyon türlerini destekleyerek doğrudan kadran üzerinde `%` ve `mA` verisi gösterir.
- **Now Bar / Ongoing Activity (`BatteryOngoingService`)**: Saatin devam eden etkinlik (Now Bar) alanında canlı `%`, `mA` ve tahmini kalan süreyi gösteren kalıcı ön plan servisi (`specialUse`).

---

## Gereksinimler

- **Saat**: **Wear OS 4 / 5 / 6** işletim sistemli akıllı saat (`minSdk 30`, `targetSdk 36`)
- **Derleme Ortamı**:
  - JDK **17**
  - Android SDK Platform **36** ve Build Tools
  - Gradle Wrapper (projede dahildir: `./gradlew`)
  - Wi-Fi veya USB üzerinden yükleme için ADB (Android Debug Bridge)

---

## 0'dan Derleme & Kurulum

### 1. Depoyu Klonlayın & Release APK Derleyin
```bash
git clone <repository-url>
cd watch-battery
./gradlew assembleRelease
```
> **Not:** `app/build.gradle.kts` içinde `release` derleme türü doğrudan saate yüklemeyi kolaylaştırmak için varsayılan debug imzalama yapılandırmasını kullanır. Mağaza/dağıtım derlemeleri için kendi release keystore ayarlarınızı tanımlayabilirsiniz.

Derlenen APK dosyası şu konumda oluşturulur:
```text
app/build/outputs/apk/release/app-release.apk
```

### 2. Saate ADB ile Bağlanın & Kurun
Wear OS saatinizde **Geliştirici Seçenekleri** ve **ADB Hata Ayıklama** (veya Kablosuz Hata Ayıklama) özelliğini etkinleştirip kurulumu yapın:

```bash
# Wi-Fi üzerinden bağlanma (saatinizin IP ve port bilgisiyle değiştirin)
adb connect <SAAT_IP>:<PORT>

# APK kurulumu veya güncellemesi
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## İzinler

### 1. Kullanım Erişimi (`PACKAGE_USAGE_STATS`) — *Uygulama Pil Analizi için Gerekli*
Uygulama bazlı pil tüketimi, ekran süresi, CPU ve wakelock istatistiklerinin okunabilmesi için Kullanım Erişimi izni gerekir.

- **Saat Üzerinden**: 3. sayfaya kaydırıp **Kullanım Erişimi İzni Ver →** butonuna dokunun ve ayarlar ekranından **Pil Analizi** (`com.watchbattery.wear`) uygulamasına izin verin.
- **ADB Üzerinden**:
  ```bash
  adb shell appops set com.watchbattery.wear GET_USAGE_STATS allow
  ```

### 2. Bildirim İzni (`POST_NOTIFICATIONS`) — *Now Bar / Ongoing Activity için Gerekli*
Wear OS 4+ (Android 13+) sürümlerinde **Now Bar** kalıcı durum göstergesinin çalışabilmesi için bildirim izni gereklidir.

- İlk açılışta gelen izin istemini onaylayın, **Saat Ayarları → Uygulamalar → Bildirimler** menüsünden etkinleştirin veya ADB ile izin verin:
  ```bash
  adb shell pm grant com.watchbattery.wear android.permission.POST_NOTIFICATIONS
  ```

---

## Proje Yapısı

```text
app/src/main/java/com/watchbattery/wear/
├── MainActivity.kt                    # 3 sayfalı Wear Compose arayüzü ve telemetri ekranları
├── WatchBatteryAnalyzer.kt            # BatteryManager, UsageStats, geçmiş ve tüketim motoru
├── WatchBatteryTileService.kt         # Wear OS Tile sağlayıcısı
├── WatchBatteryComplicationService.kt # Saat Kadranı Komplikasyonu veri kaynağı
└── BatteryOngoingService.kt           # Now Bar / Ongoing Activity ön plan servisi
```

---

## Sürüm

- **Güncel Sürüm**: `v1.1.2` (`versionCode = 4`)
- **Paket Adı**: `com.watchbattery.wear`
