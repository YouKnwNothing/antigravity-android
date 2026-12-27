# Antigravity for Android (Unofficial Open-Source Client)

**Made on Orchestrator Gemini 4 Neon Extra High** · Powered by **Google Antigravity** & **Mozilla GeckoView 153 (`arm64-v8a`)** · **MIT License**

> **Disclaimer & Attribution:** This is an **unofficial, non-commercial, 100% open-source** community Android wrapper shared transparently so anyone can inspect every line of code and safely use **Google Antigravity** (`https://antigravity.google.com`) on Android phones and tablets until Google releases an official Android app. **All credit for Google Antigravity — the platform, web application, branding, and icons — belongs to Google LLC and Google DeepMind.** **Made on Orchestrator Gemini 4 Neon Extra High** (full credit to **Google** and **Google Neon**) on top of **Mozilla GeckoView (`MPL-2.0`)**. This project is **not affiliated with, endorsed by, or sponsored by Google LLC**. Google and Antigravity are trademarks of Google LLC.

A focused, privacy-hardened, zero-chrome Android wrapper powered by unmodified **Mozilla GeckoView 153 (`arm64-v8a`)**. Every line of code is open for inspection in just four Java classes (`AntigravityApp.java`, `MainActivity.java`, `SecurityGuard.java`, `NotificationDismissReceiver.java`).

---

## Why It's Safe & Fully Transparent

- **Unmodified Mozilla GeckoView 153 (`arm64-v8a`)**: Renders `https://antigravity.google.com` directly with **zero User-Agent spoofing** and **zero credential interception**. Google Sign-In, 2FA, Workspace SSO, and Passkeys/FIDO2 authenticate directly with `accounts.google.com` inside GeckoView.
- **Zero Analytics, Telemetry, Ads, or Third-Party SDKs**: Inspect [`app/build.gradle`](app/build.gradle) — the entire dependency tree consists solely of:
  - `androidx.appcompat:appcompat:1.7.0`
  - `androidx.biometric:biometric:1.1.0`
  - `androidx.core:core:1.15.0`
  - `org.mozilla.geckoview:geckoview-arm64-v8a:153.0.20260810162159`
- **Strict HTTPS-Only Domain Lock**:
  - `android:usesCleartextTraffic="false"` with [`network_security_config.xml`](app/src/main/res/xml/network_security_config.xml) (`cleartextTrafficPermitted="false"`, system trust anchors only).
  - Locked to `antigravity.google.com` and required Google Account Sign-In / OAuth / Workspace SSO / API / static infrastructure hosts; no editable URL bar; blocks external browsing and general Google Search/Maps/News/Shopping redirects.
- **Hardware-Backed Device Protection**:
  - **Biometric / Device PIN Lock**: Cold-start lock + automatic re-lock after 60 seconds in the background (with masked `GeckoView` preventing hardware keyboard input behind the lock screen and fail-closed `BiometricPrompt` handling).
  - **Android Hardware Keystore Seal**: Non-exportable AES-256-GCM key backed by StrongBox (API 28+) with automatic hardware TEE fallback.
  - **Screen & Backup Hardening**: `FLAG_SECURE` enforced on both the main Activity and every native dialog `Window` (blocking Recents thumbnails and unauthorized screen capture), `android:allowBackup="false"`, `android:fullBackupContent="false"`, and `VISIBILITY_PRIVATE` notifications with redacted lock-screen content.
  - **Runtime APK Signature Verification**: Constant-time SHA-256 single-signer check against `BuildConfig.EXPECTED_SIGNER_SHA256` on official release builds to detect unauthorized repackaging (see [`SECURITY.md`](SECURITY.md)).

---

## Features

