# Changelog

Full notes for each version: [Releases](https://github.com/srxnvseid/goodbyedpi-android/releases).

## 0.7.0 - 2026-12-25

### Added
- New versions download in the background, and the notification says **Ready to install**: one tap installs it. On Android 12 and newer usually without the Android prompt. Settings → Updates → **Download updates automatically** turns it off. Nothing downloads while roaming, or on mobile data with Data Saver on. A failed download is tried again later.
- Protection that was on comes back on after an app update.
- **Updated to v0.7.0** message after an update.
- **No internet** on the home screen and in the notification when the phone is offline.
- **Report a problem** and **Share the app** on the home screen.

### Fixed
- If the engine stops by itself, protection starts again, up to three times, and a notification says when it could not.
- After such a stop, the next start always failed once.
- Protection showed as on when another app was using the engine's port.
- Some blocked sites could get a wrong address when many lookups came at once. Encrypted DNS now tries a second connection before plain DNS is used.
- On the Updates screen the download progress and **Cancel** scrolled out of view.

### Changed
- This update sets everyone's bypass mode to **Auto**, once. You can choose another one again in Settings.
- Updates download faster inside the app: the file is fetched in 8 parts at once, and a dropped part continues where it stopped.
- The app is about 70% smaller to download (1.7 MB instead of 5.4 MB on most phones).

## 0.6.1 - 2026-12-24

### Added
- **AZ / EN / RU** language bar on the home screen; switches the app language without changing the phone's system language and persists across restarts.

### Changed
- Refined Azerbaijani Settings menu titles and descriptions for clearer everyday reading.

## 0.6.0 - 2026-12-24

### Added
- Messages from the developer as a notification, or inside the app when notifications are blocked. Settings → Updates turns them off.

### Changed
- New minimal design: one large switch, a clear status line, and no boxes or outlines around everything.
- Settings start with Connection. The expert options appear only when Bypass mode is Custom.
- The home screen fits landscape and large text.

## 0.5.0 - 2026-12-24

### Fixed
- Apps felt slow with protection on (Wolt, real.az and others with distant servers): every new connection waited for a resend. Auto mode now prefers the way without a wait, and in the modes with the decoy the wait is about half as long.
- A server that refuses the changed handshake is tried again at once in another way, without the app noticing.

### Added
- Encrypted DNS, on by default. Plain DNS is used when the network blocks it.
- Auto mode, the new default: finds the working mode for each network and remembers it.
- A new check when the phone moves between Wi-Fi and mobile data.
- Varied decoys and split points, different on every connection.
- Settings → Advanced → Diagnostic report, without browsing history.

### Changed
- Logo colours: violet on dark indigo, like Saygac and Seyf.

## 0.4.0 - 2026-12-24

### Fixed
- Decoy packet switched off on every kernel older than 4.17, even where it works. It is now tested on the phone at start.
- Hostname and TLS-record splitting applied to game, voice and chat ports. Ports other than 80 and 443 use the v0.1 handshake again.
- Servers that refuse the split handshake stayed unreachable. The next connection now uses the v0.1 handshake.
- Updates went unnoticed when GitHub's API limit was used up, which happens on shared mobile networks.
- The operator's DNS could win the race against the backup DNS servers.

### Added
- Settings → Connection → Apps without protection.
- In-app update notice when the phone does not allow notifications.
- New releases are noticed within minutes while protection is on.
- New logo.

## 0.3.0 - 2026-12-13
- Compatibility mode and DNS failover for older phones.

## 0.2.1 - 2026-12-13
- Turn off button in the notification, Quick Settings tile shortcut.

## 0.2.0 - 2026-12-13
- Updates inside the app, bypass modes, DNS choice, new design. First version signed with the release key: v0.1.0 must be uninstalled first.

## 0.1.0 - 2026-12-12
- First release.
