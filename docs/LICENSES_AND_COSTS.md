# ODAQ MAPS — Lisanslar, Kotalar ve Maliyet Şeffaflığı

## 1. Sıfır Zorunlu Aylık Maliyet Özeti

ODAQ MAPS'in temel harita, 3B görünüm, arama, çevrim dışı Türkiye paketleri, sesli GPS navigasyonu ve güncelleme sistemi **aylık $0** maliyetle çalışacak şekilde tasarlanmıştır.

| Hizmet | Sağlayıcı | Lisans | 2026 Ücretsiz Kullanım / Kota | Türkiye Kapsamı | Maliyet / Ölçek Notu |
|---|---|---|---|---|---|
| **Harita Render SDK** | MapLibre Native Android 11.13.5 | BSD-2-Clause | Sınırsız, API anahtarsız | Dünya + Türkiye | $0 |
| **Vektör Harita Karoları** | OpenFreeMap (OSM verisi) | ODbL 1.0 + OpenFreeMap ToS | Ticari kullanım serbest; çevrim dışı indirme paket başına ≤3.000 karo / 50 MB | Dünya + Türkiye | $0 (Çok yüksek kullanıcı trafiğinde kendi VPS'te OpenFreeMap/PMTiles barındırılabilir: ~€15–30/ay) |
| **Uydu Görüntüsü** | EOxCloudless Sentinel-2 | CC BY 4.0 (kişisel/standart atıf) | Ücretsiz genel WMTS uç noktası | Dünya + Türkiye | Yüksek hacimli ticari dağıtımda EOX Commercial Attribution lisansı değerlendirilmelidir |
| **Temel Rota Motoru** | Valhalla (FOSSGIS) | MIT | Ücretsiz açık sunucu (adil kullanım) | Dünya + Türkiye | $0 (Ticari ölçekte kendi Türkiye Valhalla sunucusu ~€10–20/ay VPS'te barındırılabilir) |
| **Adres & İşletme Arama** | Nominatim & Overpass (OSM) | ODbL 1.0 | 1 istek/sn adil kullanım + yerel önbellek | Dünya + Türkiye | $0 (Yüksek kullanıcı sayısında kendi Nominatim/Photon sunucusu önerilir) |
| **Canlı Trafik & Trafikli Rota** | **TomTom Traffic & Routing API** | TomTom Developer Terms | Ücretsiz geliştirici katmanı (kredi kartı gerekmez; mevcut planlara göre günlük 2.500 istek / 50.000 karo veya aylık 20.000–200.000 işlem). ODAQ MAPS günlük sert kota koruması uygular ve **asla ücretli plana otomatik geçmez**. | **Tam Türkiye (`TR/TUR`) kapsamı doğrulandı** | Kişisel kullanım: **$0**. Binlerce aktif kullanıcıya çıkıldığında TomTom Pay-as-you-go (~€0.75 / 1.000 işlem) veya HERE Base Plan (30.000/ay ücretsiz) gerekir. |

## 2. Ücretsiz Olarak Sınırsız Sağlanamayan Özellikler (Açık Beyan)

1. **Sınırsız Küresel Canlı Trafik:** Gerçek zamanlı yüzer araç (FCD) trafik verisi (TomTom, HERE, Google) tüm dünyada ticari olarak üretilir; tamamen ücretsiz, anahtarsız ve sınırsız küresel canlı trafik API'si mevcut değildir. Bu nedenle ODAQ MAPS, **kredi kartı gerektirmeyen ücretsiz TomTom geliştirici anahtarını** destekler, agresif önbellekleme + kota koruması yapar ve kota dolduğunda ya da anahtar girilmediğinde temel Valhalla/Çevrim Dışı navigasyonu kesintisiz sürdürür.
2. **Yüksek Çözünürlüklü (15 cm) Ticari Uydu Görüntüsü:** Açık Sentinel-2 (EOxCloudless) 10m çözünürlüktedir; sokak seviyesi ticari hava fotoğrafçılığı ücretsiz değildir.
3. **Android Auto Araç İçi Projeksiyonu:** Google politikaları gereği Google Play Store otomotiv inceleme onayı gerektirir; Play Store dışı doğrudan APK dağıtımında son kullanıcı cihazlarında varsayılan olarak aktifleşmez.
