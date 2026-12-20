# NextUp TV — Agent Context & Handoff Notes

This folder is the **standalone Android TV kiosk app** (`com.nextupkaraoke.tv`) for **NextUp Karaoke**. It is designed to live in its own GitHub repository (`nextup-tv`), separate from the Next.js web app.

Before making changes, read:
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — full architecture, class roles, TV URL contract, and security notes.
- [docs/SETUP_AND_RELEASE.md](docs/SETUP_AND_RELEASE.md) — GitHub repo setup, release signing secrets, automated tag releases, and sideloading.

## Key Rules
- **Keep this app a thin WebView shell.** Never duplicate NextUp Karaoke UI, themes, queue logic, or Firebase client code in Kotlin. The live web page (`https://nextupkaraoke.com/queue?host=<hostId>&venue=<venueId>&mode=tv`) is the single source of truth.
- **Stable release filename:** Always keep the GitHub Release asset named `nextup-tv.apk` so the permanent URL (`.../releases/latest/download/nextup-tv.apk`) and AFTVnews Downloader code **`9348294`** never break.
- **Automated versioning:** Do **not** manually bump `versionCode`/`versionName` in `app/build.gradle.kts` for releases. `.github/workflows/release.yml` automatically sets `APP_VERSION_NAME` and `APP_VERSION_CODE` from the pushed `v*` Git tag (e.g. `v1.0.1` → `10001`).

## Current State (as of handoff)
- **Built & verified** (`assembleDebug` passes cleanly with zero warnings, JDK 21, Gradle `9.9.2`, AGP `9.1.1`, `compileSdk` 36.1 / `targetSdk` 36 / `minSdk` 24).
- **Branded assets in place:**
  - `assets/nextup-tv-logo.png` (1024×1024 logo with NextUp purple mic + `TV` pill)
  - `app/src/main/res/drawable-nodpi/tv_banner.png` (640×360 Leanback TV banner)
  - `app/src/main/res/drawable-nodpi/ic_launcher_foreground_img.png` (432×432 adaptive icon foreground)
- **6-digit cloud pairing code (primary):** `SetupActivity` + `TvCloudPairing` requests a 6-digit single-use code (`POST https://nextupkaraoke.com/api/tv-pair`) backed by Firestore `tvPairingCodes/{code}` (server-owned via Admin SDK, 10-min expiry, random `pollSecret`). Host enters the code in **Host Dashboard → Venues → Send to TV** (`POST /api/tv-pair/claim`). TV polls every 2.5s and saves the returned URL automatically — works from PC or phone and across AP/client-isolated venue Wi-Fi.
- **Local QR & Manual URL (fallbacks):** `TvPairingServer` (embedded HTTP server on port `8765`, random 6-hex-char session token) + offline ZXing QR code (`QrGenerator`), toggled via **Local QR** (now shows full `?t=<token>` URL so PC browsers can open it directly too). Auto-appends `mode=tv` if missing.
- **TV kiosk mode:** `MainActivity` with sticky immersive fullscreen, `FLAG_KEEP_SCREEN_ON`, `textZoom = 100`, stripped mobile UA tokens, `ConnectivityManager.NetworkCallback` auto-retry (10s timer), `onRenderProcessGone` recovery, and D-pad quick menu (**Back** / **Menu**).
- **Version label:** Shown subtly on both the Setup screen and the Quick Menu bar via `TvPrefs.getAppVersionLabel(context)`.
- **Viewport scaling (Xiaomi TV Box tested):**
  - Android TV boxes typically report 1920×1080 at `2x` density (`xhdpi`), yielding a `960×540` CSS viewport unless overridden.
  - `MainActivity.applyDesktopViewport()` injects `<meta name="viewport" content="width=<target>, user-scalable=no">` on both `onPageCommitVisible` and `onPageFinished`.
  - Current presets in `TvPrefs.kt`: `1920, 1800, 1720, 1680, 1600, 1440, 1280, 0` (default **`1720`** — chosen because on Xiaomi TV Box, `1920` looked slightly smaller than a fullscreen desktop browser and `1600` looked slightly larger).

## Pending / Agreed Next Ideas
1. **Simplify the Scale button for non-tech karaoke hosts:** Replace the 8 pixel presets (`1920p`, `1800p`, …) with **3 human-friendly labels** once the user confirms the sweet spot on their Xiaomi TV Box:
   - `Size: Compact` (`1920`)
   - `Size: Normal` (`1720` or whatever wins)
   - `Size: Large` (`1440`)
2. **Long-term web-side improvement:** Tune the NextUp web app's TV Mode layout with viewport-relative sizing (`100vh` / `clamp()`) so no Android scale override is needed at all.
3. **Phase 2 (if venue Wi-Fi blocks phone-to-TV traffic):** Add a 6-digit Firestore cloud pairing code so hosts can pair across AP/client-isolated networks.

## Common Commands
- Debug build (from repo root):
  ```powershell
  gradle assembleDebug
  ```
- Release (GitHub Actions builds & signs automatically via secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`):
  ```powershell
  git tag v1.0.2
  git push origin v1.0.2
  ```
- While still testing, force-moving an existing tag rebuilds that same release:
  ```powershell
  git tag -f v1.0.1
  git push -f origin v1.0.1
  ```
