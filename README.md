# evsiu Home

The Apple-TV-style home screen for Edison's Zidoo Z9X 8K. It is its own Android app (`com.evsiu.home`) and its own
project, separate from **evsiu Media** (the streaming app, repo `evsiu/evsiu-cinema`). It was moved out of that repo on
20 Dec 2026 (last in-repo version: evsiu-cinema `claude/project-thread-ntqwcz` @ da9591c, build 277).

## What it does
- Home screen (HOME + DEFAULT launcher): full-bleed top shelf from evsiu Media's Continue Watching, glass dock of apps,
  hold OK on a tile for its menu, Menu = Control Center (or Up to the time at the top right, then OK), and a full-screen Settings page (Dolby Vision mode, device info,
  software update, hidden settings screens).
- Updates itself from evsiu Media's server: `GET <server>/api/app/android/latest?engine=home` every 6 h or Control
  Center > Software update (needs "Install unknown apps" for evsiu Home once).
- Sends its own crash / freeze / frame-time reports to `POST <server>/api/diag` (read with admin `GET /api/diag`).

## How it talks to evsiu Media
Only through `core/.../home/HomeLink.kt`: evsiu Media's `HomeLinkProvider` (authority `<media package>.homelink`)
answers `config`, `deviceInfo` and `setDv`, and only to apps signed with the same key. **HomeLink.kt is a contract
copied in both repos: change both together.** The web session and server address come from evsiu Media, so evsiu Media
must be opened once first.

## Build
- CI (`.github/workflows/android.yml`): `:core:test`, `:app:lintRelease`, `:app:assembleRelease`, signed with the same
  keystore as evsiu Media (4 repo secrets: ANDROID_KEYSTORE_BASE64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS,
  ANDROID_KEY_PASSWORD). Pushes to `main` update the `home-latest` prerelease (`evsiu-home.apk` + `SHA256SUMS-home`).
- Version: people see evsiu Media's release number, the same on every device; a build between releases adds its run number for the
  logs (`0.18.8-41`). Each evsiu Media release builds evsiu Home again from `home-latest`'s code under its own number, so every
  change merged here goes out with the next release. Version code = minutes since 1970 (an update must have a higher code).
- Every push also runs on an emulated Android 11 TV (`scripts/emulator-check.sh`: remote keys, focus after each press,
  photos of every page); `home-latest` only moves when that passes.
- Core tests without Gradle or network: `GRADLE_HOME=/opt/gradle core/localtest/run-local-tests.sh`.

## Getting a build to the box
- USB stick: install `evsiu-home-<version>.apk` with the Zidoo file manager.
- In-app update: put the APK into evsiu Media's server APK folder (`ANDROID_APK_DIR`) as `evsiu-home-<version>.apk`;
  the server serves it as kind "home" (never as the TV app). Publishing needs Edison's OK.
