# CLAUDE.md

Before doing anything, read `docs/HANDOFF.md` in full, then `README.md`. The previous chat is in `chat/`.

- Reply in Russian, Cyrillic (the user writes Uzbek/Russian in Latin transliteration).
- Build: JDK 17, `gradlew.bat :app:assembleRelease`; copy the APK to `apk/huaweisplit.apk`.
- Every `adb ...` command is for the PC terminal, never inside `adb shell`. Say so every time.
- The car is user 11; `adb install` must be confirmed on the car screen.
- Collect device facts (logcat, dumpsys) before changing behaviour; do not ship guessed builds.
- No adb at runtime: the app must keep working after a reboot without any command.
- Launch bounds only for the 1/2 and 2/3 ratios the user chose to keep (2026-12-20): Huawei's 2px divider stays at x=640 regardless. The default 1/3 passes no bounds.
- The UI design is being drawn by the user; wait for it before redesigning screens.
