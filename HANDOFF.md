# Handoff: Walking Companion

Wear OS app for a Galaxy Watch 5 that times interval walks: walk ~3 min, rest ~30 s, repeat.

## Status (2026-11-28)

Working and verified end to end on the Wear OS emulator (`emulator-5554`, `sdk_gwear_arm64`). Not yet tested on the real watch.

## Requirements (from the user)

1. Tap a button → walk countdown starts from 3:00.
2. Vibrate when the walk countdown ends.
3. Tap a button → 30 s rest countdown starts.
4. Vibrate when the rest ends.
5. Choose: another walk, or end.
6. Settings screen to change the 3 min / 30 s defaults.
7. Total timer from the first start until the user ends the session.

All seven are implemented.

## How to build and run

There is no system JDK on this Mac (`/usr/bin/java` is Apple's stub). Use Android Studio's bundled JDK:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:assembleDebug
~/Library/Android/sdk/platform-tools/adb -s <device> install -r app/build/outputs/apk/debug/app-debug.apk
```

Or in Android Studio: pick the `app` run configuration, choose the device, then Run.

Devices seen on `adb devices`:

| Serial | Device |
| --- | --- |
| `emulator-5554` | Wear OS emulator (AVD `Wear_OS_XL_Round`, 480×480) |
| `adb-RFATA1W3VML-…_adb-tls-connect._tcp` | Real watch, model `SM-R920` (450×450), over wireless debugging |

## Code map

Everything lives in one file: `app/src/main/java/com/soroushfathi/walkingcompanion/presentation/MainActivity.kt`.

- **`Phase` enum** — the state machine: `IDLE → WALK → WALK_DONE → REST → REST_DONE → WALK …`, and any active phase → `FINISHED` via "End session".
- **`WearApp()`** — holds all state in `remember`. Two `LaunchedEffect`s:
  - total timer: ticks every 200 ms while a session is active;
  - interval countdown: keyed on `phase`. It runs for WALK/REST, vibrates, then moves to `*_DONE`.
  - Timing uses `SystemClock.elapsedRealtime()`, so it does not drift.
- **Settings** — stored in `SharedPreferences("walk_settings")` under keys `walk_minutes` (1–60, step 1) and `rest_seconds` (5–600, step 5). Back or swipe on the Settings screen returns to the timer (`BackHandler`).
- **Vibration** — `VibratorManager.defaultVibrator`. Walk end = two long pulses; rest end = three short pulses. Needs the `VIBRATE` permission (in the manifest).
- **UI** — Wear Compose Material3: `AppScaffold` → `ScreenScaffold` → `TransformingLazyColumn`, so content scrolls on round screens.

## Verified on the emulator

Settings set to 1 min / 5 s for a fast run:

- Settings: the steppers change values; Back returns to the timer; values persist.
- Start → countdown runs → **screen turned off mid-walk** → walk-end vibration still fired (confirmed in `dumpsys vibrator_manager`).
- Reopening the app restored the session ("Walk done", total 1:49).
- Rest → rest-end vibration fired → "Walk 1m" → "End session" → "Finished", total 2:10.

## Known limitations

1. **After the screen turns off, the watch returns to the watch face.** The timer keeps running and vibrates, but you reopen the app from the launcher to tap Rest/Walk. The fix is the Wear OS *Ongoing Activity* API plus a foreground service: it adds a tap-to-return icon on the watch face and protects the timer from being killed. Estimate: about 1–2 hours.
2. **Swiping right (back) on the timer screen closes the app and loses the session.** This is standard Wear behavior. The foreground-service fix above would solve it too.
3. **State lives only in memory.** If the OS kills the process during a long walk, the session is lost. This is unlikely for short walks but possible.
4. **No automated tests.** Verification so far is manual, on the emulator.

## Cleanup done in this session

- Removed the template's example Tile (`MainTileService`) and Complication (`MainComplicationService`), along with their manifest entries, `tile_preview.png`, `lint.xml`, and unused dependencies (tiles, protolayout, complications, guava, play-services-wearable). The originals are in commit `7349d7d` if you want a tile later.
- Deleted unused string resources.
- `MainActivity.kt`: merged two duplicate countdown loops into one, removed the double theme wrap and the API-level check that can't trigger (minSdk is 34), and fixed the Settings list using two different scroll states. The finished screen now shows the total time and has Start/Settings buttons.
- Stopped tracking `.idea/` (it was already in `.gitignore`).

## Chat history summary

1. Installed Claude Code plugins: `ponytail`, `mattpocock-skills`, `i-have-adhd` (the last one from the `ayghri/i-have-adhd` marketplace; enable it with `/i-have-adhd`, or always-on with `touch ~/.claude/.i-have-adhd-always`).
2. Built the timer from the Android Studio Wear OS template.
3. The first version had two bugs the user caught: a missing `setContent` import (it didn't compile), and the Settings button was never shown. Both were fixed once the build was run with Android Studio's JDK.
4. Set up git and made the first commit (`7349d7d`); the user then ignored `.idea` (`9059997`).
5. This cleanup pass: the template was removed, and the code was simplified and tested end to end on the emulator.

## Next step

Install on the real watch and do one real walk:

```bash
~/Library/Android/sdk/platform-tools/adb -s adb-RFATA1W3VML-Er3V1y._adb-tls-connect._tcp install -r app/build/outputs/apk/debug/app-debug.apk
```
