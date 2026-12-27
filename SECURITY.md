# Security Policy

## Architecture & Threat Model

Antigravity for Android is designed as a minimal, auditable, domain-locked browser shell over unmodified **Mozilla GeckoView 153 (`arm64-v8a`)**:

- **Zero Credential Interception**: Authentication, session cookies, 2FA, and Passkeys/FIDO2 are handled directly between Mozilla GeckoView and Google's HTTPS servers (`accounts.google.com` / `antigravity.google.com`). The Android wrapper never reads passwords, OAuth tokens, cookies, or page DOM content.
- **Transport Security**: Cleartext HTTP is disabled at both the platform level (`android:usesCleartextTraffic="false"` and [`network_security_config.xml`](app/src/main/res/xml/network_security_config.xml)) and the navigation allowlist level (HTTPS-only network URLs; system CA trust anchors only).
- **Domain Isolation**: Navigation and popup `GeckoSession`s are restricted to `antigravity.google.com` and required Google authentication/API/static hosts. External sites and general-browsing Google properties (Search, Maps, News, Shopping, etc.) are denied.
- **Local Device Hardening**:
  - **Biometric / PIN Lock**: Protects access on cold start and after 60 seconds in the background. Fails closed on prompt launch errors, masks `GeckoView` (`INVISIBLE` + focus cleared) while locked, and defers page loading, notification clicks, and JS prompts until unlocked.
  - **Hardware Keystore Seal**: Verifies a non-exportable 256-bit AES-GCM key in Android Hardware Keystore (StrongBox on API 28+ with automatic TEE fallback). If hardware seal verification fails, the background re-lock grace period tightens to `0 ms`.
  - **Screen & Notification Privacy**: `FLAG_SECURE` is set on both `MainActivity` and every native dialog `Window`. Web and download notifications use `VISIBILITY_PRIVATE` with redacted lock-screen text. Cloud/ADB backups are disabled (`allowBackup="false"`, `fullBackupContent="false"`).
  - **Single-Signer Runtime Integrity Check**: Official release builds pin `BuildConfig.EXPECTED_SIGNER_SHA256` and perform a constant-time SHA-256 check (`MessageDigest.isEqual`) enforcing `signers.length == 1`. Repackaged APKs signed by another key halt before initializing GeckoView.

## Official Release Signing Certificate

Official pre-built release APKs published under `com.antigravity.app` are signed (APK Signature Schemes v1, v2, and v3) with a single RSA-4096 key:

- **Subject DN**: `CN=Antigravity Browser, OU=Mobile, O=Antigravity, L=Local, ST=CA, C=US`
- **Certificate SHA-256 Fingerprint**:
  ```text
  a776bfa29c7cb0ac9ae4e0e7bd374cf734985235c0546443cfcfbd7e384184ef
  ```

### Independent Verification Commands

Verify signature authenticity and certificate fingerprint using Android SDK `apksigner`:

```bash
apksigner verify --verbose --print-certs Antigravity-App-v1.4.0-release.apk
```

Verify file integrity (`v1.4.0` release APK):

```bash
# Expected: 57e935d61369a45c81dcbb57a705c72d9cb7eb99efd4443b9546fc674bbf0c4b
sha256sum Antigravity-App-v1.4.0-release.apk
```

Verify 4KB / 16KB ELF alignment:

```bash
zipalign -c -v -P 16 4 Antigravity-App-v1.4.0-release.apk
```

## Reporting a Vulnerability

If you discover a security issue (such as a domain-lock bypass, lock-screen bypass, file-access flaw, or signature check bypass):

1. **Please do not open a public issue with exploit details before a fix is available.**
2. Use **GitHub Security Advisories** ("Report a vulnerability" in the repository's **Security** tab) to report the issue privately with reproduction steps, affected version, and Android OS version.
3. We aim to acknowledge reports promptly and publish a verified fix and updated release notes once confirmed.
