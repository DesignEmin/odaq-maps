# ODAQ MAPS — Yeni Nesil Android Navigasyon

**ODAQ MAPS** (`com.odaq.maps`), günlük hayatta Google Play Store zorunluluğu olmadan doğrudan kurulup kullanılabilen, gizlilik odaklı, açık kaynak harita altyapılı yerel Android telefon ve tablet navigasyon uygulamasıdır.

- **Resmî İndirme Sitesi:** https://designemin.github.io/odaq-maps/
- **Doğrudan İmzalı APK (v3.3.0):** https://github.com/DesignEmin/odaq-maps/releases/download/v3.3.0/ODAQ-Maps-v3.3.0-release.apk
- **Güncelleme Manifestosu:** https://designemin.github.io/odaq-maps/api/update.json

## Özellikler
- **3B Harita & Uydu:** MapLibre Native Android SDK 11.13.5, OpenFreeMap vektör karoları, okunaklı 3B binalar, EOxCloudless Sentinel-2 uydu görünümü, açık/koyu/AMOLED/otomatik temalar, 60/90/120 Hz akıcılık ve pil tasarrufu FPS sınırlaması.
- **Canlı Trafik:** Türkiye (`TR/TUR`) kapsamlı sunucu proxy’li TomTom Orbis Traffic Flow & Incidents + Traffic-Aware Routing entegrasyonu (istemcide sıfır API anahtarı, kota korumalı, harita trafik rengi ile rota trafik hesabı bağımsız).
- **Türkçe Sesli Navigasyon:** Valhalla (`tr-TR` / `en-US`) + TomTom Orbis + mod/tek-yön/dönüş-kısıtı destekli cihaz içi A* çevrim dışı rota motoru; araç/yaya/bisiklet, otoyol/ücretli yol/feribot kaçınma, ziyaret takibine sahip çok duraklı rota, kararlı ETA, yol üzeri manevra mesafesi ve uygulama kapsamlı arka plan oturumu.
- **Doğrulanmış Çevrim Dışı Türkiye Haritaları:** Şehir bazında bileşen doğrulamalı (karo + Türkçe katlanmış arama dizini + yol ağı) paketler; Türkiye Genel paketi harita görünümü + arama olarak açıkça işaretlenir.
- **Gizlilik ve Veri Yönetimi:** Varsayılan kapalı yerel konum geçmişi, varsayılan kapalı anonim cihaz sayımı, bulut yedekleme dışlaması, ayrı Geçmişi Temizle ve Tam Sıfırlama seçenekleri.
- **Telefon, Tablet & Samsung DeX:** Tek elle telefon arayüzü + geniş ekranlarda bağımsız yan panelli tasarım, ölçümlü dinamik kamera dolgusu, ana ekran widget'ı, GPS/elle park yeri kaydetme ve yerel yolculuk istatistikleri.

## Proje Yapısı
- `android/` — Yerel Kotlin + Jetpack Compose + MapLibre Android uygulaması (`com.odaq.maps`)
- `backend/` — Sunucu tarafı TomTom Orbis / Google Places proxy, kota yönetimi ve yönetici API’si
- `website/` — Resmî ürün indirme sitesi ve ayrı `website/admin/` yönetici paneli
- `docs/` — [Mimari](docs/ARCHITECTURE.md), [Lisans & Maliyetler](docs/LICENSES_AND_COSTS.md), [Test Raporu](docs/TEST_REPORT.md), [Bilinen Sınırlamalar](docs/KNOWN_LIMITATIONS.md)
