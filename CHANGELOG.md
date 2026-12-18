# Changelog

All notable changes to Antigravity for Android are documented in this file.

## [1.3.3] - 2026-12-18 (`com.antigravity.app`, `versionCode 3`)

### Fixed & Improved
- **Native Dark "Attach to Antigravity" Bottom Sheet & Photo Picker**:
  - Replaced single-mode picker routing with a zero-dependency native dark bottom sheet (`Photos & Videos`, `Take Photo`, `Record Video`, `Files & Drive`) for image, visual, mixed, and `*/*` file prompts while keeping `FOLDER`, explicit `capture`, and document-only prompts direct.
  - Enabled Android Photo Picker (`ACTION_PICK_IMAGES`) on Android 13+ (API 33+) and backported Android 11–12 (`SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2`), omitting `setType()` on mixed visual prompts so both photos and videos appear, with clean API 26–32 fallbacks and `canResolveIntent` camera availability checks.
- **UI-Thread `FilePrompt.confirm()` & Active Session Ordering**:
  - Moved `FilePrompt.confirm()` onto the main UI thread (leaving only `Type.FOLDER` off-UI-thread) to eliminate unsynchronized `PromptStorage.mPrompts` / `BasePrompt` thread races in GeckoView 153, ensuring `displayed.setActive(true)` before `confirm()` and `80ms` deferred composer focus restoration.
- **Samsung / Android HEIC & HEIF Auto-Transcode**:
  - Automatically transcodes `.heic` / `.heif` images to JPEG (API 28+ `ImageDecoder` software allocator, max `4096px` long edge, OOM `sampleSize=2` retry, JPEG quality 92, temporary `.heic` cleanup) off the UI thread so web uploads and previews work reliably in GeckoView 153.
- **Accurate File Extension & Magic-Byte MIME Detection**:
  - Normalized extensions to lowercase and validated trailing extensions against a comprehensive MIME map (fixing files with dots in their basename like `v1.3.3.screenshot`) with 32-byte header magic-byte sniffing (`PNG`, `JPEG`, `GIF`, `WEBP`, `HEIC`/`HEIF`, `PDF`, `MP4`) so GeckoView's `File.createFromFileName` assigns accurate DOM `file.type`.
- **Google Drive Virtual Documents, `ClipData`, Camera & Handoff Reliability**:
  - Added `getStreamTypes()` + `openTypedAssetFileDescriptor()` fallback for virtual Drive documents, fixed `ClipData` fallback ordering, and added partial-failure feedback (`"Could not attach X of Y files"`).
  - Fixed chained camera permission-to-launch 600ms stranded-flow cancellation race via `AntigravityApp.markInternalActivityPaused()` / `wasInternalActivityPausedOnce()`.
  - Prevented picker-handoff prompt wedging via `ActivePromptHandle` dismissal tracking.
  - Added camera inline `Bitmap` extra (`"data"`) fallback to JPEG and a strict HTTP `2xx` status guard on authenticated long-press image saves.
  - Added unified `FileAcceptSpec` MIME parser supporting `.webp`, `.gif`, `.heic`, `.heif`, `.avif`, `.svg`, and blank `mimeTypes=[""]` prompts.

## [1.3.2] - 2026-12-14 (`com.antigravity.app`, `versionCode 2`)

### Fixed & Improved
- **Single-`GeckoView` Popup Architecture**: Replaced the hidden secondary `GeckoView` with a single shared `GeckoView` under a toggleable 48dp popup header bar, eliminating `DecorView` keyboard inset hijacking, `SurfaceView` Z-order conflicts, and live `InputMethodManager` focus theft warnings.
- **Background Process Recovery (`onKill`/`onCrash`)**: Fixed permanent black screen after aggressive OEM background freezing (e.g., Samsung Freecess) by calling `releaseSession()` prior to reopening `GeckoSession` and re-binding `SurfaceInfo`, while guarding recovery on `Lifecycle.State.STARTED`.
- **Off-UI-Thread Cloud & Multi-File Uploads**: Moved `ContentResolver` display-name queries and `openInputStream()` completely off the main UI thread onto a 2-thread pool with UUID batch directories, 24h cold-start/reset cache cleanup, and video capture (`ACTION_VIDEO_CAPTURE`) support.
- **Google Passkeys & FIDO2 Security Keys**: Wired `GeckoRuntime.ActivityDelegate` via `StartIntentSenderForResult` so WebAuthn / FIDO2 sign-in sheets work without `IllegalStateException`.
- **Biometric Lock, Focus & Privacy Hardening**:
  - Eagerly initialized `BiometricPrompt` in `onCreate()` to preserve callbacks across Activity recreations.
  - Masked `GeckoView` (`INVISIBLE` + focus cleared) while locked and when returning >60s after an abandoned picker.
  - Added `onPause()` cancellation for stranded-flow cleanup, `onWindowFocusChanged(true)` focus/insets re-sync, and a persisted once-only guard on `POST_NOTIFICATIONS`.
  - Added `VISIBILITY_PRIVATE` + redacted lock-screen text on web & download notifications and `FLAG_SECURE` on every native dialog `Window`.
  - Added direct TEE fallback on StrongBox `Cipher.init()` failure and retryable hardware seal checks.
