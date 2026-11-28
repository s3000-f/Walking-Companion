# Handoff: Walking Companion

Interval-walking timer for Wear OS, built for the user's Galaxy Watch 5 Pro (SM-R920). **README.md** is the source of truth for features, usage, build steps, architecture and project layout. **git log** is the history. This file holds what neither shows: the current state, what's next, and the lessons behind the code.

## State (2026-11-28)

- **v1.0 is released.** It's on GitHub as a release with a signed APK, and the user's watch runs that signed release build.
- **Heart rate & steps are verified only on the emulator,** with synthetic sensors. Real-sensor accuracy is unknown.
- **All 15 unit tests pass.** Release builds were exercised on the emulator: full session, summary, history, and restore after a force-stop.
- **Repo:** `git@github.com:s3000-f/Walking-Companion.git`, branch `main`. Local and remote are identical.

## Next steps

1. **Real-walk check.** The user walks with heart rate & steps on.
   - Done when the per-session step count and average heart rate have been compared against Samsung Health for the same walk, and the result is written below under *Real-watch results*.
   - Also done when the user has confirmed or retuned the 20 s reminder interval and the vibration strength.
2. **Commercial contact in README.** Waiting on the user. The License section says "contact the author" with no contact method. Done when the user has chosen a channel (GitHub issues, email, or profile) and it is in the README.
3. **Revoke the `delete_repo` scope.** The user runs `gh auth refresh -h github.com -r delete_repo`; it needs a browser, so they must run it themselves. Done when `gh auth status` no longer lists `delete_repo`.

### Real-watch results

_None yet._

## Working in this repo

- **JDK:** there is none on the system. Prefix Gradle with `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`. `apksigner` also needs `$JAVA_HOME/bin` on `PATH`.
- **Devices:**
  - Emulator: `emulator-5554` (AVD `Wear_OS_XL_Round`, API 37).
  - Watch: wireless debugging, API 36. It often appears twice, e.g. `adb-RFATA1W3VML-Er3V1y._adb-tls-connect._tcp` and `… (2)…`. Use whichever answers `adb -s <serial> shell getprop ro.product.model`.
  - If the watch is missing from `adb devices`, the user toggles Wireless debugging on the watch, which must be on the same Wi-Fi.
- **Synthetic sensors on the emulator:**
  - Turn on: `adb shell am broadcast -a whs.USE_SYNTHETIC_PROVIDERS com.google.android.wearable.healthservices`, then `… -a whs.synthetic.user.START_WALKING …`.
  - Restore afterwards with `… -a whs.USE_SENSOR_PROVIDERS …`.
  - Synthetic heart rate is a 60–150 sawtooth.
- **Driving the UI:**
  - Read the screen with `adb exec-out uiautomator dump /dev/tty`, and tap at the centre of a node's `bounds`.
  - Lists scroll on the round screen, so swipe up before tapping items below the fold (Settings → Done, Finished → History).
  - Send `KEYCODE_WAKEUP` before each tap in long runs, or the screen drops to ambient and taps miss.
  - Grant permissions with `adb shell pm grant` to skip the dialogs.
- **Installing over the user's watch build:** the watch has the **release** signature. A debug APK can't update it; it needs an uninstall, which deletes the user's history. Use `assembleRelease` for the watch.
- **Releasing:**
  1. Bump `versionCode` (must increase) and `versionName` in `app/build.gradle.kts`.
  2. Run `./gradlew :app:testDebugUnitTest :app:assembleRelease`.
  3. Check that `apksigner verify --print-certs` shows the fingerprint below.
  4. Tag `vX.Y`, push the tag, then `gh release create vX.Y <apk> --verify-tag`.
