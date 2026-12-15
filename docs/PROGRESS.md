# ODAQ MAPS — Proje İlerleme Kaydı

- [x] Ortam doğrulaması (OpenJDK 21, Android SDK 34/35/36, Gradle 8.8, Google Maven Central aynası, ağ erişimi)
- [x] Açık kaynak harita/rota/trafik teknolojileri ve 2026 lisans/kota analizi
- [x] Yerel Android projesi (`com.odaq.maps`) kurulumu, RSA-4096 release keystore ve adaptive launcher ikonu
- [x] Room SQLite yerel veritabanı ve Android Keystore AES-256 şifreli tercihler
- [x] Nominatim + Overpass + Koordinat + Yerel Çevrim Dışı arama motoru
- [x] Valhalla (`tr-TR` / `en-US`) + TomTom Traffic Routing + On-device A* Çevrim Dışı rota motoru
- [x] TomTom Canlı Trafik akış karoları, olaylar (kaza/yol çalışması/kapanma), 3 dk önbellek ve günlük kota koruması
- [x] MapLibre Native 11.13.5 3B/2B/Uydu harita kanvası, parlamasız mat ODAQ mavisi rota ve ODAQ geometrik halka kullanıcı imleci
- [x] Saf Android GPS takipçisi, Türkçe/İngilizce TTS ses motoru, ekran kapalı/arka plan Foreground Service, ana ekran widget'ı ve SHA-256 doğrulamalı güncelleme yöneticisi
- [x] Tek elle telefon + bağımsız yan panelli tablet/katlanabilir/DeX Liquid Glass Jetpack Compose arayüzü
- [x] Birim testleri (6/6 geçti), R8 release APK derlemesi ve `apksigner` v2/v3 imza doğrulaması (`49.6 MB`)
- [x] Ankara, İstanbul ve İzmir canlı veri/rota API testleri
- [x] Resmî ürün ve doğrudan APK indirme internet sitesi (`website/`) + `api/update.json` + görsel/indirme doğrulaması
