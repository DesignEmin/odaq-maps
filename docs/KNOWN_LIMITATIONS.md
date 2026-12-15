# ODAQ MAPS — Bilinen Sınırlamalar ve Şeffaf Durum Raporu

1. **ODAQ Logo ve Onaylı Navigasyon Referans Görseli:**
   - İstek metninde bahsedilen harici logo / navigasyon referans görseli dosyaları sohbet ekinde veya `/home/antigravity/upload` dizininde bulunmadığından, bölüm 2 ve 7'deki teknik tanımlara (geometrik halka + mat ODAQ mavisi odak noktası, siyah/grafit/kırık beyaz Liquid Glass, parlamasız mat mavi rota) birebir sadık özgün vektör ikon ve arayüz üretilmiştir. Gerçek SVG/PNG logo dosyası yüklendiğinde `ic_launcher_foreground.xml` ve `OdaqBrandMark` saniyeler içinde güncellenebilir.

2. **Canlı Trafik için Ücretsiz TomTom API Anahtarı Gereksinimi:**
   - Sahte veya simüle edilmiş trafik verisi kesinlikle üretilmemiştir.
   - Gerçek Türkiye canlı trafik akışı, kaza/yol çalışması/kapanma olayları ve trafiğe göre en hızlı rota için kullanıcının `developer.tomtom.com` üzerinden (kredi kartı gerektirmeden) alacağı ücretsiz API anahtarını uygulama içi **Ayarlar → TomTom Ücretsiz API Anahtarı** alanına girmesi gerekir. Anahtar şifreli olarak cihazda saklanır; kota dolduğunda ücretli plana geçilmez ve temel Valhalla navigasyonu kesintisiz devam eder.

3. **Gerçek Android Cihazda Test Edilemeyen Donanım Özellikleri:**
   - Bu bulut Linux derleme ortamında fiziksel Android telefon/tablet, gerçek GPS uydusu, araç içi Android Auto ünitesi ve Samsung DeX harici monitör bulunmadığından:
     - Canlı GPS uydu sinyaliyle saha sürüşü,
     - Ekran kapalıyken uzun süreli pil tüketimi ölçümü,
     - Cihaz hoparlöründen gerçek Türkçe TTS ses çıkışı ve Bluetooth araç sesi odaklanması,
     - Samsung DeX ve katlanabilir fiziksel ekran menteşe geçişleri
     gerçek donanımda doğrulanmalıdır. Tüm derleme, R8 minifikasyonu, APK imzalama (`apksigner`), JUnit birim testleri, canlı Türkiye API sorguları ve web indirme akışı bu ortamda doğrudan doğrulanmıştır.

4. **Android Auto Araç İçi Projeksiyonu:**
   - Google'ın Android Auto güvenlik politikaları gereği Google Play Store dışı doğrudan APK dağıtımlarında araç içi projeksiyon yalnızca Android Auto Geliştirici Modu etkin cihazlarda test edilebilir; Play Store otomotiv onayı olmadan son kullanıcı araç ekranlarında otomatik görünmez.

5. **Resmî İnternet Sitesinin Harici HTTPS Hosting Yayını:**
   - Bu konuşmada bağlı harici GitHub / Cloudflare / Netlify eklentisi bulunmadığından web sitesi ve imzalı APK dosyası `/home/antigravity/odaq-maps/website/` altında yayına %100 hazır statik paket olarak hazırlanmış ve yerel HTTP önizleme sunucusunda test edilmiştir. Kullanıcı GitHub eklentisini bağladığında doğrudan ücretsiz HTTPS GitHub Pages adresinde yayınlanabilir.