- **Full-Screen Zero-Chrome Experience**: Edge-to-edge dark theme (`#0A0A0D`), `DISPLAY_MODE_STANDALONE`, zero URL bar, and zero white launch/recovery flashes (`coverUntilFirstPaint`).
- **Keyboard-Above-Composer IME Layout**: Unified `WindowInsetsCompat.Type.ime()` + cutout handling across Android 8–16 without 120Hz surface flicker.
- **Smart Swipe-Back Navigation**: Exits fullscreen media or OAuth popups first, navigates within Antigravity, never drops you back into a Google Login redirect loop, and cleanly minimizes to Home while keeping your live session in memory.
- **Native "Attach to Antigravity" Picker & Fast Non-Freezing Uploads**: Dark native bottom sheet offering **Photos & Videos** (Android Photo Picker on API 33+ and backported API 30–32), **Take Photo**, **Record Video**, and **Files & Drive**, with automatic Samsung/Android HEIC/HEIF-to-JPEG transcoding, Google Drive virtual document export (`openTypedAssetFileDescriptor`), magic-byte MIME detection, off-UI-thread streaming, and `webkitdirectory` folder uploads.
- **Voice Mode & Media**: Full `onMediaPermissionRequest` support for microphone (`RECORD_AUDIO`) and camera (`CAMERA`), plus trusted autoplay audio playback.
- **Google Passkeys & FIDO2 Security Keys**: Full `GeckoRuntime.ActivityDelegate` wiring for WebAuthn / FIDO2 sign-in sheets.
- **Direct Artifact Downloads & Saved Artifacts Manager (Zero New Permissions)**: Save web downloads (`https://`, `blob:`, `data:`), long-pressed links & media (`Save image`/`video`/`audio`, `Download file`), highlighted text/code (`Save file` directly in Android's text-selection toolbar), or clipboard snippets (`+ Clipboard` / launcher shortcut) straight to **`Downloads/Antigravity/`** with 120s timeout, lossless 4 KB magic-byte/UTF-8 format sniffing, tappable **`Saved <file> · Open · All`** bottom pill, **Share** notification action, and a native dark **Saved Artifacts** bottom sheet (**Open**, **Share**, **Delete**, plus **Keep Screen Awake** toggle, **Reload**, and **Lock Now**).
- **Auto-Reconnect & Dynamic App Shortcuts**: Automatically reloads when Wi-Fi or mobile data returns on the offline screen (`ConnectivityManager.NetworkCallback`), plus long-press launcher shortcuts (*Saved Artifacts*, *Save Clipboard*, *Reload*, *Lock Now* — strictly gated behind biometric unlock).
- **Native Dark Dialogs & Controls**: Dark `AlertDialog`, `<select>` with `<optgroup>` headers & disabled states, `DatePickerDialog` / `TimePickerDialog`, Web Share sheet, `Keep Screen Awake`, and smooth tablet / Samsung DeX ergonomics.

---

## Permissions Audit

Every permission declared in [`app/src/main/AndroidManifest.xml`](app/src/main/AndroidManifest.xml) (plus biometric permissions merged from `androidx.biometric`):

| Permission | Purpose |
| --- | --- |
| `INTERNET` | Connect to `https://antigravity.google.com` and Google authentication endpoints (HTTPS only). |
| `ACCESS_NETWORK_STATE` | Allow GeckoView to detect connectivity changes and recover offline sessions cleanly. |
| `POST_NOTIFICATIONS` | Deliver web task alerts and download-complete notifications on Android 13+ (requested at most once; redacted on lock screen). |
| `RECORD_AUDIO` | Runtime-gated microphone access for Antigravity Voice Mode (`getUserMedia` on Antigravity origins only). |
| `CAMERA` | Runtime-gated camera access for Voice/video calls and HTML camera photo/video capture (`<input type="file" capture>`). |
| `WAKE_LOCK` | Used with `FLAG_KEEP_SCREEN_ON` and GeckoView media/runtime lifecycle while actively using Antigravity. |
| `VIBRATE` | Notification vibration feedback for task alerts. |
| `USE_BIOMETRIC` / `USE_FINGERPRINT` | Merged by `androidx.biometric:biometric:1.1.0` for the local Biometric / Device PIN app lock screen. |

*(No contacts, SMS, call logs, location, background location, or broad external storage permissions are requested.)*

---

## Verify the Release APK Yourself

Before installing a release APK from GitHub Releases, verify both its file hash and its cryptographic signing certificate:

- **Latest Release File**: `Antigravity-App-v1.4.0-release.apk` (`com.antigravity.app`, `versionCode 4`, `183.17 MB` / `192,070,147` bytes)
- **Expected APK SHA-256**:
  ```text
  57e935d61369a45c81dcbb57a705c72d9cb7eb99efd4443b9546fc674bbf0c4b
  ```
- **Expected Signing Certificate SHA-256** (RSA-4096, v1+v2+v3):
  ```text
  a776bfa29c7cb0ac9ae4e0e7bd374cf734985235c0546443cfcfbd7e384184ef
  ```

### Verify File Hash

**macOS / Linux:**
```bash
sha256sum Antigravity-App-v1.4.0-release.apk
```

**Windows (PowerShell):**
```powershell
Get-FileHash Antigravity-App-v1.4.0-release.apk -Algorithm SHA256
```

### Verify Cryptographic Signature

```bash
apksigner verify --verbose --print-certs Antigravity-App-v1.4.0-release.apk
```

Confirm `Verifies`, `Number of signers: 1`, and that `Signer #1 certificate SHA-256 digest` matches `a776bfa29c7cb0ac9ae4e0e7bd374cf734985235c0546443cfcfbd7e384184ef`.

---

## Build From Source

### Prerequisites

- **JDK 21** (`JAVA_HOME` pointing to a JDK 21 installation)
- **Android SDK** with **Android 16 (`compileSdk 36`)** and Build-Tools `36.0.0` (`ANDROID_HOME` set, or `local.properties` with `sdk.dir=...`)
- **Target Device**: `arm64-v8a` Android 8.0+ (API 26–36)

### Debug Build (No Keystore Required)

```bash
./gradlew assembleDebug
```

*(On Windows PowerShell, use `.\gradlew.bat assembleDebug`.)*

Output: `app/build/outputs/apk/debug/app-debug.apk`

### Signed Release Build (With Your Own Keystore)

1. Copy [`keystore.properties.example`](keystore.properties.example) to `keystore.properties` (which is gitignored) and fill in your keystore path, alias, passwords, and optional certificate SHA-256 fingerprint (leave `signerSha256` blank to disable runtime certificate pinning on personal builds).
   - You can also supply credentials via environment variables: `ANTIGRAVITY_STORE_FILE`, `ANTIGRAVITY_STORE_PASSWORD`, `ANTIGRAVITY_KEY_ALIAS`, `ANTIGRAVITY_KEY_PASSWORD`, and `ANTIGRAVITY_SIGNER_SHA256`.
2. Build the minified, resource-shrunk release APK:
   ```bash
   ./gradlew assembleRelease
   ```
3. Output: `app/build/outputs/apk/release/app-release.apk`

*(Running `./gradlew assembleRelease` without `keystore.properties` or signing environment variables succeeds cleanly and produces an unsigned release APK with `EXPECTED_SIGNER_SHA256=""`.)*

---

## Credits & Attribution

This is an unofficial, non-commercial, 100% open-source community wrapper shared transparently so people can inspect every line and safely use Google Antigravity on Android until Google releases an official Android app. Full credit belongs to:

- **Google LLC & Google DeepMind** — Creators of **Google Antigravity** (`https://antigravity.google.com`), including the entire Antigravity platform, web application, branding, and icons. All Google and Antigravity trademarks, logos, and intellectual property belong to Google LLC.
- **Google Neon — Made on Orchestrator Gemini 4 Neon Extra High** — Full credit to Google and Google Neon for engineering, bytecode auditing, security hardening, and co-building this open-source Android wrapper.
- **Mozilla** — Creators of the open-source **GeckoView** browser engine (licensed under the Mozilla Public License 2.0, `MPL-2.0`).

---

## License

MIT License — see [`LICENSE`](LICENSE).
