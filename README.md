<img src="docs/images/logo.svg" width="96" alt="GoodbyeDPI logo">

# GoodbyeDPI Android

English | [Azərbaycanca](README.az.md) | [Русский](README.ru.md)

[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](LICENSE)

Open blocked sites and apps on your Android phone with one **ON / OFF** button. No root, no account and no VPN server: everything runs on your phone, based on the desktop [GoodbyeDPI](https://github.com/ValdikSS/GoodbyeDPI). Free and open source. See what changed in the [changelog](CHANGELOG.md).

By **[@srxnvseid](https://github.com/srxnvseid)** (Said Sarukhanov · [GitHub](https://github.com/srxnvseid) · [LinkedIn](https://www.linkedin.com/in/srxnvseid))

## What it does

- Hides the site name from filters by splitting the first packet of each connection, with a decoy packet where it is needed. The pattern changes on every connection.
- Finds the mode that works on each network, remembers it, and checks again when you switch between Wi-Fi and mobile data.
- Leaves game, voice and chat servers on the simpler v0.1 connection, and falls back to it for servers that refuse the new one.
- Refuses QUIC (UDP port 443) so browsers and YouTube use normal HTTPS, which can be unblocked.
- Encrypts DNS lookups so the provider cannot read or fake them. If the network blocks that, it uses Yandex, Quad9 or OpenDNS on ports that networks rarely intercept, with backup servers.
- Runs completely locally on your phone using Android's `VpnService` — your traffic is never routed through a third-party VPN server.

## Install

1. Download **`GoodbyeDPI-v0.7.0-universal.apk`** from [Releases](https://github.com/srxnvseid/goodbyedpi-android/releases) (works on any Android 7.0+ phone; or pick `arm64-v8a` for a smaller file).
2. Open the APK and install it (allow installing from unknown sources if prompted).

## How to use

1. Open GoodbyeDPI and tap the large round power button.
2. Android asks for local VPN permission once — tap **OK**.
3. The key icon appears in the status bar and protection is active.
4. Add the **GoodbyeDPI** Quick Settings tile to toggle protection from your notification shade in one tap.

## Private DNS note

If Android's **Private DNS** is set to a custom hostname, Android bypasses the app's own DNS and a warning appears at the bottom of the main screen. Tap the warning (or open Android Settings → Network & internet → Private DNS) and switch it to **Off** or **Automatic**.

## Start on boot and Always-on VPN

- Turn on **Start when the phone turns on** in the app's **Settings** (works after VPN permission has been granted once).
- If you want Android to never stop the app, tap **Settings → Always-on VPN** and turn on Always-on VPN for GoodbyeDPI in Android's VPN settings.

## Updates

The app updates itself from [GitHub Releases](https://github.com/srxnvseid/goodbyedpi-android/releases): it notices a new release within minutes while protection is on (every 15 minutes otherwise), downloads it in the background, verifies it (SHA-256) and shows one **Ready to install** notification; a tap installs it, on Android 12 and newer usually without another question. If protection was on, it comes back on after the update. **Settings → Updates** lets you turn automatic checks or downloads off, or include pre-releases; **Updates & Versions** lists every version so you can reinstall or switch back to an older one. Maintainers: see [docs/OTA_SETUP.md](docs/OTA_SETUP.md) and [docs/NOTIFICATIONS.md](docs/NOTIFICATIONS.md).

The app can also show **messages from the developer**. It reads one public file on GitHub and sends nothing about you; turn it off in **Settings → Updates**.

## Older phones and "no internet" with protection on

Since v0.3.0 the app fixes the two causes of "protection is on but nothing opens" by itself:

- **Compatibility mode.** The decoy packet does not work on some older or vendor kernels; there it reached the server instead of the real handshake and every HTTPS site failed. Since v0.4.0 the app tests it on your phone when protection starts, and switches it off only if handshakes fail with it. The status line then shows **compatibility mode**; the other methods keep unblocking sites.
- **DNS failover.** If the chosen DNS server does not answer on your network, lookups go to Cloudflare / Google DNS and your network's own DNS within a second, so names keep resolving.

If pages still don't open, pick **Alternative** or **Fast** below and turn protection OFF and ON.

## If a game does not connect

**Settings → Connection → Apps without protection**. Add the game and turn protection OFF and ON. It then connects directly, with its normal ping. A game that is itself blocked in your country needs protection, so leave it off the list. v0.1.0 cannot update in place (different signing key): uninstall it once first.

## If a site does not open (Bypass mode and Advanced settings)

First try another **Settings → Connection → Bypass mode**, then turn protection OFF and back ON:

- **Auto** (default, recommended) — opens eight well-known sites (YouTube, Discord, Instagram, X, Facebook, TikTok, Google, Wikipedia) to find the mode below that works on this network, and remembers it. It prefers Fast, because nothing waits there.
- **Standard** — cuts the first packet inside the site name, splits the encrypted handshake into two records inside the site name, sends the first part out of order, plus the decoy packet from desktop `-9`.
- **Fast** — the two site-name splits only; nothing waits for a resend, so pages start sooner with the least packet loss.
- **Alternative** — Standard without the decoy; try it when the Google app, video or some sites still fail.
- **Classic** — exactly what v0.1 did (desktop `-9`).
- **Custom** — uses the Advanced switches and values below.

If some sites cannot be found at all, change **Settings → Connection → DNS server** (Yandex `:1253`, Quad9 `:9953`, OpenDNS `:5353`). QUIC (UDP 443) is refused instantly so browsers and apps switch to normal HTTPS, which the app can unblock.

With **Custom** selected, open **Settings → Advanced**, adjust a value, then turn protection OFF and back ON:

- **Fake packet TTL**: default `8`. Try `5` or `6`, or turn Fake packet off if a nearby site fails.
- **Split position**: default `2` (used when Fake packet is off or unsupported by the kernel). Try `1`.
- **Fake packet**: turn off to test split and disorder on its own.

## If an app is slow or something does not work

Use **Auto** or **Fast**: the other modes add a wait to every new connection, which you notice in apps whose servers are far away. You can also add the app to **Apps without protection**.

To report a problem, open **Settings → Advanced → Diagnostic report**, read it, tap **Share** and add it to an [issue](https://github.com/srxnvseid/goodbyedpi-android/issues). It lists the phone, mode and errors, and no sites or apps.

## Build from source (Open Source)

```bash
git clone --recursive https://github.com/srxnvseid/goodbyedpi-android.git
cd goodbyedpi-android
./gradlew testDebugUnitTest assembleDebug
```

<a id="credits"></a>
## Contributors & Credits (from root to this app)

This app stands on the shoulders of the open-source community, from the original Windows GoodbyeDPI down to this Android implementation:

### 1. Root project — [ValdikSS/GoodbyeDPI](https://github.com/ValdikSS/GoodbyeDPI)
The original Windows DPI-circumvention tool and the `-9` (`2_any_country_dnsredir`) preset mirrored by this app:
- **[@ValdikSS](https://github.com/ValdikSS)** (creator)
- [@EgorWeders](https://github.com/EgorWeders), [@eltociear](https://github.com/eltociear) (Ikko Eltociear Ashimine), [@KOLANICH](https://github.com/KOLANICH), [@pash7ka](https://github.com/pash7ka) (Pavel Rubin), [@divinenickname](https://github.com/divinenickname) (Alexander Ilinykh), [@AmanUllahYasir](https://github.com/AmanUllahYasir) (Aman Ullah Yasir), [@Sovenok-Hacker](https://github.com/Sovenok-Hacker) (Artem), [@glvoff](https://github.com/glvoff) (JijogBf), [@LiviaMedeiros](https://github.com/LiviaMedeiros), [@binbonn](https://github.com/binbonn) (Ozkan), [@r4sas](https://github.com/r4sas) (R4SAS), [@RknMustDie512](https://github.com/RknMustDie512), [@Viktor45](https://github.com/Viktor45), [@VladWinner](https://github.com/VladWinner) (Vlad), [@alisharifi76](https://github.com/alisharifi76), [@beatcracker](https://github.com/beatcracker), [@mdashlw](https://github.com/mdashlw), [@msekmfb](https://github.com/msekmfb), `drogga`, `mohadangKim`.

### 2. No-root Linux DPI desync ideas — [hufrea/byedpi](https://github.com/hufrea/byedpi)
No-root low-TTL fake packet (`vmsplice`/`splice`) and disorder techniques adapted for Linux/Android:
- **[@hufrea](https://github.com/hufrea)**, [@dartvader316](https://github.com/dartvader316), [@magras](https://github.com/magras), [@dovecoteescapee](https://github.com/dovecoteescapee), [@Lurker00](https://github.com/Lurker00), [@lufog](https://github.com/lufog), [@cerg2010cerg2010](https://github.com/cerg2010cerg2010), [@EgorKin](https://github.com/EgorKin), [@eltociear](https://github.com/eltociear), [@vladiscripts](https://github.com/vladiscripts), [@simwin](https://github.com/simwin), [@gxosty](https://github.com/gxosty), [@trevarj](https://github.com/trevarj), [@NullVerdict](https://github.com/NullVerdict), [@a-mertdincer](https://github.com/a-mertdincer), [@daniliammo](https://github.com/daniliammo), [@Trigger239](https://github.com/Trigger239), [@alexax66](https://github.com/alexax66).

### 3. TUN-to-SOCKS5 stack (MIT submodule) — [heiher/hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel)
- **[@heiher](https://github.com/heiher)** (creator), [@WankkoRee](https://github.com/WankkoRee), [@nange](https://github.com/nange), [@heiby](https://github.com/heiby), [@pronebird](https://github.com/pronebird), [@eGavr](https://github.com/eGavr), [@hossinasaadi](https://github.com/hossinasaadi), [@yiguodev](https://github.com/yiguodev), [@xz-dev](https://github.com/xz-dev), [@Daemooon](https://github.com/Daemooon), [@dovecoteescapee](https://github.com/dovecoteescapee), [@ihipop](https://github.com/ihipop), [@popsiclelmlm](https://github.com/popsiclelmlm), [@mmjvox](https://github.com/mmjvox), [@simplerick-simplefun](https://github.com/simplerick-simplefun), [@sskaje](https://github.com/sskaje), [@xiguagua](https://github.com/xiguagua), [@yujinpan](https://github.com/yujinpan), [@zheshinicheng](https://github.com/zheshinicheng), [@bitmold](https://github.com/bitmold), [@codewithtamim](https://github.com/codewithtamim), [@SaeedDev94](https://github.com/SaeedDev94), [@Plangto](https://github.com/Plangto), [@meenbeese](https://github.com/meenbeese), [@OfficialKatana](https://github.com/OfficialKatana), [@EbrahimTahernejad](https://github.com/EbrahimTahernejad), [@acidroper](https://github.com/acidroper), [@bazuchan](https://github.com/bazuchan), [@fwx](https://github.com/fwx).

### 4. GoodbyeDPI Android app — [srxnvseid/goodbyedpi-android](https://github.com/srxnvseid/goodbyedpi-android)
- **[@srxnvseid](https://github.com/srxnvseid)** (Said Sarukhanov · [GitHub](https://github.com/srxnvseid) · [LinkedIn](https://www.linkedin.com/in/srxnvseid)) — Android app, native C `epoll` SOCKS5/DPI engine, and [GoodbyeDPI PC](https://github.com/srxnvseid/goodbyedpi-pc).

## License

Open-source under the **MIT License** — see [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).
