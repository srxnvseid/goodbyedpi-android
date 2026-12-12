# GoodbyeDPI Android

[Azərbaycanca](README.md) | [Русский](README.ru.md) | English

A simple Android app with no root required. It brings the same GoodbyeDPI setup used on Windows (`-9` + Yandex DNS on port 1253) to your phone with one ON/OFF button.

## What it does

- Splits and reorders the first packet of each TLS/HTTP connection (`-9` behavior).
- Sends a low-TTL fake packet before the real request.
- Blocks QUIC (UDP port 443) so browsers and YouTube use TCP instead.
- Redirects DNS queries to Yandex DNS (`77.88.8.8` and `2a02:6b8::feed:0ff`) on port 1253.
- Everything runs locally on your phone using Android's VPN slot — your traffic is never sent through a third-party VPN server.

## Install

1. Download the APK matching your phone from Releases (`arm64-v8a` for most modern phones).
2. Open the APK to install it.

## First start

1. Open GoodbyeDPI and tap the large round button.
2. Android will ask for VPN permission once — tap **OK**.
3. The key icon appears in the status bar and protection is active.
4. You can also add the GoodbyeDPI Quick Settings tile to toggle it from the notification shade.

## Private DNS note

If Android's **Private DNS** is set to a custom hostname, Android bypasses the app's Yandex DNS redirect and a warning appears on the main screen. Fix: open Android Settings → Network & internet → Private DNS and switch it to **Off** or **Automatic**.

## Start on boot and Always-on VPN

- Turn on **Start when the phone turns on** in the app's Settings (works after VPN permission has been granted once).
- If you want Android to never stop the app, tap **Always-on VPN** in Settings and turn on Always-on VPN for GoodbyeDPI in Android's VPN settings.

## If a site does not open (Advanced settings)

Open Settings → **Advanced**, change a value, then turn protection OFF and back ON:

- **Fake packet TTL**: default `8`. Try `5` or `6`, or turn Fake packet off if a nearby site fails.
- **Split position**: default `2` (used when Fake packet is off or unsupported by the kernel). Try `1`.
- **Fake packet**: turn off to test split and disorder on its own.
