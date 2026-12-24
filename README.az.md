<img src="docs/images/logo.svg" width="96" alt="GoodbyeDPI logo">

# GoodbyeDPI Android

[English](README.md) | Azərbaycanca | [Русский](README.ru.md)

[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](LICENSE)

Android telefonda bloklanmış sayt və tətbiqləri bir **AÇIQ / BAĞLI** düyməsi ilə açın. Root, hesab və VPN serveri lazım deyil: hər şey telefonun özündə işləyir. Kompüterdəki [GoodbyeDPI](https://github.com/ValdikSS/GoodbyeDPI) əsasında hazırlanıb, pulsuz və açıq mənbəlidir. Dəyişikliklər: [changelog](CHANGELOG.md).

Müəllif: **[@srxnvseid](https://github.com/srxnvseid)** (Said Sarukhanov · [GitHub](https://github.com/srxnvseid) · [LinkedIn](https://www.linkedin.com/in/srxnvseid))

## Nə edir

- Hər bağlantının ilk paketini bölür ki, filtr saytın adını görməsin. Bölmə yeri hər dəfə dəyişir.
- Hər şəbəkə üçün işləyən rejimi tapır, yadda saxlayır və Wi-Fi ilə mobil internet arasında keçəndə yenidən yoxlayır.
- Lazım olanda serverə çatmayan saxta paket göndərir.
- QUIC trafikini (UDP 443) bağlayır ki, YouTube və brauzerlər adi TCP bağlantısı ilə işləsin.
- DNS sorğularını şifrələyir ki, provayder onları oxuya və ya dəyişə bilməsin. Şəbəkə bunu bloklayırsa, Yandex, Quad9 və ya OpenDNS istifadə olunur.
- Bütün trafik telefonun özündə yerli `VpnService` vasitəsilə emal olunur — kənar VPN serverinə göndərilmir.

## Quraşdırma

1. [Releases](https://github.com/srxnvseid/goodbyedpi-android/releases) bölməsindən **`GoodbyeDPI-v0.6.0-universal.apk`** faylını yükləyin (bütün telefonlarda işləyir; daha kiçik fayl üçün `arm64-v8a` seçə bilərsiniz).
2. Faylı açıb quraşdırın (lazım gələrsə naməlum mənbələrdən quraşdırmaya icazə verin).

## İstifadə qaydası

1. Tətbiqi açın və ortadakı böyük dairəvi düyməyə toxunun.
2. Android ilk dəfə yerli VPN icazəsi istəyəcək — **OK** seçin.
3. Yuxarı paneldə açar işarəsi görünəcək və qoruma işə düşəcək.
4. Sürətli panelə (Quick Settings) **GoodbyeDPI** düyməsini əlavə edib bir toxunuşla açıb-bağlaya bilərsiniz.

## Şəxsi DNS (Private DNS) qeydi

Android ayarlarında **Şəxsi DNS** konkret ünvana qoşuludursa, sistem tətbiqin öz DNS-ini istifadə etmir və əsas ekranda xəbərdarlıq görünür. Xəbərdarlığa toxunun (və ya Android Ayarlar → Şəbəkə və internet → Şəxsi DNS) və **Bağlı** və ya **Avtomatik** seçin.

## Telefon açılanda işə salma və Həmişə açıq VPN

- Tətbiqin **Ayarlar** bölməsində **Telefon açılanda işə sal** seçimini aktiv edin (VPN icazəsi bir dəfə verildikdən sonra işləyir).
- Sistem tətbiqi heç vaxt dayandırmasın deyə **Ayarlar → Həmişə açıq VPN** bölməsinə toxunun və Android VPN ayarlarında GoodbyeDPI üçün **Həmişə açıq VPN** seçimini açın.

## Köhnə telefonlar: qoruma açıqdır, amma internet yoxdur

v0.3.0-dan tətbiq bu problemi özü həll edir:

- **Uyğunluq rejimi.** Saxta paket bəzi köhnə telefonlarda düzgün işləmir və HTTPS saytları açılmır. v0.4.0-dan tətbiq qoruma açılanda bunu telefonda yoxlayır və yalnız işləmirsə söndürür; status sətrində **uyğunluq rejimi** görünür.
- **DNS ehtiyatı.** Seçilmiş DNS serveri şəbəkənizdə cavab vermirsə, sorğular bir saniyə ərzində Cloudflare / Google DNS-ə və şəbəkənin öz DNS-inə göndərilir.

Yenə açılmırsa, **Ayarlar → Bağlantı → Keçid rejimi** bölməsində **Alternativ** və ya **Sürətli** seçin.

Standart seçim **Avto**-dur: səkkiz məşhur saytı (YouTube, Discord, Instagram, X, Facebook, TikTok, Google, Wikipedia) açıb bu şəbəkədə işləyən rejimi tapır.

## Oyun qoşulmursa

**Ayarlar → Qoşulma → Qorumasız tətbiqlər**. Oyunu seçin, qorumanı söndürüb yenidən yandırın. Oyun birbaşa, öz adi pinqi ilə qoşulacaq. Oyunun özü ölkənizdə bloklanıbsa, onu siyahıya əlavə etməyin. v0.1.0 birbaşa yenilənmir (imza açarı fərqlidir): əvvəlcə onu bir dəfə silin.

## Sayt açılmırsa (Əlavə ayarlar)

Tətbiqin **Ayarlar → Əlavə** bölməsində bu dəyərləri dəyişin, sonra qorumanı söndürüb yenidən yandırın:

- **Saxta paket TTL**: standart `8`. Sayt açılmırsa `5` və ya `6` yoxlayın, ya da saxta paketi söndürün.
- **Bölmə mövqeyi**: standart `2` (saxta paket bağlı olduqda tətbiq edilir). Lazım gələrsə `1` yoxlayın.
- **Saxta paket**: yalnız bölmə və ardıcıllıq dəyişməsini yoxlamaq üçün söndürə bilərsiniz.

## Tətbiq yavaşdırsa və ya nəsə işləmirsə

**Avto** və ya **Sürətli** rejimini seçin: digər rejimlər hər yeni bağlantıya gözləmə əlavə edir və bu, serveri uzaqda olan tətbiqlərdə hiss olunur. Tətbiqi **Qorumasız tətbiqlər** siyahısına da əlavə edə bilərsiniz.

Problemi bildirmək üçün **Ayarlar → Əlavə** bölməsində diaqnostika hesabatını açın, oxuyun, paylaşın və [issue](https://github.com/srxnvseid/goodbyedpi-android/issues) yazısına əlavə edin. Orada telefon, rejim və xətalar var, sayt və tətbiq adları yoxdur.

## Mənbə kodundan yığma (Open Source)

```bash
git clone --recursive https://github.com/srxnvseid/goodbyedpi-android.git
cd goodbyedpi-android
./gradlew testDebugUnitTest assembleDebug
```

<a id="credits"></a>
## İştirakçılar və Təşəkkürlər (kökdən bu tətbiqə qədər)

Bu layihə açıq mənbəli icmanın əməyi üzərində qurulub — kök Windows GoodbyeDPI-dən bugünkü Android tətbiqinə qədər:

### 1. Kök layihə — [ValdikSS/GoodbyeDPI](https://github.com/ValdikSS/GoodbyeDPI)
Windows DPI-bypass aləti və bu tətbiqin təkrarladığı `-9` (`2_any_country_dnsredir`) rejimi:
- **[@ValdikSS](https://github.com/ValdikSS)** (yaradıcı)
- [@EgorWeders](https://github.com/EgorWeders), [@eltociear](https://github.com/eltociear) (Ikko Eltociear Ashimine), [@KOLANICH](https://github.com/KOLANICH), [@pash7ka](https://github.com/pash7ka) (Pavel Rubin), [@divinenickname](https://github.com/divinenickname) (Alexander Ilinykh), [@AmanUllahYasir](https://github.com/AmanUllahYasir) (Aman Ullah Yasir), [@Sovenok-Hacker](https://github.com/Sovenok-Hacker) (Artem), [@glvoff](https://github.com/glvoff) (JijogBf), [@LiviaMedeiros](https://github.com/LiviaMedeiros), [@binbonn](https://github.com/binbonn) (Ozkan), [@r4sas](https://github.com/r4sas) (R4SAS), [@RknMustDie512](https://github.com/RknMustDie512), [@Viktor45](https://github.com/Viktor45), [@VladWinner](https://github.com/VladWinner) (Vlad), [@alisharifi76](https://github.com/alisharifi76), [@beatcracker](https://github.com/beatcracker), [@mdashlw](https://github.com/mdashlw), [@msekmfb](https://github.com/msekmfb), `drogga`, `mohadangKim`.

### 2. Root-suz Linux DPI desync ideyaları — [hufrea/byedpi](https://github.com/hufrea/byedpi)
Root olmadan az TTL-li saxta paket (`vmsplice`/`splice`) və disorder yanaşmaları:
- **[@hufrea](https://github.com/hufrea)**, [@dartvader316](https://github.com/dartvader316), [@magras](https://github.com/magras), [@dovecoteescapee](https://github.com/dovecoteescapee), [@Lurker00](https://github.com/Lurker00), [@lufog](https://github.com/lufog), [@cerg2010cerg2010](https://github.com/cerg2010cerg2010), [@EgorKin](https://github.com/EgorKin), [@eltociear](https://github.com/eltociear), [@vladiscripts](https://github.com/vladiscripts), [@simwin](https://github.com/simwin), [@gxosty](https://github.com/gxosty), [@trevarj](https://github.com/trevarj), [@NullVerdict](https://github.com/NullVerdict), [@a-mertdincer](https://github.com/a-mertdincer), [@daniliammo](https://github.com/daniliammo), [@Trigger239](https://github.com/Trigger239), [@alexax66](https://github.com/alexax66).

### 3. TUN-dan SOCKS5-ə keçid (MIT alt-modulu) — [heiher/hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel)
- **[@heiher](https://github.com/heiher)** (yaradıcı), [@WankkoRee](https://github.com/WankkoRee), [@nange](https://github.com/nange), [@heiby](https://github.com/heiby), [@pronebird](https://github.com/pronebird), [@eGavr](https://github.com/eGavr), [@hossinasaadi](https://github.com/hossinasaadi), [@yiguodev](https://github.com/yiguodev), [@xz-dev](https://github.com/xz-dev), [@Daemooon](https://github.com/Daemooon), [@dovecoteescapee](https://github.com/dovecoteescapee), [@ihipop](https://github.com/ihipop), [@popsiclelmlm](https://github.com/popsiclelmlm), [@mmjvox](https://github.com/mmjvox), [@simplerick-simplefun](https://github.com/simplerick-simplefun), [@sskaje](https://github.com/sskaje), [@xiguagua](https://github.com/xiguagua), [@yujinpan](https://github.com/yujinpan), [@zheshinicheng](https://github.com/zheshinicheng), [@bitmold](https://github.com/bitmold), [@codewithtamim](https://github.com/codewithtamim), [@SaeedDev94](https://github.com/SaeedDev94), [@Plangto](https://github.com/Plangto), [@meenbeese](https://github.com/meenbeese), [@OfficialKatana](https://github.com/OfficialKatana), [@EbrahimTahernejad](https://github.com/EbrahimTahernejad), [@acidroper](https://github.com/acidroper), [@bazuchan](https://github.com/bazuchan), [@fwx](https://github.com/fwx).

### 4. GoodbyeDPI Android tətbiqi — [srxnvseid/goodbyedpi-android](https://github.com/srxnvseid/goodbyedpi-android)
- **[@srxnvseid](https://github.com/srxnvseid)** (Said Sarukhanov · [GitHub](https://github.com/srxnvseid) · [LinkedIn](https://www.linkedin.com/in/srxnvseid)) — Android tətbiqi, yerli C `epoll` SOCKS5/DPI mühərriki və [Windows ON-OFF launcher forku](https://github.com/srxnvseid/GoodbyeDPI).

## Lisenziya

Bu layihə **MIT Lisenziyası** ilə açıq mənbəli olaraq yayılır — tam mətn üçün [LICENSE](LICENSE) və üçüncü tərəf bildirişləri üçün [NOTICE.md](NOTICE.md) fayllarına baxın.
