# ODAQ MAPS — Yeni Nesil Android Navigasyon

**ODAQ MAPS** (`com.odaq.maps`), günlük hayatta Google Play Store zorunluluğu olmadan doğrudan kurulup kullanılabilen, gizlilik odaklı, açık kaynak harita altyapılı yerel Android telefon ve tablet navigasyon uygulamasıdır.

- **Resmî İndirme Sitesi:** https://designemin.github.io/odaq-maps/
- **Doğrudan İmzalı APK (v1.0.0):** https://github.com/DesignEmin/odaq-maps/releases/download/v1.0.0/ODAQ-Maps-v1.0.0-release.apk
- **Güncelleme Manifestosu:** https://designemin.github.io/odaq-maps/api/update.json

## Özellikler
- **3B Harita & Uydu:** MapLibre Native Android SDK 11.13.5, OpenFreeMap vektör karoları, 3B binalar, EOxCloudless Sentinel-2 uydu görünümü, açık/koyu/otomatik gece modu, 60/90/120 Hz akıcılık.
- **Canlı Trafik:** Türkiye (`TR/TUR`) kapsamlı TomTom Traffic Flow & Incidents + Traffic-Aware Routing entegrasyonu (günlük ücretsiz kota korumalı, ücretli plana otomatik geçmez, sahte veri içermez).
- **Türkçe Sesli Navigasyon:** Valhalla (`tr-TR` / `en-US`) + TomTom + cihaz içi A* çevrim dışı rota motoru; araç/yaya/bisiklet, otoyol/ücretli yol/feribot kaçınma, çok duraklı rota, otomatik yeniden hesaplama, ekran kapalıyken arka plan sesli yönlendirme.
- **Çevrim Dışı Türkiye Haritaları:** Şehir ve bölge bazında vektör harita, yerel OSM arama dizini ve çevrim dışı A* yol ağı indirme.
- **Telefon, Tablet & Samsung DeX:** Tek elle telefon arayüzü + geniş ekranlarda bağımsız yan panelli Liquid Glass tasarım, ana ekran widget'ı, park yeri kaydetme, yerel yolculuk istatistikleri.

## Proje Yapısı
- `android/` — Yerel Kotlin + Jetpack Compose + MapLibre Android uygulaması (`com.odaq.maps`)
- `website/` — Resmî ürün ve doğrudan APK indirme internet sitesi
- `docs/` — [Mimari](docs/ARCHITECTURE.md), [Lisans & Maliyetler](docs/LICENSES_AND_COSTS.md), [Test Raporu](docs/TEST_REPORT.md), [Bilinen Sınırlamalar](docs/KNOWN_LIMITATIONS.md)