- **Signing key:**
  - Key file: `~/.android/walking-companion-release.jks`, alias `walking-companion`.
  - Passwords: `WALKING_*` in `~/.gradle/gradle.properties`.
  - SHA-256 fingerprint: `47:60:A8:B1:6A:0C:32:7E:58:EC:D8:0A:87:D0:85:93:50:22:01:95:32:80:4A:0A:D3:C4:B5:CA:C1:ED:8C:C6`.
  - The user was told to back up the key file and passwords. Losing either means the app can't be updated without wiping history.

## Conventions

- **Git identity:**
  - Author every commit as `Soroush Fathi <8312854+s3000-f@users.noreply.github.com>`. Check `git config user.email` before committing.
  - Commit messages and release notes end at the description, with no assistant attribution lines.
- **Licence:**
  - PolyForm Noncommercial 1.0.0. The intent is dual licensing: free for people, paid licences for businesses.
  - Every asset in the repo is the author's original work, so new artwork is drawn from scratch.
  - New libraries must be Apache 2.0 or similar, and get a line under *Third-party software* in the README.
- **Pure logic lives in `session/Session.kt` and `session/History.kt`.** Those files have no Android imports, and each change there gets a JVM test in `app/src/test`.
- **Known-limit shortcuts carry a comment** in the form `shortcut: <the limit>, <when to upgrade>`.
- **Verify on the emulator before claiming done.** For UI changes, screenshot and look; for service behaviour, check `dumpsys` (activity services, power, vibrator_manager). The user caught unverified bugs early on.

## Gotchas behind the code

- **Wear M3 `CircularProgressIndicator`** observes its `progress` lambda through `snapshotFlow`. The lambda must read a `State`; a captured plain value freezes the ring.
- **Step readings arrive about once a second.** Store every reading; merging "near the last point" chains the whole session into one point. A regression test covers this.
- **Timebases:**
  - `Session` and `Health` use `elapsedRealtime`.
  - `SessionRecord` uses ms relative to the session start, and the wall clock only for its start time.
  - The live snapshot stores the boot's wall time. A mismatch means a reboot happened, and the live session is dropped.
- **Saving the live session:** it saves on every state change, but health data at most every 30 s (`WalkSession.updateHealth`). A kill loses up to 30 s of heart rate and steps.
- **Foreground service type:**
  - It's `health` only when `Session.tracksHealth` is set, and the UI sets that only after a health permission is granted. Otherwise it's `specialUse`.
  - Sticky restarts try health first, then specialUse, then stop.
- **Heart rate permission:** `android.permission.health.READ_HEART_RATE` on API 36+, `BODY_SENSORS` before. See `heartRatePermission()`.
- **Vibration:** walk end is 800 ms ×2 and rest end is 400 ms ×3, at full amplitude with `USAGE_ALARM`. The first version, 500/150 ms, was too short on the real watch. Reminder cadence is set by `REMINDER_EVERY_MS` / `REMINDER_COUNT` in `WalkService.kt`.
- **Ambient mode:** with no active session, `onEnterAmbient` calls `finish()`, so an idle app returns to the watch face.
- **Chart colours:** `#EE5A4F` and `#3B9FE8` passed the dataviz palette validator against the black surface. Re-validate before changing them.
- **GitHub contributors:** the cached list survives a history rewrite. The repo was deleted and recreated to clear it after an invented email linked commits to a stranger's account.

## Known limitations

- A reboot mid-session loses that session.
- No burn-in pixel shifting in ambient mode.
- UI strings are hard-coded English.
- Health-mode walks don't appear in Samsung Health.
- Health mode can't run alongside another app's workout.
- History stays on the watch; there's no export.
- The graph has no tap-for-detail.

## Working with the user

- **Response style:** the user runs the `i-have-adhd` output style (`/i-have-adhd`):
  - lead with the next action;
  - number the steps;
  - restate progress;
  - give concrete time estimates.
- **Ponytail:** the `ponytail` plugin is also active.
- **Watch is personal:** ask before running a session on the user's real watch (it vibrates on their wrist), and before anything that wipes its history.
