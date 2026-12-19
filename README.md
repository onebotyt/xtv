# Xstream TV Base Bridge & Launcher

[![Download Latest APK](https://img.shields.io/badge/Download-Latest%20APK-brightgreen?style=for-the-badge&logo=android)](https://github.com/onebotyt/xtv/releases/latest/download/tv-base-bridge.apk)

[View Latest Release](https://github.com/onebotyt/xtv/releases/latest) • [GitHub Actions Builds](https://github.com/onebotyt/xtv/actions)

Minimal Android TV base app designed to:
1. Connect over local Wi-Fi to your PC (`pc-bridge/bridge-server.ps1`) to exchange device info, installed app lists, and test commands.
2. Check & install wireless OTA updates directly from GitHub Releases.

## Folder Structure
- `app/` — Kotlin Android TV app (`com.onebotyt.tvlauncher`)
- `.github/workflows/build-apk.yml` — Builds `tv-base-bridge.apk` in GitHub Actions and publishes a Release on `v*` tags
- `pc-bridge/bridge-server.ps1` — Zero-dependency PowerShell HTTP server (runs on port `8765`, no Admin required)

## Quick Start
1. Push this repo to GitHub (`onebotyt/xtv`) and tag `v0.1.0-base` to auto-build the APK.
2. Download `tv-base-bridge.apk` from the GitHub Release (or Actions artifact) and install it on your TV box (USB drive or *Send Files to TV*).
3. Run the PC bridge:
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\pc-bridge\bridge-server.ps1
   ```
4. Open **TV Base Bridge** on the box, confirm the PC Bridge URL (`http://192.168.1.12:8765`), and click **1. Ping PC** then **2. Send Device Info**.
