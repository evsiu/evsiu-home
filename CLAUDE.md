# evsiu Home: instructions for Claude
Read README.md first. This is a separate project from evsiu Media (`evsiu/evsiu-cinema`).
- Run `GRADLE_HOME=/opt/gradle core/localtest/run-local-tests.sh` before every commit; the Android module builds in CI only.
- `core/src/main/kotlin/com/evsiu/home/core/home/HomeLink.kt` is a contract shared with evsiu Media: keep both copies identical.
- Target box: Zidoo Z9X 8K, Android 11 (API 30), 32-bit userspace, no working ADB. No RenderEffect (API 31): glass is a pre-blurred backdrop.
- No Apple names, SF fonts, SF Symbols or Apple art in the UI. Never commit keystores or secrets.
- Publishing an APK to the server needs Edison's explicit OK each time.
