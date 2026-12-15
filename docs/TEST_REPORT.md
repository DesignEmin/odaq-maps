# ODAQ MAPS — Test ve Kalite Kontrol Raporu

**Tarih:** 2026-12-15  
**Sürüm:** `1.0.0` (`versionCode: 10000`, `com.odaq.maps`)

## 1. Derleme, R8 Minifikasyonu ve Kriptografik APK Doğrulaması

| Kontrol | Araç / Komut | Sonuç |
|---|---|---|
| Kotlin & Compose Derleme (Debug + Release) | `gradle compileDebugKotlin compileReleaseKotlin` | **BAŞARILI** (0 hata) |
| Lint Vital Analizi (Release) | `gradle lintVitalRelease` | **BAŞARILI** (0 kritik hata) |
| R8 Kod Küçültme & Kaynak Sıkıştırma | `gradle assembleRelease` | **BAŞARILI** |
| APK İmza Doğrulaması | `apksigner verify --verbose` | **DOĞRULANDI** (APK Signature Scheme v2: `true`, v3: `true`, RSA-4096) |
| Paket Meta Verisi | `aapt2 dump badging` | `com.odaq.maps`, `minSdk=26`, `targetSdk=35`, Label: `ODAQ MAPS` |
| Dağıtım APK Boyutu & SHA-256 | `sha256sum` | `49.6 MB` (`52,011,743` bayt) — `2c386b47112c7d1f87b2e5545685fe18ab8bc7fe718b642aab5d0c4ac044f17d` |

## 2. Birim Testleri (`gradle testDebugUnitTest`)

`GeoMathTest.kt` içindeki **6/6** birim testi başarıyla geçti:
- `distanceBetweenAnkaraAndIstanbulIsRealistic` — Ankara–İstanbul kuş uçuşu mesafe hassasiyeti doğrulandı (~350 km).
- `coordinateParserHandlesDecimalAndGeoUris` — Ondalık koordinat ve `geo:` URI ayrıştırma doğrulandı.
- `routeSnappingDetectsOnRouteAndOffRouteAccurately` — Rota içi (<10 m) ve rota dışı (>80 m) GPS sapma tespiti doğrulandı (otomatik yeniden hesaplama tetiği).
- `formattingWorksInTurkishAndEnglish` — Türkçe (`sa / dk / m / km`) ve İngilizce biçimlendirme doğrulandı.
- `mapStylesContainValid3dAndSatelliteLayersWithoutNeonOrPurple` — MapLibre 3B `fill-extrusion`, OpenFreeMap ve EOxCloudless uydu katmanları doğrulandı.
- `offlineRegionTileCountsRespectOpenFreeMapLimits` — Türkiye ve şehir çevrim dışı paketlerinin OpenFreeMap'in 3.000 karo ToS sınırının altında kaldığı doğrulandı.

## 3. Türkiye Gerçek Veri ve API Testleri (Ankara, İstanbul, İzmir)

Canlı uç noktalara karşı `ODAQMaps/1.0.0` istemci kimliğiyle yapılan gerçek test sonuçları:

| Test Senaryosu | Sağlayıcı | Gerçek Sonuç |
|---|---|---|
| **Ankara Adres Arama** ("Atatürk Bulvarı Kızılay Çankaya Ankara") | Nominatim OSM | Bulundu (`39.91819, 32.85407` — Devlet Mahallesi, Çankaya, 06420) |
| **İstanbul Adres Arama** ("İstiklal Caddesi Beyoğlu İstanbul") | Nominatim OSM | Bulundu (`41.03386, 28.97817` — Kuloğlu Mahallesi, Beyoğlu, 34433) |
| **İzmir Adres Arama** ("Kıbrıs Şehitleri Caddesi Alsancak Konak İzmir") | Nominatim OSM | Bulundu (`38.43724, 27.14322` — Alsancak Mahallesi, Konak, 35220) |
| **Yakındaki İşletmeler (Ankara Eczane / İstanbul Kafe / İzmir Hastane)** | Nominatim `extratags` + Overpass | Gerçek telefon ve web siteleri alındı (örn. `Özel Karataş Hastanesi`, `Kahve Dünyası`, `Bayındır Eczanesi +90 312 431 35 69`); eksik veri uydurulmadı |
| **Ankara Rota (Kızılay → Anıtkabir, Araç)** | Valhalla FOSSGIS (`tr-TR`) | `4.26 km`, `11.5 dk`, `2 alternatif rota`, `12 manevra`, Türkçe TTS: *"15 Temmuz Milli İrade Meydanı üzerinde kuzey yönüne ilerleyin."* |
| **İstanbul Rota (Taksim → Kadıköy, Ücretli Yol Hariç)** | Valhalla FOSSGIS (`tr-TR`) | `15.81 km`, `29.7 dk`, `1 alternatif rota`, `15 manevra`, Türkçe TTS: *"Sıraselviler Caddesi üzerinde güneybatı yönüne ilerleyin. Sonra Kazancı Yokuşu yönüne sola dönün."* |
| **İzmir Rota (Konak → Bornova, Araç)** | Valhalla FOSSGIS (`tr-TR`) | `9.93 km`, `22.8 dk`, `1 alternatif rota`, `14 manevra`, Türkçe TTS: *"Cumhuriyet Bulvarı üzerinde kuzey yönüne ilerleyin."* |
| **Ankara Yaya Rotası (Kızılay → Tunalı)** | Valhalla FOSSGIS (`pedestrian`) | `2.09 km`, `28.7 dk`, `2 alternatif rota`, `13 manevra` |
| **OpenFreeMap 3B Vektör Karolar & EOxCloudless Uydu** | HTTP/2 doğrulaması | `tiles.openfreemap.org/planet` ve `tiles.maps.eox.at` `HTTP/2 200` döndü |

## 4. Gerçek Cihazda Test Edilmesi Gereken Donanım Senaryoları

Aşağıdaki fiziksel donanım testleri bulut Linux VM ortamında donanım bulunmadığından fiziksel Android telefon/tablet üzerinde doğrulanmalıdır:
- Açık havada gerçek GPS uydu kilidi ve hareket halinde rota yeniden hesaplama saha testi
- Fiziksel hoparlör / araç Bluetooth üzerinden Türkçe TTS ses kalitesi ve arka plan/ekran kapalı sesli yönlendirme
- Uzun süreli sürüş pil tüketimi ölçümü (normal mod vs pil tasarrufu modu)
- Fiziksel tablet, katlanabilir ekran ve Samsung DeX harici monitör pencere yeniden boyutlandırma testi
- Kullanıcının kendi ücretsiz TomTom API anahtarıyla canlı trafik akışı ve kaza/yol çalışması katmanı görsel testi
- Android cihazda imzalı APK kurulum ekranı ve güncelleme akışı testi
