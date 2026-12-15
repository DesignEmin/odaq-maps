# ODAQ MAPS — v3.3.0 Test & Doğrulama Raporu

**Tarih:** 2026-12-15  
**Hedef Sürüm:** `v3.3.0` (`versionCode = 30300`, paket: `com.odaq.maps`)  
**Geliştirme Dalı:** `feat/audit-f01-f23-v3.3.0`  
**Önceki Referans Sürüm:** `v3.2.0` (`versionCode = 30200`)  
**Ortam:** Uzak Linux bulut VM (Ubuntu 24.04 x86_64, OpenJDK 17, Gradle + Android SDK API 35, Node.js 22, Python 3.12; `/dev/kvm` yok, Android emülatör/fiziksel cihaz bağlı değil).

> **Not:** Bu rapor yalnızca `v3.3.0` üzerinde fiilen çalıştırılan komutlara, test çıktıları ile ikili/statik doğrulamalara dayanır. Eski `v2.0.0` test raporu bu sürümün kanıtı olarak kullanılmamıştır.

---

## 1. Birim & Entegrasyon Testleri (Gerçek Uygulama Mantığı)

### 1.1 Android Release Birim Testleri + Lint + İmzalı Release Derlemesi

**Çalıştırılan komut:**
```bash
export ANDROID_HOME=/opt/android-sdk
gradle testReleaseUnitTest lintVitalRelease assembleRelease \
  -Pkotlin.compiler.execution.strategy=in-process --no-daemon
```

**Sonuç:** `BUILD SUCCESSFUL` — **28 / 28 test GEÇTİ**, `lintVitalRelease` temiz, R8 kod küçültme ve APK imzalama başarılı.

| Test Sınıfı | Test Sayısı | Durum | Kapsanan Bulgular |
|---|---|---|---|
| `com.odaq.maps.GeoMathTest` | 13 | GEÇTİ | F02, F06, F07, F17, F19 çekirdek geometri, hız sınırı, mesafe ve açılış saatleri |
| `com.odaq.maps.AuditF01ToF23RegressionTest` | 15 | GEÇTİ | F01–F23 uçtan uca regresyon senaryoları |

