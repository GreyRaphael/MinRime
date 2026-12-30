# MinRime

Minimalist **Android 16+ (`arm64-v8a`)** 26-key Full Pinyin & English IME powered by **librime** (`librime-lua` + `librime-octagram`).

## Highlights
- **Android 16+ / `arm64-v8a` only**: `minSdk = 36`, `targetSdk = 36`, 16 KB ELF aligned native libs, zero legacy compat bloat.
- **Lightweight shell APK**: no bundled gigabyte dictionaries; import community Rime Release ZIPs directly in Settings (first-class support for **`rime-wanxiang-lite.zip`**, plus `rime-ice`, `rime-frost`, `oh-my-rime`, and optional `.gram` models).
- **Zero dangerous permissions**: no vibration, no voice, no internet, no storage permission (import/backup via Android SAF).
- **Dark-only Material 3 UI** in English and Simplified Chinese.
- **Dual-layer 26-key keyboard**: tap for letter, swipe up for half-width digits/symbols; hold-and-slide Space to move cursor; optional Fuzzy Pinyin (`z↔zh`, `c↔ch`, `s↔sh`, `an↔ang`, etc.); automatic daily `userdb` learning & custom phrase management.
- **Built-in panels**: Settings, Quick Phrases (10 defaults + custom), Grouped Emoji, 3×5 Cursor Control, 50-item Clipboard History, 4×5 Grouped Symbols (with lock & paging), 123 Number Pad.

## Build

1. Build native `librime` (`arm64-v8a`, 16 KB aligned, requires NDK r28+):
   ```bash
   export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/28.0.13004108
   ./librime-build/build_android.sh
   ```
2. Build APK:
   ```bash
   ./gradlew assembleDebug
   ```
   Or trigger `.github/workflows/build.yml` on GitHub Actions.

## License
BSD 3-Clause (see [LICENSE](./LICENSE)).
