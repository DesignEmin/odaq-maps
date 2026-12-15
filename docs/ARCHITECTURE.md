# ODAQ MAPS — Sistem Mimarisi ve Teknik Kararlar

**Ürün:** ODAQ MAPS  
**Paket Adı:** `com.odaq.maps`  
**Platform:** Android 8.0+ (API 26–35) Telefon, Tablet, Katlanabilir Ekran & Samsung DeX  
**Dağıtım:** Resmî web sitesi üzerinden doğrudan imzalı APK (Google Play Store / GMS zorunluluğu yok)

## 1. Teknoloji Seçimi ve Değerlendirme Matrisi

| Bileşen | Seçilen Teknoloji | Değerlendirilen Alternatifler | Seçim Gerekçesi |
|---|---|---|---|
| **Harita Motoru** | **MapLibre Native Android SDK 11.13.5 (OpenGL ES)** | Organic Maps C++ motoru, Google Maps SDK | BSD-2-Clause açık kaynak, 60/90/120 Hz donanım hızlandırmalı vektör render, gerçek `fill-extrusion` 3B binalar, yerleşik `OfflineManager`, sıfır lisans/API maliyeti. |
| **Vektör Harita Karoları** | **OpenFreeMap** (`tiles.openfreemap.org/planet`, OpenMapTiles) | MapTiler, Mapbox, Organic Maps sunucuları | Açık veri (OpenStreetMap ODbL 1.0), ticari kullanıma açık, API anahtarı gerektirmez; Organic Maps sunucuları kesinlikle izinsiz kullanılmaz. Çevrim dışı paketler OpenFreeMap ToS sınırlarına (≤3.000 karo / 50 MB) uyar. |
| **Uydu Katmanı** | **EOxCloudless Sentinel-2** (`tiles.maps.eox.at`) | Google Satellite (kapalı lisans) | Açık CC BY 4.0 atıflı küresel bulutsuz uydu mozaiği; ticari ölçekte EOX ticari lisansı gereksinimi şeffafça belgelenmiştir. |
| **Rota ve Türkçe Sesli Yönlendirme** | **Valhalla** (`valhalla1.openstreetmap.de/route`, MIT) + **TomTom Routing API** (canlı trafik aktifken) + **ODAQ Offline A\*** | GraphHopper, OSRM | Valhalla yerel ve doğal Türkçe (`tr-TR`) adım adım + sesli TTS cümleleri, döner kavşak çıkışı, çok duraklı rota, otoyol/ücretli yol/feribot kaçınma ve alternatif rotaları ücretsiz sunar; gerektiğinde kendi sunucumuza taşınabilir. |
| **Canlı Trafik (Zorunlu)** | **TomTom Traffic API** (Flow Tiles v4, Incidents v5, Traffic Routing v1) | HERE (aylık kota daha sınırlı), sahte simülasyon (yasak) | Türkiye (`TR/TUR`) tam kapsamı 2026 itibarıyla doğrulandı. Kredi kartı gerektirmeyen ücretsiz geliştirici kotası, 3 dk önbellek ve günlük sert kota koruması ile ücretli geçiş engellenir. |
| **Adres & İşletme Arama** | **Nominatim** (`extratags=1`) + **Overpass** (`overpass.private.coffee` / `overpass-api.de`) + **Room Yerel Çevrim Dışı Dizin** | Google Places (ücretli) | Sıfır veri uydurma. Gerçek OSM `opening_hours`, `phone`, `website` etiketleri. |
| **GPS Takip** | **Saf Android `LocationManager`** (`GPS_PROVIDER` + `FUSED_PROVIDER` + `NETWORK_PROVIDER`) | Google Play Services FusedLocationProvider | Google Play Hizmetleri olmayan cihazlarda ve tüm Android telefon/tabletlerde bağımsız çalışır. |
| **Arayüz** | **Kotlin 2.0 + Jetpack Compose + Material 3 + Liquid Glass** | XML Views, WebView/PWA | Doğal Android performansı, 60/90/120 Hz akıcılık, tek elle telefon + bağımsız yan panelli tablet/DeX uyumu. |

## 2. Modül Yapısı (`android/app/src/main/java/com/odaq/maps/`)

- `data/model/Models.kt` — Konum, rota, manevra, şerit, canlı trafik, çevrim dışı bölge ve güncelleme veri modelleri.
- `data/local/` — Room SQLite veritabanı (`SavedPlaceEntity`, `RecentSearchEntity`, `FavoriteRouteEntity`, `LocationHistoryEntity`, `TripStatEntity`, `OfflinePoiEntity`, `OfflineRegionMetaEntity`) ve Android Keystore destekli AES-256 `OdaqPreferences`.
- `data/remote/` — `SearchRepository`, `RoutingRepository`, `TrafficRepository`.
- `data/offline/` — `OfflineMapManager` (MapLibre Native karo + OSM POI + OSM yol ağı indirici) ve `OfflineRouterEngine` (cihaz içi A* rota motoru).
- `map/` — `OdaqMapStyleBuilder` (ODAQ Açık/Koyu 3B/2B/Uydu stilleri) ve `OdaqMapCanvas` (mat ODAQ mavisi `#1F6FEB` rota, parlamasız/neonsuz, ODAQ geometrik halka kullanıcı imleci).
- `navigation/` — `LocationTracker`, `VoiceNavigator` (Türkçe/İngilizce TTS), `NavigationForegroundService` (ekran kapalı & arka plan navigasyon).
- `ui/` — `OdaqViewModel`, `OdaqTheme` (Liquid Glass bileşenleri), `ActiveNavigationHud`, `Panels`, adaptif `OdaqMapsScreen`.
- `widget/` — `OdaqQuickNavWidget` (Ev, İş, Park, Arama ana ekran widget'ı).
- `update/` — `AppUpdateManager` (HTTPS manifest + SHA-256 doğrulama + standart Android kurulum akışı).
