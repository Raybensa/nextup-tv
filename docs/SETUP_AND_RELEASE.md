# NextUp TV — Move to GitHub, Signing & Release Guide

This guide covers moving `nextup-tv` into its own standalone GitHub repository, setting up persistent APK signing, automating GitHub Releases, and sideloading onto Android TV boxes.

---

## Why GitHub Releases (vs. Firebase) for Sideloading

- **GitHub Releases** (recommended): Free, versioned (`v1.0.0`, `v1.0.1`), zero extra SDKs in the app, and gives a single permanent direct download URL:
  ```text
  https://github.com/<your-username>/nextup-tv/releases/latest/download/nextup-tv.apk
  ```
- **Firebase App Distribution**: Better for private beta testing (requires Google sign-in + invites), not ideal for host sideloading.
- **Firebase Hosting / Storage**: Only needed if you specifically want a branded `nextupkaraoke.com/tv.apk` URL; otherwise you can simply link/redirect from your NextUp Host Dashboard to the GitHub Release URL.

---

## Step 1: Move the Folder

Move `nextup-tv` out of `c:\nextup-karaoke` (the parent repo also ignores `/nextup-tv/` in its `.gitignore` as a safeguard):

```powershell
Move-Item -Path c:\nextup-karaoke\nextup-tv -Destination c:\nextup-tv
```

*(You can pick any destination outside `c:\nextup-karaoke`.)*

---

## Step 2: Create the GitHub Repository

1. Go to GitHub → **New repository**.
2. Name it `nextup-tv`.
3. Choose **Public** (easiest for direct APK sideloading with no GitHub login on TV boxes).
4. Leave **Add a README**, **.gitignore**, and **license** **unchecked** (they already exist).
5. Copy the repository URL (e.g. `https://github.com/<your-username>/nextup-tv.git`).

---

## Step 3: Initialize Git & Push

```powershell
cd c:\nextup-tv
git init
git branch -M main
git add .
git commit -m "Initial commit: NextUp TV Android kiosk app"
git remote add origin https://github.com/<your-username>/nextup-tv.git
git push -u origin main
```

`.gitignore` already excludes `local.properties`, `build/`, `.gradle/`, `.idea/`, `*.apk`, `*.aab`, and keystores.

---

## Step 4: Create a Release Signing Keystore (One Time)

Always sign release APKs with the **same persistent keystore** so hosts can install updates over an older version without uninstalling (which would wipe their saved TV URL). Store it **outside** the repo and back up the file and passwords safely (e.g., in a password manager):

```powershell
keytool -genkeypair -v -keystore C:\secure\nextup-tv-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias nextup-tv
```

---

## Step 5: Add GitHub Actions Secrets

Base64-encode the keystore file to your clipboard:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\secure\nextup-tv-release.jks")) | Set-Clipboard
```

In GitHub → **Settings → Secrets and variables → Actions → New repository secret**, add these 4 secrets:

| Secret              | Value                                                               |
| ------------------- | ------------------------------------------------------------------- |
| `KEYSTORE_BASE64`   | Base64 string from your clipboard                                   |
| `KEYSTORE_PASSWORD` | Keystore password you chose                                         |
| `KEY_ALIAS`         | `nextup-tv`                                                         |
| `KEY_PASSWORD`      | Key password you chose (same as keystore password if you hit Enter) |

These are consumed by `.github/workflows/release.yml` and `app/build.gradle.kts` (`KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). Local debug builds continue to work without any secrets.

---

## Step 6: Publish `v1.0.0` (Automated Build & Release)

```powershell
cd c:\nextup-tv
git tag v1.0.0
git push origin v1.0.0
```

GitHub Actions will:
1. Build a signed release APK with JDK 21 and Gradle `9.9.2`.
2. Delete the temporary decoded keystore (`if: always()`).
3. Rename the APK to `nextup-tv.apk` and publish a GitHub Release with auto-generated release notes.

Permanent sideload URL:
```text
https://github.com/<your-username>/nextup-tv/releases/latest/download/nextup-tv.apk
```

You can also run `.github/workflows/release.yml` manually via **Actions → Release APK → Run workflow** to produce a downloadable APK artifact without creating a release.

---

## Step 7: Sideload on an Android TV Box

1. Install **Downloader by AFTVnews** on the TV box.
2. Enter your permanent GitHub Releases URL (or generate a short numeric `aftv.news` code for it).
3. Download and install `nextup-tv.apk` (allow installing from Downloader if prompted).
4. Launch **NextUp TV**, scan the QR code on your phone (same Wi-Fi), paste the TV Queue URL from your NextUp Host Dashboard → Venues page, and tap **Display on TV**.

---

## Shipping Future Updates

- **NextUp Web TV Mode changes** (UI, themes, queue/competition/setlist logic, bug fixes): **No Android rebuild needed.** `nextup-tv` is a thin WebView shell loading the live hosted URL (`https://nextupkaraoke.com/queue?host=<hostId>&venue=<venueId>&mode=tv`), so TVs pick up updates automatically on next load/reload.
- **Native Android TV app changes** (kiosk behavior, pairing flow, remote controls, URL contract):
  1. Commit and push to `main` (no need to edit `build.gradle.kts` manually — GitHub Actions computes `versionName` and `versionCode` automatically from the tag).
  2. Push a new tag (e.g., `git tag v1.0.1 && git push origin v1.0.1`).
  3. Re-download from the same `releases/latest/download/nextup-tv.apk` URL on TV boxes to update in place while keeping the saved TV URL.
