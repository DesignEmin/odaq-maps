# ODAQ MAPS — Proje İlerleme Kaydı

- [x] **v1.0.0:** İlk kararlı yerel Android uygulaması (`com.odaq.maps`), MapLibre Native 3B harita, OpenFreeMap, EOxCloudless uydu, Valhalla Türkçe sesli navigasyon, çevrim dışı Türkiye paketleri, telefon/tablet/DeX arayüzü, ana ekran widget'ı, SHA-256 doğrulamalı güncelleme sistemi ve resmî indirme sitesi.
- [x] **v1.0.1:** Klavye üstü sabitlenen arama deneyimi (`imePadding`), 5 katmanlı paralel Türkiye araması (ArcGIS Suggest+Resolve, Photon, Nominatim TR, Overpass), tam ekran çentik/cutout uyumu ve çakışmasız pusula yerleşimi.
- [x] **v1.1.0 — TomTom Orbis Proxy & ODAQ ADMIN:**
  - [x] Sunucu taraflı güvenli TomTom Orbis API Proxy (`backend/src/core.mjs`, Cloudflare Workers `worker.js` + Node.js `server.mjs`)
  - [x] AES-256-GCM sunucu anahtar kasası, PBKDF2-SHA256 + RFC 6238 TOTP 2FA yönetici girişi, HMAC oturum belirteci, brute-force koruması
  - [x] Ücretsiz kota koruması (%50 / %75 / %90 / %100 otomatik uyarı, ücretli geçiş kapalı, cihaz/IP hız sınırlama)
  - [x] Normal kullanıcı uygulamasından tüm API anahtarı / geliştirici ayarları kaldırıldı (`OdaqProxyClient` ile sıfır yapılandırma deneyimi)
  - [x] Normal indirme sitesinden tamamen ayrı, şifreli **ODAQ ADMIN** paneli (`website/admin/`)
  - [x] 8/8 güvenlik, 2FA, anahtar rotasyonu, bakım modu ve kota koruma testi geçti
