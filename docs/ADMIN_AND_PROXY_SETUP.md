# ODAQ ADMIN & Güvenli TomTom Orbis Proxy Kurulum Kılavuzu

## 1. Mimari ve Maliyet Özeti ($0/ay Ücretsiz Katman)

| Bileşen | Adres / Konum | Maliyet | Güvenlik |
|---|---|---|---|
| **Resmî İndirme Sitesi (Normal Kullanıcılar)** | `https://designemin.github.io/odaq-maps/` | $0 (GitHub Pages HTTPS) | Admin linki ve API anahtarı içermez |
| **ODAQ ADMIN Paneli (Yalnızca Sahip)** | `https://designemin.github.io/odaq-maps/admin/` | $0 (GitHub Pages HTTPS, `noindex`) | Sunucu taraflı PBKDF2 + TOTP 2FA + HMAC oturum |
| **TomTom Orbis API Proxy Sunucusu** | `backend/` → Cloudflare Workers (`odaq-maps-api.<hesabiniz>.workers.dev`) | **$0/ay** (100.000 istek/gün + KV ücretsiz, kredi kartı gerekmez) | AES-256-GCM şifreli anahtar kasası, kota ve hız sınırı |
| **TomTom Orbis Maps API** | `developer.tomtom.com` | **$0/ay** (Ücretsiz geliştirici katmanı; 50/75/90/100% kota koruması, ücretli geçiş kapalı) | Anahtar yalnızca sunucuda saklanır, APK'ya gömülmez |

## 2. Cloudflare Workers Ücretsiz Proxy Yayını (3 Dakika — Tek Seferlik)

Bilgisayarınızda Node.js varsa `backend/` dizininde şu 4 komutu çalıştırmanız yeterlidir:

```bash
cd backend
npx wrangler login
npx wrangler kv namespace create ODAQ_KV
# Çıkan KV id değerini backend/wrangler.toml içindeki id alanına yapıştırın
```

Ardından gizli yönetici ve şifreleme anahtarlarını güvenli Cloudflare Secret olarak tanımlayın:

```bash
npx wrangler secret put MASTER_ENCRYPTION_KEY   # Rastgele en az 32 karakter
npx wrangler secret put SESSION_SECRET          # Rastgele en az 32 karakter
npx wrangler secret put ADMIN_USERNAME          # Örn: odaq_owner
npx wrangler secret put ADMIN_INITIAL_PASSWORD  # Güçlü yönetici şifreniz (12+ karakter)
npx wrangler secret put ADMIN_TOTP_SECRET       # 32 karakterlik Base32 (Google Authenticator için)
npx wrangler deploy
```

> **Alternatif (Kendi VPS / Sunucunuz):** `node backend/server.mjs` komutu sıfır dış bağımlılıkla doğrudan Node.js 22 üzerinde çalışır.

## 3. TomTom API Anahtarını Güvenli Şekilde Ekleme (Uygulama Güncellemeden!)

1. `https://designemin.github.io/odaq-maps/admin/` adresini telefon, tablet veya bilgisayarınızdan açın.
2. Proxy sunucu adresinizi, yönetici kullanıcı adı + şifrenizi ve Authenticator uygulamanızdaki 6 haneli **2FA kodunu** girin.
3. **TomTom Orbis API Anahtarı & Bağlantı Testi** kartına `developer.tomtom.com` anahtarınızı yapıştırıp **Kaydet / Değiştir**'e basın.
4. **Canlı Bağlantı Testi (Ankara)** butonuna basarak TomTom Orbis, OpenFreeMap ve Valhalla bağlantılarını anlık doğrulayın.
5. Tüm kullanıcıların kurulu ODAQ MAPS uygulamaları **yeniden indirme veya güncelleme gerekmeden** bir sonraki istekte yeni TomTom Orbis canlı trafik, akıllı rota ve genişletilmiş Türkiye işletme/sanayi aramasını kullanmaya başlar!
