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
- [x] **v2.0.0 — Premium UI/UX 2.0 & Nihai Tasarım:**
  - [x] Onaylanmış ODAQ MAPS simgesi değiştirilmeden tüm mipmap yoğunluklarına, Android Adaptive Icon + Samsung One UI monokrom katmanına, açılış ekranına ve resmî web sitesine entegre edildi
  - [x] Liquid Glass tasarım sistemi (yüksek kontrastlı buzlu cam yüzeyler, sıfır mor/neon), Otomatik / Gündüz / Gece / AMOLED temaları ve km / mil birim desteği
  - [x] Yeniden tasarlanan 3 kademeli sürüklenebilir ana ekran alt paneli (`COLLAPSED` / `HALF` / `EXPANDED`), "Nereye gidiyoruz?" araması ve kompakt sağ kontrol grubu
  - [x] Yenilenmiş ODAQ 2.0 harita stili (yol kenarlıkları, sanayi/orman alanları, 2B taban + 3B bina ekstrüzyonları, tipografik etiket hiyerarşisi)
  - [x] Onaylanan navigasyon ekranına birebir uyumlu aktif navigasyon arayüzü (üst bar, `#055BFF` dönüş karesi, kesikli şerit kapsülü, yol adı hapı, hız sınırı + hız göstergesi, mat kobalt rota, alt ETA kartı)
  - [x] İlk açılış konum izni gerekçe kartı, OpenStreetMap `opening_hours` açık/kapalı ayrıştırıcısı, çok duraklı rota sıralama/kaldırma, kilit ekranı / Live Updates uyumlu navigasyon bildirimi ve yenilenmiş widget
  - [x] İmzalı `ODAQ-Maps-v2.0.0-release.apk` (`versionCode: 20000`, `50.4 MB`), 9/9 Android birim testi, 8/8 backend güvenlik testi, DEX gizli anahtar taraması (`CLEAN_ZERO_KEYS_IN_APK`) ve güncellenmiş resmî indirme sitesi
