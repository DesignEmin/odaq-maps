# ODAQ MAPS — Bilinen Sınırlamalar ve Şeffaf Durum Raporu

**Son Güncelleme:** 2026-12-15 (`v2.0.0`, `versionCode: 20000`)

1. **Android `SurfaceView` Üzerinde Gerçek Zamanlı Arka Plan Bulanıklığı (Backdrop Blur):**
   - MapLibre Native harita motoru Android'de donanım hızlandırmalı `SurfaceView` kullanır. Android `RenderEffect.createBlurEffect()` yalnızca aynı View hiyerarşisindeki pikselleri bulanıklaştırabildiğinden `SurfaceView` üzerindeki Compose yüzeylerinde gerçek zamanlı canlı harita bulanıklığı teknik olarak çalışmaz (veya `TextureView`'a zorlamak 60/120 Hz harita performansını ve pil ömrünü ciddi biçimde düşürür).
   - Bu nedenle ODAQ MAPS 2.0'da yüksek opaklıklı (%90–%96) çok katmanlı buzlu cam (Liquid Glass) gradyanlar, ince kenar çizgileri ve doğal gölgeler kullanılarak hem okunabilirlik (arka harita yazılarının karışmaması) hem de 60/90/120 Hz akıcılık korunmuştur.

2. **Fiziksel Cihazda Doğrulanması Gereken Donanım ve Sistem Özellikleri:**
   - Bulut Linux derleme ortamında fiziksel Android/Samsung cihazı bulunmadığından aşağıdaki özellikler kod ve birim testi düzeyinde uygulanmış ancak gerçek donanımda saha testi yapılmamıştır:
     - Canlı GPS uydu sinyaliyle araç içi sürüş ve otomatik yeniden rota hesaplama saha testi,
     - Samsung One UI temalı / monokrom ana ekran uygulama simgesi görünümü,
     - Samsung Now Bar / Android 16 Live Updates (`setRequestPromotedOngoing`) kilit ekranı kartı görünümü,
     - Ekran kapalıyken uzun süreli pil tüketimi ve Bluetooth araç hoparlörü TTS ses odaklanması,
     - Samsung DeX ve katlanabilir fiziksel ekran menteşe geçişleri.

3. **Canlı Trafik ve Sunucu Taraflı TomTom Proxy Kurulumu:**
   - Sahte veya simüle edilmiş trafik, puan, yorum veya çalışma saati verisi kesinlikle üretilmez.
   - Normal kullanıcı uygulamasında API anahtarı girişi bulunmaz; canlı trafik verisi `backend/` sunucu proxy'si üzerinden ODAQ ADMIN paneline girilen ücretsiz TomTom API anahtarı ile sağlanır. Proxy dağıtımı yapılmadığında veya ücretsiz kota dolduğunda ücretli plana otomatik geçilmez; temel harita, arama ve Valhalla navigasyonu kesintisiz çalışmaya devam eder.

4. **Android Auto Araç İçi Projeksiyonu:**
   - Google'ın Android Auto güvenlik politikaları gereği Google Play Store dışı doğrudan APK dağıtımlarında araç içi projeksiyon yalnızca Android Auto Geliştirici Modu etkin cihazlarda test edilebilir; Play Store otomotiv onayı olmadan son kullanıcı araç ekranlarında otomatik görünmez.
