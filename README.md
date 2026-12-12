# GoodbyeDPI Android

Azərbaycanca | [Русский](README.ru.md) | [English](README.en.md)

Root tələb etməyən sadə Android tətbiqi. Kompüterdəki GoodbyeDPI ayarlarını (`-9` + 1253 portunda Yandex DNS) telefonda bir AÇIQ/BAĞLI düyməsi ilə işlədir.

## Nə edir

- İlk bağlantını bölür və ardıcıllığı dəyişir (`-9` rejimi).
- Provayderin bloklamasını aşmaq üçün az TTL-li saxta paket göndərir.
- QUIC trafikini (UDP 443) bağlayır ki, YouTube və brauzer adi TCP bağlantısı ilə işləsin.
- DNS sorğularını 1253 portundan Yandex DNS-ə (`77.88.8.8` və `2a02:6b8::feed:0ff`) yönləndirir.
- Bütün trafik telefonun özündə emal olunur — kənar VPN serverinə göndərilmir.

## Quraşdırma

1. Releases bölməsindən telefonunuza uyğun APK faylını yükləyin (əksər müasir telefonlar üçün `arm64-v8a`).
2. Faylı açıb quraşdırın (lazım gələrsə naməlum mənbələrdən quraşdırmaya icazə verin).

## İlk işə salma

1. Tətbiqi açın və ortadakı böyük düyməyə toxunun.
2. Android ilk dəfə VPN icazəsi istəyəcək — **OK** seçin.
3. Yuxarı paneldə açar işarəsi görünəcək və qoruma işləməyə başlayacaq.
4. Sürətli panelə (Quick Settings) GoodbyeDPI düyməsini əlavə edib istənilən vaxt açıb-bağlaya bilərsiniz.

## Şəxsi DNS (Private DNS) qeydi

Android ayarlarında **Şəxsi DNS** konkret ünvana qoşuludursa, telefon tətbiqin Yandex DNS yönləndirməsini istifadə etməyəcək və əsas ekranda xəbərdarlıq görünəcək. Həll: Android Ayarlar → Şəbəkə və internet → Şəxsi DNS → **Bağlı** və ya **Avtomatik** seçin.

## Telefon açılanda işə salma və Həmişə açıq VPN

- Tətbiqin Ayarlar bölməsində **Telefon açılanda işə sal** seçimini aktiv edin (VPN icazəsi bir dəfə verildikdən sonra işləyir).
- Sistem tətbiqi heç vaxt dayandırmasın deyə Ayarlar → **Həmişə açıq VPN** bölməsinə toxunun və Android VPN ayarlarında GoodbyeDPI üçün **Həmişə açıq VPN** seçimini açın.

## Sayt açılmırsa (Əlavə ayarlar)

Tətbiqin Ayarlar → **Əlavə** bölməsində bu dəyərləri dəyişib yoxlaya bilərsiniz (dəyişiklikdən sonra qorumanı söndürüb yenidən yandırın):

- **Saxta paket TTL**: standart `8`. Sayt açılmırsa `5` və ya `6` yoxlayın, ya da saxta paketi söndürün.
- **Bölmə mövqeyi**: standart `2` (saxta paket bağlı olduqda tətbiq edilir). Lazım gələrsə `1` yoxlayın.
- **Saxta paket**: yalnız bölmə və ardıcıllıq dəyişməsini yoxlamaq üçün söndürə bilərsiniz.
