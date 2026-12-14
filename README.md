# Canlı TV

Android TV için basit, reklamsız bir canlı yayın oynatıcı. Türk kanallarının **herkese açık, ücretsiz** internet yayınlarını tek listede, kumandayla rahat kullanılacak şekilde gösterir.

## Özellikler

- **Otomatik kanal listesi:** Açık kaynak [iptv-org](https://github.com/iptv-org/iptv) projesinin herkese açık Türkiye listesini indirir. Uygulamanın içinde hiçbir yayın adresi yoktur.
- **Çalışmayan linkleri eler:** Her yayın linkini tek tek dener, yalnızca çalışanları gösterir.
- **Arka planda güncellenir:** Açılışta ve her 6 saatte bir yeniden tarar; yeni çalışan kanalları ekler, kapananları çıkarır.
- **TKGS'ye benzer sıra:** Ulusal kanallar bilinen numaralarında (1 TRT 1, 2 ATV, 3 Kanal D…), diğerleri alfabetik.
- **Kategoriler:** Tümü, Genel, Haber, Spor, Çocuk, Müzik…
- **Ücretli kanal yok:** Şifreli/ücretli paket kanalları (beIN, Tivibu, S Sport, Exxen, Digiturk, D-Smart vb.) bilerek engellenir.

## Kurulum

1. [Sürümler (Releases)](../../releases) sayfasından son `Canli-TV.apk` dosyasını indirin.
2. Android TV'de **Ayarlar → Cihaz Tercihleri → Güvenlik ve kısıtlamalar → Bilinmeyen kaynaklar** bölümünden, APK'yı açacağınız uygulamaya izin verin.
3. APK'yı USB bellek ya da "Send Files to TV" gibi bir uygulamayla TV'ye aktarıp açın.

İlk açılışta kanallar taranır: ilk kanal birkaç saniyede açılır, tam tarama bir dakika kadar sürebilir.

## Kumanda

| Tuş | İşlev |
|---|---|
| OK / Sol | Kanal listesini aç |
| Liste açıkken Sağ / Sol | Kategori değiştir |
| Yukarı / Aşağı, CH+ / CH− | Kanal değiştir |
| Rakamlar | Numarayla kanala geç |
| Bilgi / Sağ | Kanal bilgisini göster |
| Geri | Listeyi kapat |

## Bilinmesi gerekenler

- Bu uygulama **hiçbir yayını barındırmaz ve yeniden dağıtmaz.** Kanalların kendi sunucularında herkese açık sundukları yayın adreslerini iptv-org'un listesinden alıp oynatır; bir video oynatıcı (ör. VLC) gibi çalışır.
- Kanal adları ve yayınlar ilgili yayıncılara aittir. Bu proje hiçbir kanalla bağlantılı değildir.
- Bazı kanallar yalnızca Türkiye'den izlenebilir.
- Reklam yoktur, para kazanılmaz.
- **Yayıncılar için:** Kanalınızın bu uygulamada gösterilmesini istemiyorsanız bir [Issue](../../issues) açın; kanal engel listesine eklenir.

## Kaynaktan derleme

Gereken: JDK 17 ve Android SDK (API 34).

```bash
./gradlew assembleRelease
```

`imza/keystore.properties` yoksa APK hata ayıklama anahtarıyla imzalanır.

`araclar/turk_tv.py`: Android dışı cihazlar (VLC, Kodi vb.) için çalışan kanallardan bir M3U listesi oluşturan küçük Python betiği.

## Lisans

MIT
