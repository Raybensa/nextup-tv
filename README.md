# NextUp TV (Android TV / Android TV Box)

A lightweight native Android TV kiosk app for displaying your **NextUp Karaoke TV Screen** (`https://nextupkaraoke.com/queue?host=...&venue=...&mode=tv`) without fighting TV web browsers.

## Features
- **True Fullscreen Kiosk Mode**: Hides system bars, disables zoom/scrollbars, and keeps the screen awake (`FLAG_KEEP_SCREEN_ON`).
- **Phone-to-TV QR Setup (Zero Typing)**: On first launch (or when changing venues), the TV shows a QR code powered by a temporary local Wi-Fi server (`port 8765`). Scan it with your phone, paste the long TV Queue URL from your NextUp Host Dashboard, and tap **Display on TV**.
- **Auto-Fixes Missing `mode=tv`**: If you paste a regular `/queue?host=...&venue=...` link without `mode=tv`, the app automatically appends it.
- **Auto-Reconnect**: If Wi-Fi drops, a dark retry overlay appears and automatically reloads every 10 seconds and as soon as the connection returns.
- **TV Remote Friendly**: Press **Back** or **Menu** on the remote anytime to open a quick bar with **Reload**, **Change URL**, and **Hide**.
- **Android TV + Standard Android Support**: Appears on the Android TV Leanback home screen (with banner) and also works sideloaded on generic Android TV boxes, HDMI sticks, and tablets.

## How to Open & Build
1. Open the `nextup-tv` folder in **Android Studio**.
2. Wait for Gradle sync to finish.
3. Build a debug APK (`Build → Build Bundle(s) / APK(s) → Build APK(s)`) or run directly on your Android TV box / emulator.

## Note on Venue Wi-Fi
The built-in QR setup works when your phone and TV box can talk on the same Wi-Fi network. If a venue uses **AP/client isolation** (blocking phone-to-TV traffic), you can:
- Use **Enter URL Manually** (e.g., via the Google TV / Android TV Remote phone app keyboard), or
- Add a **6-digit cloud pairing code** in NextUp Karaoke (Phase 2) so pairing works across any network.
