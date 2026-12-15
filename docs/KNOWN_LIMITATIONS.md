# ODAQ MAPS — Bilinen Sınırlar (`v3.3.0`)

Bu belge, `v3.3.0` (`versionCode 30300`) sürümündeki gerçek platform, veri sağlayıcısı ve ortam sınırlarını açıkça listeler.

---

## 1. Test ve Doğrulama Ortamı Sınırları

- **Fiziksel Cihaz & Emülatör Yokluğu:** `v3.3.0` bulut Linux VM ortamında derlenmiş ve birim/entegrasyon/migrasyon/imza testlerinden geçirilmiştir. `/dev/kvm` ve fiziksel cihaz (Samsung S25 FE dahil) bulunmadığı için gerçek yol GPS sürüşü, cihaz üstü `v3.2.0 → v3.3.0` kurulumu, TalkBack el ile kontrolü, araç içi Bluetooth ses odağı ve pil tüketimi ölçümleri henüz fiziksel cihazda tamamlanmamıştır.
- **Canlı Ekran Görüntüleri:** Emülatör veya telefon bağlı olmadığı için `v3.3.0` arayüzünün canlı Android ekran görüntüleri bu ortamda alınamamıştır.

---

## 2. Sağlayıcı Verisi ve Çevrim Dışı Altyapı Sınırları

- **Gerçek Şerit ve Hız Sınırı Kapsamı (F01, F02):** `v3.3.0`, şerit veya hız sınırı verisini artık asla tahmin etmez. OpenStreetMap/Valhalla FOSSGIS veya TomTom yanıtında ilgili yol kesimi için şerit (`turn:lanes`) veya yasal hız sınırı (`maxspeed`) verisi bulunmuyorsa ilgili kapsül/rozet gizlenir ve hız aşım uyarısı tetiklenmez.
- **Çevrim Dışı Bölge Kapsamı (F08, F09):**
  - `turkiye_genel` paketi yalnızca genel harita karoları içindir; rota ağı indirmez (`supportsOfflineRouting = false`) ve kullanıcı arayüzünde açıkça "Yalnızca harita (çevrim dışı rota yok)" olarak etiketlenir.
  - Şehir paketleri (Ankara, İstanbul, İzmir, Antalya, Bursa, Adana, Konya, Trabzon) belirlenen büyükşehir sınır kutuları (bbox) içinde Overpass API üzerinden indirilen OSM yol ağı, tek yön, dönüş kısıtı ve POI dizinini kullanır. Sınır kutusu dışındaki veya komşu indirili olmayan şehirler arasındaki uzun mesafe çevrim dışı rotalar ağ bağlantısı gerektirir; başlangıç/hedef yol ağından 500 m'den uzaksa uygulama sahte düz çizgi üretmez, açık hata mesajı verir.
  - Büyük şehirlerin yol grafikleri Overpass API hız sınırlarına ve cihaz hafızasına tabidir; çok yoğun saatlerde Overpass hız kısıtına takılan indirmeler kısmi tamamlanmaz, atomik aşama iptal edilerek eski geçerli paket korunur ve yeniden deneme sunulur. İleride ücretsiz statik CDN üzerinde önceden derlenmiş GraphHopper/Valhalla rota paketlerine geçiş daha büyük bölge kapsamı sağlar.
- **Rota Üzerinde Arama Ek Süresi (F18):** Aday POI'ler yalnızca ileri rota koridoruna göre filtrelenip erişilebilir mesafeye göre sıralanır; sağlayıcıdan gerçek zamanlı sapma süresi dönmediğinde ek süre uydurulmaz, yalnızca gerçek uzaklık/yakınlık bilgisi ("Yakındaki yerler" veya koridor uzaklığı) sunulur.

---

## 3. Android Platform ve Donanım Sınırları

- **Arka Plan ve Süreç Yaşam Döngüsü (F21):** Aktif yolculuk `NavigationSessionController` ve `NavigationForegroundService` üzerinden diske yazılır; ekran kilidi, arka plana geçiş ve Activity yeniden oluşmasında korunur. Ancak Android sisteminin kullanıcı tarafından yapılan **Force Stop** (Durmaya Zorla) işlemi veya OEM'lerin agresif pil kısıtlamaları (Samsung Uyku Modu / Doze) işletim sistemi tarafından zorunlu olarak servisi sonlandırır ve aşılamaz; uygulama yeniden açıldığında kalıcı anlık görüntüden toparlanmayı dener.
- **Gerçek Zamanlı Harita Bulanıklığı (Liquid Glass):** MapLibre Native harita yüzeyi `SurfaceView` (OpenGL/Vulkan) kullandığından, Android 12+ `RenderEffect` harita arkasını doğrudan bulanıklaştıramaz. Bunun yerine harita yazılarının panel arkasında görüntü kirliliği oluşturmasını önleyen yüksek kontrastlı yarı saydam buzlu cam yüzeyler ve ince kenar vurguları kullanılmıştır.
- **Android Auto:** Google Play Store otomotiv incelemesi olmadan doğrudan imzalı APK kurulumlarında Android Auto projeksiyonu yalnızca Android Auto Geliştirici Ayarları altındaki "Bilinmeyen kaynaklar" seçeneği ile test edilebilir.
- **Türkçe TTS Ses Paketi:** Cihazda Türkçe metin-okuma (TTS) verisi yüklü değilse uygulama sesli yönlendirme üretmek yerine durumu bildirip Android TTS veri yükleme ekranına yönlendirir; sistem TTS motoru kurulumu kullanıcıya aittir.
- **Pusula Sensörü:** Manyetometre/rotasyon sensörü bulunmayan cihazlarda veya dururken güvenilir pusula okuması yokken uygulama sahte kuzey yönü üretmez; yalnızca hareket hâlinde GPS kursunu (≥ 5 km/sa) kullanır.