- **Downloads, Context Menu & Dialogs**:
  - Preserved literal `+` in `data:` URIs and RFC 5987 `Content-Disposition` filenames (`Uri.decode`), streamed base64 via `Base64InputStream` (100 MB cap), inferred MIME types from extensions for `application/octet-stream`, and added download-start feedback.
  - Enabled long-press **Save image** for authenticated `https://` images via `GeckoWebExecutor`.
  - Upgraded `<select>` dialogs with `<optgroup>` headers and properly disabled non-clickable rows; fixed Java `Calendar` month-rollover bug on the 29th–31st; allowed Workspace SSO (`/a/`), `/sorry`, and trusted Google subframe autoplay; blocked offline-overlay hijacking on disallowed custom URI schemes; disabled external `ACTION_PROCESS_TEXT` actions; added `navigation|layoutDirection` for tablet/DeX ergonomics.

## [1.3.1] - 2026-12-14 (`com.antigravity.app`, `versionCode 1`)

- Migrated package ID to `com.antigravity.app` (`FileProvider` `com.antigravity.app.fileprovider`, dynamic `BuildConfig.APPLICATION_ID` notification actions/extras) for clean side-by-side installation free of legacy debug-build conflicts.
- Added explicit R8 keep rule for `androidx.core.content.FileProvider`.

## [1.3.0] - 2026-12-14 (`com.antigravity.browser`, `versionCode 7`)

- Resolved 25 lifecycle, lock-screen, and GeckoView interactive issues:
  - Fixed warm-reopen black screen, fail-closed `BiometricPrompt`, deferred loading/notifications while locked, clickable/z-ordered overlays, and R8 keep rules for `BiometricFragment`/`FingerprintDialogFragment`/`BiometricViewModel`.
  - Moved `WebNotificationDelegate` (with `notification.show()` and `NotificationDismissReceiver`), history state, and permission callbacks to process scope (`AntigravityApp`).
  - Added `onMediaPermissionRequest` (Voice Mode mic & camera), authenticated `WebResponse.body` streaming downloads (`https:`, `blob:`, `data:`), camera photo capture, `webkitdirectory` folder upload, fullscreen mode, `DateTimePrompt`, `SharePrompt`, `PopupPrompt`, `FolderUploadPrompt`, `BeforeUnloadPrompt`, `RepostConfirmPrompt`, `ColorPrompt`, explicit `BasicSelectionActionDelegate`, `DISPLAY_MODE_STANDALONE`, and disabled auto-zoom / double-tap zoom.

## [1.2.1] - 2026-12-14 (`com.antigravity.browser`, `versionCode 6`)

- Eliminated UI-thread freeze during photo/file attachments by copying `content://` URIs asynchronously to `file://` cache URIs for O(1) resolution in GeckoView, adding Android 13+ Photo Picker, `<queries>`, and a non-blocking attaching pill.

## [1.2.0] - 2026-12-14 (`com.antigravity.browser`, `versionCode 5`)

- Added hardware-backed Biometric / Device PIN lock screen (cold start + 60s background timeout), Android Hardware Keystore StrongBox/TEE AES-256-GCM seal, runtime APK signing certificate verification, and `FLAG_SECURE`.

## [1.1.0] - 2026-12-14 (`com.antigravity.browser`, `versionCode 4`)

- Added swipe-back login exit protection, process-scoped `GeckoSession`, `onCrash`/`onKill` recovery, dark native JS prompts, HTTPS downloads, `allowBackup="false"`, `usesCleartextTraffic="false"`, `network_security_config.xml`, R8 minification/log stripping, and RSA-4096 release signing.

## [1.0.0 – 1.0.2] - 2026-12-14 (`com.antigravity.browser`, `versionCode 1–3`)

- Initial Mozilla GeckoView 153 (`arm64-v8a`) dark-themed Antigravity browser with adaptive icons, edge-to-edge IME keyboard resizing, Google Auth allowlist, and gesture-gated domain-lock toast.
