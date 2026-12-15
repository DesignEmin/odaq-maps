# ODAQ MAPS — Test ve Kalite Kontrol Raporu

**Tarih:** 2026-12-15  
**Sürüm:** `2.0.0` (`versionCode: 20000`, `com.odaq.maps`)

## 1. Derleme, R8 Minifikasyonu ve Kriptografik APK Doğrulaması

| Kontrol | Araç / Komut | Sonuç |
|---|---|---|
| Kotlin & Compose Derleme (Release) | `gradle compileReleaseKotlin` | **BAŞARILI** (0 hata) |
| Release Birim Testleri | `gradle testReleaseUnitTest` | **BAŞARILI** (9/9 test geçti) |
| R8 Kod Küçültme & Kaynak Sıkıştırma | `gradle assembleRelease` | **BAŞARILI** |
| APK İmza Doğrulaması | `apksigner verify --print-certs` | **DOĞRULANDI** (`CN=ODAQ Maps Official`, SHA-256 sertifika özeti `e8b5d937...`, v1.0/v1.1 ile aynı anahtar — sorunsuz yükseltme) |
| Paket Meta Verisi | `aapt2 dump badging` | `com.odaq.maps`, `versionCode=20000`, `versionName=2.0.0`, `minSdk=26`, `targetSdk=35`, Label: `ODAQ MAPS` |
| Dağıtım APK Boyutu & SHA-256 | `stat` & `sha256sum` | `50.4 MB` (`52,835,654` bayt) — `84fbe014630ab7855cf0e06eae74a8be8ca95c1394e9d447af20b7d657c9efa3` |
| DEX & ARSC Gizli Anahtar Taraması | Python ZIP/DEX tarayıcı | **TEMİZ** (`CLEAN_ZERO_KEYS_IN_APK` — APK içinde TomTom anahtarı, admin belirteci veya yönetici ekranı yok) |

## 2. Android Birim Testleri (`GeoMathTest` — 9/9)

- `distanceBetweenAnkaraAndIstanbulIsRealistic` — Ankara–İstanbul mesafe hassasiyeti (~350 km).
- `coordinateParserHandlesDecimalAndGeoUris` — Ondalık koordinat ve `geo:` URI ayrıştırma.
- `routeSnappingDetectsOnRouteAndOffRouteAccurately` — Rota içi (<10 m) ve rota dışı (>80 m) sapma tespiti.
- `formattingWorksInTurkishAndEnglish` — Türkçe virgüllü ondalık (`2,4 km`), İngilizce (`2.4 km`) ve süre biçimlendirme.
- `milesAndSpeedUnitsAreConvertedCorrectly` — `mi / ft` ve `km/sa`, `km/h`, `mph` dönüşümleri.
- `openingHoursNeverFabricateStatus` — Gerçek OSM `opening_hours` kuralları (`24/7`, gün/saat aralığı, gece geçişi, `off` geçersiz kılma; eksik/belirsiz veride `null`).
- `amoledStyleUsesTrueBlackAnd3dBuildings` — AMOLED harita stilinde `#05070B` taban ve 3B `fill-extrusion` katmanı.
- `mapStylesContainValid3dAndSatelliteLayersWithoutNeonOrPurple` — OpenFreeMap 3B ve EOxCloudless uydu stilleri (mor/neon yok).
- `offlineRegionTileCountsRespectOpenFreeMapLimits` — Çevrim dışı paketlerin OpenFreeMap 3.000 karo sınırına uyumu.

## 3. Backend Güvenlik, 2FA ve Kota Testleri (`backend/test/security_and_quota.test.mjs` — 8/8)

`node backend/test/security_and_quota.test.mjs` çıktısı: **ALL 8 SECURITY, 2FA, KEY ROTATION, QUOTA & TELEMETRY TESTS PASSED!**
- Yetkisiz yönetici erişiminin engellenmesi (HTTP 401/403)
- PBKDF2-SHA256 parola + RFC 6238 TOTP 2FA doğrulaması
- AES-256-GCM şifreli TomTom anahtarı ekleme/değiştirme/maskeleme
- %50 / %75 / %90 / %100 ücretsiz kota uyarıları ve otomatik ücretli geçişin engellenmesi
- Bakım modu, özellik bayrakları ve güncelleme manifesti yönetimi

## 4. Fiziksel Cihazda Doğrulanacak Öğeler

Bulut derleme ortamında fiziksel telefon/tablet bulunmadığından canlı GPS sürüşü, Samsung Now Bar / Android Live Updates kilit ekranı görünümü, One UI monokrom temalı simge ve Bluetooth ses odaklanması gerçek cihazda kurulum sonrası test edilmelidir.