**`AuditF01ToF23RegressionTest` tarafından doğrulanan 15 senaryo:**
1. `f01_f02_realProviderLanesAndPostedSpeedLimitsOnly`: Gerçek sağlayıcı şerit ayrıştırması (çok yönlü şeritler dahil), veri yokken boş liste, OSM `maxspeed` (TR/mph/koşullu/geçersiz) ve varsayılan hız tahminlerinin hız sınırı üretmemesi.
2. `f03_f04_f10_activeTripProtectionRacingRequestsAndVisitedStops`: A → B sürüşünde C inceleme/iptal/ara durak ekleme, yarışan rota isteği imzası eşleşmesi ve geçersiz/eski rota reddi, ziyaret edilen durağın yeniden hesaplamada geri dönmemesi.
3. `f05_locationQualityFreshnessAccuracyAndRecovery`: Eski `lastKnownLocation`, düşük doğruluk, yaklaşık izin, konum kapalı, GPS kaybı ve güvenilir ölçümle toparlanma.
4. `f06_f07_stopAndGoEtaStabilityAlongRouteManeuverAndParallelRoad`: 18 km / 22 dk rotada `10 → 7 → 6 → 0 km/sa` dur-kalk hızlarında ETA sıçramaması, virajlı/U-dönüşlü yolda yol üzerinden manevra mesafesi, paralel yolda erken varış üretmemesi ve yaya/araç varış farkı.
5. `f08_f09_offlineGraphAccessOneWayTurnRestrictionsAvoidanceAndSnapLimit`: Araç/yaya/bisiklet erişimi, tek yön + ters tek yön (`oneway=-1`), OSM dönüş kısıtları (`no_left_turn` vb.), çoklu ara durak sırası, ücretli/otoyol/feribot kaçınma ve 500 m bağlantı sınırı.
6. `f11_f20_trafficOverlayIndependentFromRoutingAndCompassHeadingResolver`: Trafik katmanı gizliyken trafik destekli rotanın korunması, düşük hızda pusula/GPS yön ayrımı ve sensör yokken sahte kuzey üretilmemesi.
7. `f12_f13_savedPlaceConflictFreeCompositeKeyAndFavoriteRouteFingerprint`: Aynı koordinatın hem Ev/İş/Park hem Favori olabilmesi ve favori rota tercihlerinin (mod, ara duraklar, kaçınmalar) kimlik/parmak iziyle saklanması.
8. `f14_parkedCarRequiresReliableGpsOrExplicitManualSelection`: Güvenilir GPS yoksa harita merkezinin sessizce park yeri yapılmaması.
9. `f17_f18_turkishFoldingAndAlongRouteForwardCorridorFiltering`: Türkçe harf normalleştirmesi (`Çankaya/cankaya`, `Şaşmaz/sasmaz`, `I/İ/ı/i`) ve rota koridorunda yalnızca ileri yöndeki ulaşılabilir durakların seçilmesi (bu test ilk çalıştırmada gerideki POI'nin `0.0` mesafeye sıkışması hatasını yakaladı ve `GeoMath.filterAndRankAlongRoutePlaces` düzeltilerek yeniden doğrulandı).
10. `f19_osmOpeningHoursComplexRulesOvernightAndAmbiguity`: Gün aralıkları, çoklu saat blokları, geceye taşan aralıklar, `off/closed`, saat dilimi ve belirsiz ifadede `UNKNOWN`.
11. `f21_voiceManeuverGateAndSessionSnapshotRoundTrip`: Yinelenen/geçersiz manevra anonslarının engellenmesi ve aktif yolculuk anlık görüntüsünün (`ActiveTripSnapshot`) kayıpsız serileştirilmesi.
12. `f22_updateManifestValidationHttpsMandatorySha256AndIndeterminateSize`: HTTPS zorunluluğu, 64 karakter SHA-256 doğrulaması, SDK kontrolü ve boyutu bilinmeyen indirmede sahte yüzde üretilmemesi (`percent = null`).
13. `f23_privacyDefaultsAndTelemetryOptIn`: Konum geçmişi ve anonim aktif cihaz sayımının varsayılan olarak kapalı olması.
14. `f03_f07_navigationProgressEngineOffRouteAndRecomputeGuard`: Aktif yolculuk sapması ve geçersiz GPS durumunda sahte sapma/varış üretilmemesi.
15. `f15_f16_batterySaverIntervalAndPreferenceDefaults`: Pil tasarrufu konum aralığının navigasyonu bozmadan uygulanması.

### 1.2 Room v1 → v2 Kayıpsız Veritabanı Migrasyon Doğrulaması

**Çalıştırılan doğrulama:** Python `sqlite3` ile gerçek `v3.2.0` (schema v1) tabloları oluşturuldu, örnek Ev/Favori/Favori Rota/Çevrim Dışı POI verileri yazıldı, `OdaqMapsDatabase.MIGRATION_1_2` SQL ifadeleri birebir çalıştırıldı ve ortaya çıkan şema KSP tarafından üretilen `OdaqMapsDatabase_Impl.java` içindeki `onValidateSchema` beklentileriyle sütun, tip, birincil anahtar ve indeks bazında karşılaştırıldı.

**Sonuç:** **GEÇTİ** — Tüm eski kullanıcı kayıtları kayıpsız korundu; `saved_places` bileşik `(id, type)` PK, `favorite_routes` yeni tercih sütunları, `offline_pois` Türkçe katlanmış (`*_folded`) sütun + indeks ve `offline_regions` bileşen durum sütunları %100 birebir eşleşti.

### 1.3 Backend Güvenlik & Kota Testleri

**Çalıştırılan komut:** `node backend/test/security_and_quota.test.mjs`  
**Sonuç:** **8 / 8 GEÇTİ** (Yetkisiz admin erişimi reddi, maskeli anahtar yanıtı, TOTP/oturum koruması, kota eşikleri ve ücretli aşım engeli).

---

## 2. Release APK, İmza & Güvenlik Doğrulaması

**Üretilen dosya:** `ODAQ-Maps-v3.3.0-release.apk` (kaynak: `android/app/build/outputs/apk/release/app-release.apk`)

| Kontrol | Komut / Yöntem | Sonuç |
|---|---|---|
| Dosya Boyutu | `stat -c %s` | `53,005,459` bayt (`50.6 MB`) |
| SHA-256 | `sha256sum` | `d5dcf94bf405cd81f09cc11c1b79327682b8245169e2ac967c9ca8e31a802731` |
| Paket & Sürüm | `aapt2 dump badging` | `com.odaq.maps`, `versionCode='30300'`, `versionName='3.3.0'`, `targetSdkVersion='35'` |
| APK İmzası | `apksigner verify --print-certs` | `Verifies` (APK Signature Scheme v2 + v3) |
| İmza Uyumluluğu (`v3.2.0` → `v3.3.0`) | Sertifika SHA-256 karşılaştırması | **Birebir aynı sertifika:** `e8b5d9372565e18204e2fc8a8198eb925461fb5e0804e11cb3d038b2892337e` (`CN=ODAQ Maps Official, OU=Navigation Engineering, O=ODAQ, L=Ankara, ST=Ankara, C=TR`) |
| Gizli Anahtar Taraması | DEX string taraması | **Temiz** (TomTom/Google API anahtarı veya parola yok) |
| Bulut Yedekleme Dışlaması | `backup_rules.xml` & `data_extraction_rules.xml` incelemesi | `odaq_maps_prefs.xml` ve `odaq_maps.db*` dışlandı |

---

## 3. Statik İnceleme & Görsel/Etkileşim Kontrolleri

- **Kamera Padding & Konum Oku:** `ActiveNavigationHud` üst/alt kart yükseklikleri `onGloballyPositioned` ile ölçülüp `OdaqMapCanvas`'a aktarılır; sabit cihaz koordinatı kaldırılmıştır.
- **3B Binalar:** `OdaqMapStyleBuilder` içinde bina opaklığı `0.62`, tavan yüksekliği `42 m`, `minzoom: 14.5` olarak sınırlandırılmıştır.
- **Tema, Kontrast & Erişilebilirlik:** `MainActivity` açık/koyu/uydu durum çubuğu kontrastı korunmuş, `ActiveNavigationHud` ve `Panels` etkileşimli kontrolleri en az 48dp dokunma alanı, `contentDescription` etiketleri ve TR/EN metinlerle doğrulanmıştır.
- **Canlı Dağıtım Senkronizasyonu:** GitHub Release `v3.3.0`, `website/api/update.json`, `website/index.html`, `website/app.js` ve `gh-pages` üzerindeki `places-tr/` dizini canlı HTTP kontrolleriyle doğrulandı.

---

## 4. Bu Ortamda Çalıştırılmayan Testler (Açık Bildirim)

Bu uzak Linux bulut VM'inde `/dev/kvm`, Android Emülatör sistem imajı ve fiziksel Android cihaz bulunmadığından aşağıdaki testler **yapılmamıştır** ve gerçek cihazda doğrulanmalıdır:

| Test Alanı | Durum | Gerekçe |
|---|---|---|
| Android Emülatör uçtan uca UI & simüle GPS oynatımı | **Yapılmadı** | VM'de `/dev/kvm` ve Android sistem imajı yok |
| Samsung S25 FE gerçek yol GPS testi (Ankara/İstanbul/İzmir) | **Yapılmadı** | Fiziksel cihaz bağlı değil |
| `v3.2.0` → `v3.3.0` cihaz üstü APK yükseltme kurulumu | **Kısmen doğrulandı** | İmza eşleşmesi (`apksigner`) ve SQLite `MIGRATION_1_2` doğrulandı; cihaz üstü `adb install -r` yapılmadı |
| Araç içi Bluetooth ses odağı ve TTS ses paketi akışı | **Yapılmadı** | Fiziksel araç / Bluetooth ses aygıtı yok |
| Uzun sürüş gerçek pil tüketimi ve ekran kilidi ölçümü | **Yapılmadı** | Fiziksel cihaz donanımı yok |
| Canlı Android ekran görüntüsü yakalama (Telefon / Tablet / DeX) | **Yapılmadı** | Emülatör/cihaz yok; sahte/üretilmiş tasarım görseli kanıt olarak sunulmadı |
