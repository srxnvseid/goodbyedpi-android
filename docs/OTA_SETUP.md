# OTA updates — operator setup

> **Order matters:** add the signing secrets (steps 1–2) **before** pushing your
> first release tag. Then every release is signed with your key and updates
> install in place from the very first version.

The app updates itself from **GitHub Releases** of
`srxnvseid/goodbyedpi-android`. Publishing a release is: tag → push → CI builds,
signs, checksums and publishes → phones see it within about 5 minutes with
protection on, 15 or more without it (or at once via *Updates → Check now*).

## 1. Create a release keystore (once)

Android only installs an update over an existing app when **both APKs are
signed with the same key**. Create one key and keep it forever (back it up
offline). Losing it means every user must uninstall once.

```powershell
keytool -genkeypair -v `
  -keystore goodbyedpi-release.jks -storetype JKS `
  -alias goodbyedpi -keyalg RSA -keysize 4096 -validity 36500 `
  -dname "CN=GoodbyeDPI Android, O=srxnvseid"
```

## 2. Add the four repository secrets

```powershell
gh auth status   # must be logged in with access to the repo
Test-Path .\goodbyedpi-release.jks   # must print True (create it in step 1 first)

# Use the full path: .NET does not follow PowerShell's current directory.
$jks = (Resolve-Path .\goodbyedpi-release.jks).Path
$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($jks))
$b64.Length      # several thousand; 0 means the file was not read

# PowerShell has no "<" redirection: pipe the value or use -b.
$b64 | gh secret set KEYSTORE_BASE64 -R srxnvseid/goodbyedpi-android
gh secret set KEY_ALIAS -R srxnvseid/goodbyedpi-android -b "goodbyedpi"
gh secret set KEYSTORE_PASSWORD -R srxnvseid/goodbyedpi-android -b "YOUR_PASSWORD"
gh secret set KEY_PASSWORD -R srxnvseid/goodbyedpi-android -b "YOUR_PASSWORD"

