<img src="docs/images/logo.svg" width="96" alt="GoodbyeDPI logo">

# GoodbyeDPI Android

[English](README.md) | [Azərbaycanca](README.az.md) | Русский

[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](LICENSE)

Открывайте заблокированные сайты и приложения на Android одной кнопкой **ВКЛ / ВЫКЛ**. Без root, без аккаунта и без VPN-сервера: всё работает на самом телефоне. Основано на [GoodbyeDPI](https://github.com/ValdikSS/GoodbyeDPI) для компьютера, бесплатно и с открытым кодом. Что изменилось: [changelog](CHANGELOG.md).

Автор: **[@srxnvseid](https://github.com/srxnvseid)** (Said Sarukhanov · [GitHub](https://github.com/srxnvseid) · [LinkedIn](https://www.linkedin.com/in/srxnvseid))

## Что делает

- Разбивает первый пакет каждого соединения, чтобы фильтр не видел имя сайта. Место разреза каждый раз другое.
- Находит рабочий режим для каждой сети, запоминает его и проверяет снова при переходе между Wi-Fi и мобильным интернетом.
- Когда нужно, отправляет ложный пакет, который не доходит до сервера.
- Блокирует QUIC (UDP 443), чтобы YouTube и браузеры работали через обычный TCP.
- Шифрует DNS-запросы, чтобы провайдер не мог их прочитать или подменить. Если сеть это блокирует, используется Яндекс, Quad9 или OpenDNS.
- Весь трафик обрабатывается локально на телефоне через `VpnService` — сторонние VPN-серверы не используются.

## Установка

1. Скачайте **`GoodbyeDPI-v0.5.0-universal.apk`** из раздела [Releases](https://github.com/srxnvseid/goodbyedpi-android/releases) (подходит для всех телефонов; для меньшего размера можно выбрать `arm64-v8a`).
2. Откройте файл и установите приложение (при необходимости разрешите установку из неизвестных источников).

## Как пользоваться

1. Откройте приложение и нажмите большую круглую кнопку.
2. Android один раз попросит разрешение на локальный VPN — нажмите **ОК**.
3. В строке состояния появится значок ключа, защита начнёт работать.
4. Добавьте плитку **GoodbyeDPI** в шторку быстрых настроек, чтобы включать и выключать защиту в одно касание.

## Примечание про Частный DNS

Если в настройках Android выбран конкретный сервер **Частного DNS**, система не использует DNS приложения, и на главном экране появится предупреждение. Нажмите на него (или откройте Настройки Android → Сеть и интернет → Частный DNS) и выберите **Откл.** или **Авто**.

## Автозапуск и Постоянный VPN

- Включите **Запускать при включении телефона** в **Настройках** приложения (работает после того, как разрешение VPN выдано хотя бы один раз).
- Чтобы система никогда не останавливала защиту, откройте **Настройки → Постоянный VPN** и включите «Постоянный VPN» для GoodbyeDPI в системных настройках Android.

## Старые телефоны: защита включена, но интернета нет

С v0.3.0 приложение исправляет это само:

- **Режим совместимости.** На некоторых старых телефонах ложный пакет не работает, и HTTPS-сайты не открываются. С v0.4.0 приложение проверяет его на телефоне при включении защиты и отключает, только если он не работает; в статусе видно **режим совместимости**.
- **Резервный DNS.** Если выбранный DNS не отвечает в вашей сети, запросы за секунду уходят на Cloudflare / Google DNS и DNS самой сети.

Если сайты всё равно не открываются, выберите режим **Альтернативный** или **Быстрый**.

По умолчанию включён режим **Авто**: он открывает восемь известных сайтов (YouTube, Discord, Instagram, X, Facebook, TikTok, Google, Wikipedia) и находит режим, который работает в этой сети.

## Если игра не подключается

**Настройки → Подключение → Приложения без защиты**. Выберите игру, затем выключите и снова включите защиту. Игра будет подключаться напрямую, с обычным пингом. Если сама игра заблокирована в вашей стране, не добавляйте её. v0.1.0 нельзя обновить поверх (другой ключ подписи): сначала удалите её.

## Если сайт не открывается (Дополнительно)

Откройте **Настройки → Дополнительно**, измените параметр, затем выключите и снова включите защиту:

- **TTL ложного пакета**: по умолчанию `8`. Попробуйте `5` или `6`, либо отключите ложный пакет.
- **Позиция разделения**: по умолчанию `2` (применяется, когда ложный пакет отключён). Попробуйте `1`.
- **Ложный пакет**: можно отключить, чтобы проверить работу только с разделением пакетов.

## Если приложение тормозит или что-то не работает

Выберите режим **Авто** или **Быстрый**: остальные добавляют ожидание к каждому новому соединению, и это заметно в приложениях с далёкими серверами. Приложение можно также добавить в список **Приложения без защиты**.

Чтобы сообщить о проблеме, откройте отчёт диагностики в **Настройки → Дополнительно**, прочитайте его, отправьте и приложите к [issue](https://github.com/srxnvseid/goodbyedpi-android/issues). В нём телефон, режим и ошибки, без сайтов и приложений.

## Сборка из исходного кода (Open Source)

```bash
git clone --recursive https://github.com/srxnvseid/goodbyedpi-android.git
cd goodbyedpi-android
./gradlew testDebugUnitTest assembleDebug
```

<a id="credits"></a>
## Участники и благодарности (от корня до текущего приложения)

Этот проект опирается на работу открытого сообщества — от оригинального Windows GoodbyeDPI до текущего Android-приложения:

### 1. Корневой проект — [ValdikSS/GoodbyeDPI](https://github.com/ValdikSS/GoodbyeDPI)
Оригинальный инструмент для Windows и пресет `-9` (`2_any_country_dnsredir`), воспроизведённый в этом приложении:
- **[@ValdikSS](https://github.com/ValdikSS)** (создатель)
- [@EgorWeders](https://github.com/EgorWeders), [@eltociear](https://github.com/eltociear) (Ikko Eltociear Ashimine), [@KOLANICH](https://github.com/KOLANICH), [@pash7ka](https://github.com/pash7ka) (Pavel Rubin), [@divinenickname](https://github.com/divinenickname) (Alexander Ilinykh), [@AmanUllahYasir](https://github.com/AmanUllahYasir) (Aman Ullah Yasir), [@Sovenok-Hacker](https://github.com/Sovenok-Hacker) (Artem), [@glvoff](https://github.com/glvoff) (JijogBf), [@LiviaMedeiros](https://github.com/LiviaMedeiros), [@binbonn](https://github.com/binbonn) (Ozkan), [@r4sas](https://github.com/r4sas) (R4SAS), [@RknMustDie512](https://github.com/RknMustDie512), [@Viktor45](https://github.com/Viktor45), [@VladWinner](https://github.com/VladWinner) (Vlad), [@alisharifi76](https://github.com/alisharifi76), [@beatcracker](https://github.com/beatcracker), [@mdashlw](https://github.com/mdashlw), [@msekmfb](https://github.com/msekmfb), `drogga`, `mohadangKim`.

### 2. Идеи DPI-десинхронизации на Linux без root — [hufrea/byedpi](https://github.com/hufrea/byedpi)
Ложные пакеты с низким TTL (`vmsplice`/`splice`) и disorder без root-прав:
- **[@hufrea](https://github.com/hufrea)**, [@dartvader316](https://github.com/dartvader316), [@magras](https://github.com/magras), [@dovecoteescapee](https://github.com/dovecoteescapee), [@Lurker00](https://github.com/Lurker00), [@lufog](https://github.com/lufog), [@cerg2010cerg2010](https://github.com/cerg2010cerg2010), [@EgorKin](https://github.com/EgorKin), [@eltociear](https://github.com/eltociear), [@vladiscripts](https://github.com/vladiscripts), [@simwin](https://github.com/simwin), [@gxosty](https://github.com/gxosty), [@trevarj](https://github.com/trevarj), [@NullVerdict](https://github.com/NullVerdict), [@a-mertdincer](https://github.com/a-mertdincer), [@daniliammo](https://github.com/daniliammo), [@Trigger239](https://github.com/Trigger239), [@alexax66](https://github.com/alexax66).

### 3. Туннель TUN → SOCKS5 (подмодуль MIT) — [heiher/hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel)
- **[@heiher](https://github.com/heiher)** (создатель), [@WankkoRee](https://github.com/WankkoRee), [@nange](https://github.com/nange), [@heiby](https://github.com/heiby), [@pronebird](https://github.com/pronebird), [@eGavr](https://github.com/eGavr), [@hossinasaadi](https://github.com/hossinasaadi), [@yiguodev](https://github.com/yiguodev), [@xz-dev](https://github.com/xz-dev), [@Daemooon](https://github.com/Daemooon), [@dovecoteescapee](https://github.com/dovecoteescapee), [@ihipop](https://github.com/ihipop), [@popsiclelmlm](https://github.com/popsiclelmlm), [@mmjvox](https://github.com/mmjvox), [@simplerick-simplefun](https://github.com/simplerick-simplefun), [@sskaje](https://github.com/sskaje), [@xiguagua](https://github.com/xiguagua), [@yujinpan](https://github.com/yujinpan), [@zheshinicheng](https://github.com/zheshinicheng), [@bitmold](https://github.com/bitmold), [@codewithtamim](https://github.com/codewithtamim), [@SaeedDev94](https://github.com/SaeedDev94), [@Plangto](https://github.com/Plangto), [@meenbeese](https://github.com/meenbeese), [@OfficialKatana](https://github.com/OfficialKatana), [@EbrahimTahernejad](https://github.com/EbrahimTahernejad), [@acidroper](https://github.com/acidroper), [@bazuchan](https://github.com/bazuchan), [@fwx](https://github.com/fwx).

### 4. Приложение GoodbyeDPI Android — [srxnvseid/goodbyedpi-android](https://github.com/srxnvseid/goodbyedpi-android)
- **[@srxnvseid](https://github.com/srxnvseid)** (Said Sarukhanov · [GitHub](https://github.com/srxnvseid) · [LinkedIn](https://www.linkedin.com/in/srxnvseid)) — Android-приложение, собственный C `epoll` SOCKS5/DPI движок и [Windows ON-OFF launcher форк](https://github.com/srxnvseid/GoodbyeDPI).

## Лицензия

Проект распространяется с открытым исходным кодом под **лицензией MIT** — см. [LICENSE](LICENSE) и [NOTICE.md](NOTICE.md).