gh secret list -R srxnvseid/goodbyedpi-android   # should list all four
```

No CLI? Add them at *Settings → Secrets and variables → Actions → New
repository secret* (`Set-Clipboard $b64` copies the Base64 value).
If `gh` answers 403, run `gh auth refresh -h github.com -s repo`.

**Until these secrets exist** the Release workflow signs with the public
development key in `keystore/dev.keystore` (a warning appears in the run).
Such builds install and update in place between each other, but anyone could
sign with that key. When you add the real key, the next release has a new
signature, so users uninstall once and install that release; after that,
updates are in place again. The app explains this when an install fails.

## 3. Versions come from tags

| Tag | versionName | versionCode |
|---|---|---|
| `v0.2.0` | `0.2.0` | `20099` |
| `v0.2.1` | `0.2.1` | `20199` |
| `v0.3.0-beta.1` | `0.3.0-beta.1` | `30031` |
| `v0.3.0-rc1` | `0.3.0-rc1` | `30061` |
| `v1.0.0` | `1.0.0` | `1000099` |

`versionCode = major·1 000 000 + minor·10 000 + patch·100 + channel`, where
`channel` is 99 for stable and alpha 0–29 / beta 30–59 / rc 60–89 for
pre-releases. Every semver bump therefore gets a strictly larger code, which
Android requires for an in-place update. The same formula lives in
`.github/workflows/release.yml`, `app/build.gradle.kts` and `update/SemVer.kt`
(unit-tested).

Easiest release flow (no command line):

1. Add `docs/releases/vX.Y.Z.md` on `main` in the browser
   (*Add file → Create new file*) with plain-language notes, the first line in
   Azerbaijani (see below).
2. Open **Actions → Release → Run workflow**, choose branch `main`, type the
   version (`0.2.1`, or `0.3.0-rc1` for a pre-release) and press **Run workflow**.
   CI tags `main`, builds, signs and publishes. Works from a phone browser too.

Command-line release flow:

```powershell
# 1. write user-facing notes (plain language, what changed / what is new)
notepad docs/releases/v0.2.1.md
git add docs/releases/v0.2.1.md; git commit -m "docs: v0.2.1 notes"
# 2. tag and push
git tag v0.2.1
git push origin v0.2.1
```

**Always start the notes with one or two sentences in Azerbaijani**, right after the
title. The update notification shows the first line that is not a heading, in every
app language, so everyone gets it in Azerbaijani. This makes the notes file required.

If `docs/releases/<tag>.md` exists it becomes the release body; otherwise
GitHub generates notes. Tags containing `-` (`v0.3.0-rc1`) are published as
**pre-releases** and are only offered to people who turned on *Include
pre-releases*.

Local builds: `./gradlew assembleRelease -PversionName=0.2.1` (versionCode is
derived; pass `-PversionCode=` to override).

## 4. Asset contract and how the app uses it

Each release must contain:

- `GoodbyeDPI-<tag>-universal.apk`, `-arm64-v8a.apk`, `-armeabi-v7a.apk`, `-x86_64.apk`
- `SHA256SUMS.txt` (`sha256sum` format)

In the app:

- **Check**: `GET /repos/srxnvseid/goodbyedpi-android/releases?per_page=20`
  with `If-None-Match` (ETag). A `304` costs nothing against the 60 req/h
  unauthenticated limit. Drafts are ignored; pre-releases only with the
  switch on.
- **ABI**: walks `Build.SUPPORTED_ABIS` in order (`arm64-v8a` →
  `armeabi-v7a` → `x86_64`), then `-universal.apk`, then a single `.apk`.
- **Download**: 8 parts at once into `cache/updates/`, because GitHub can be
  slow per connection. A dropped part continues where it stopped; one plain
  download is used if the server does not support ranges.
- **Background download**: a timed check that finds a new version downloads it
  before notifying (`UpdateChecker.check`). Skipped when *Download updates
  automatically* is off, while roaming, and on metered networks with Data Saver
  on. A verified APK keeps its hash in `<name>.apk.sha256`, so installing it
  later needs no second download.
- **Verify**: hashes the finished file and deletes it on a SHA-256 mismatch.
- **Install**: on Android 12+ a `PackageInstaller` session without user action
  (`UPDATE_PACKAGES_WITHOUT_USER_ACTION`); Android may still ask. Otherwise, or if
  the session cannot start, `FileProvider` + system installer. On Android 8+ the user is
  sent to *Install unknown apps* once and the install resumes on return.
- **Blocked networks**: while protection is on, update traffic is routed
  through the local bypass engine (the app itself is excluded from the VPN),
  falling back to a direct connection.
- **Fast detection**: a cheap probe of the public `releases.atom` feed (not the
  REST API, so no rate limit) runs every **5 minutes while protection is on**
  (inside the VPN service), every **15 minutes** in the background
  (JobScheduler job `1001`, the Android minimum; persisted, rescheduled on boot
  and after each app update), and each time the app opens (≤ once a minute).
  The full API check runs only when the feed shows a new tag, or every 12h.
  Android may delay background jobs in deep sleep (Doze); with protection on,
  the notification normally arrives within ~5 minutes of publishing.
  Turning *Check for updates automatically* off cancels all of this.
- **After the update**: `BootReceiver` gets `MY_PACKAGE_REPLACED`, shows *Updated to
  vX* and starts protection again if it was on. The version being replaced must
  already be v0.7.0 or newer for protection to come back.
- **Retry**: a failed or skipped background download is tried again after 30
  minutes.
- **Notification**: once per new tag (`last_notified_tag`), only if
  notifications are allowed. *Ready to install* when the APK is downloaded: a tap
  opens the installer. Otherwise *Update available*: a tap opens Updates and the
  **Update** action starts the download. The home banner can be dismissed per tag.
- **Older versions**: Android refuses lower versionCodes. The app downloads
  the chosen APK to `Downloads/GoodbyeDPI/`, then opens the uninstall screen;
  the user installs the saved file afterwards.

## 5. Testing OTA

1. **Simulate a release**: install a build with a lower version
   (`./gradlew installDebug -PversionName=0.1.9`), then push a test tag such
   as `v0.2.0-rc1` and turn on *Include pre-releases*.
2. **Check / banner**: open the app → the version pill turns emerald and the
   banner appears. *Later* hides the banner only.
3. **Checksum**: edit `SHA256SUMS.txt` on a test release (Edit → delete and
   re-upload a wrong file); the download must fail with "file was damaged"
   and nothing is installed.
4. **Notification**: clear app data for the `updates` prefs or run
   `adb shell cmd jobscheduler run -f io.github.srxnvseid.goodbyedpi 1001`;
   expect one *Ready to install* notification per tag. Tap → installer. With
   *Download updates automatically* off: *Update available*, tap → Updates.
5. **Downgrade**: on the newest version tap *Switch to v0.1.x* → file appears in
   `Downloads/GoodbyeDPI/`, then the uninstall screen opens.
6. **Signature mismatch**: install a debug build, then try *Update* to a
   release signed with the real key → the installer refuses; the app shows the
   uninstall-first hint.
