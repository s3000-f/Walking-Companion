# Handoff: Walking Companion

Wear OS app for a Galaxy Watch 5 Pro (SM-R920) that times interval walks: walk ~3 min, rest ~30 s, repeat.

## Status (2026-11-28)

Feature-complete and verified end to end on the Wear OS emulator. It is installed on the real watch and launches correctly. **A real outdoor walk has not been done yet.**

## Requirements (from the user) — all done

1. Tap a button → walk countdown from 3:00.
2. Vibrate when the walk ends.
3. Tap a button → 30 s rest countdown.
4. Vibrate when the rest ends.
5. Choose: another walk, or end.
6. Settings to change the 3 min / 30 s defaults.
7. Total timer from the first start until the session ends.

Then the user asked for "billion-dollar polish". That added:

- The timer survives screen-off, back-swipe, and leaving the app (foreground service + wake lock).
- An Ongoing Activity walking icon on the watch face; tapping it returns to the app.
- Ambient mode: during a session the timer stays on the dimmed screen and shows the exact end time; raising the wrist returns straight to the buttons.
- A progress ring that empties as the interval runs. Walk is green, rest is blue.
- Walk counter ("Walk 3", "2 walks"), plus a summary on the Finished screen.
- A confirm dialog before ending a session.
- Double-tap safe: a second "Rest" tap cannot restart the rest.
- Digits stay the same width so the countdown doesn't jitter, and the ± buttons have accessibility labels.
- Custom walking icon for the launcher, splash, notification, and watch-face icon.
- Unit tests for all session logic.

## How to build and run

There is no system JDK on this Mac. Use Android Studio's bundled one:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:testDebugUnitTest      # 15 tests
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease      # signed if ~/.gradle/gradle.properties has the WALKING_* keys
~/Library/Android/sdk/platform-tools/adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

| Serial | Device |
| --- | --- |
| `emulator-5554` | Wear OS emulator (AVD `Wear_OS_XL_Round`, 480×480) |
| `adb-RFATA1W3VML-Er3V1y._adb-tls-connect._tcp` | Real watch SM-R920, Wear OS on Android 16 (API 36), wireless debugging |

## Code map

| File | What it does |
| --- | --- |
| `session/Session.kt` | Pure, immutable session logic: phases, transitions, remaining/total/progress. No Android code, so it is unit-tested. |
| `session/HealthTracker.kt` | Optional heart rate & steps: Health Services `ExerciseClient` walking exercise → `WalkSession.health`. Permission helpers (`heartRatePermission()` picks `health.READ_HEART_RATE` on API 36+, `BODY_SENSORS` before). |
| `session/History.kt` | `SessionRecord` (compact, start-relative), `LiveSnapshot` + reboot check, `SessionStore` (JSON files in `filesDir/history/`, live session in `filesDir/live.json`, atomic writes). |
| `session/WalkService.kt` | `WalkSession` (the one live `StateFlow<Session>`, shared by UI and service) + `WalkService` (foreground service: wake lock while counting, vibration, notification + Ongoing Activity). |
| `presentation/MainActivity.kt` | Compose UI: timer screen, settings, ambient screen, end-confirm dialog. Also contains ambient-mode wiring. |
| `presentation/theme/Theme.kt` | Colours: primary green = walk, tertiary blue = rest. |
| `test/.../SessionTest.kt` | Full cycle, total timer while waiting, double taps / out-of-order actions, restart after finish. |

### How a walk flows

1. UI tap → `WalkSession.act(context) { s, now -> s.start(...) }` updates the state and starts `WalkService`.
2. The service collects the state. While WALK/REST runs, it holds a partial wake lock, waits until the interval ends, vibrates, and then calls `advance()` → WALK_DONE / REST_DONE. While waiting for a tap it repeats the buzz every 20 s (max 10), then releases the wake lock. Any tap cancels the reminders, because `collectLatest` restarts on the new state.
3. The UI only reads the state and ticks its own clock every 100 ms to show the countdown.
4. End → FINISHED → the service removes its notification and stops itself.

### Decisions worth knowing

- **Timestamps:** everything uses `SystemClock.elapsedRealtime()`, so the timer doesn't drift and ignores clock changes.
- **Wake lock only while counting.** Without it, the CPU sleeps with the screen off and the vibration arrives late. Cost: CPU awake ~3 min per walk interval.
- **Vibration uses `USAGE_ALARM` at full strength,** so the cue comes through like a timer alarm.
  - Walk end = two 800 ms pulses.
  - Rest end = three 400 ms pulses.
  - The first version (500 ms / 150 ms) was too short to notice on the real watch.
- **Reminder buzz:** while waiting on "Walk done" / "Rest done", the same cue repeats every 20 s, up to 10 times (~3.5 min), then stops to save battery. Tuning: `REMINDER_EVERY_MS` / `REMINDER_COUNT` in `WalkService.kt`.
- **Foreground service type is `specialUse`.** `health` would require an Activity Recognition permission the app doesn't use. If this ever goes to the Play Store, Google reviews the special-use reason (written in the manifest).
- **Ambient mode is on only during a session.** If the screen dims with no session, the activity calls `finish()`, so the watch face comes back as usual.
- **Notification permission** is requested on the first Start. If it's denied, the timer still works; only the watch-face icon/notification is hidden.

## Verified

On the emulator, with settings at 1 min / 5 s:

- **Settings:** values persist, and Back returns to the timer.
- **Notification permission:** the prompt appears on the first Start.
- **Service:** the foreground service ran and the wake lock was held (`dumpsys`).
- **Progress ring:** it empties correctly (pixel-sampled).
- **Screen off mid-walk:** the dimmed screen showed "Walk 1 · until 6:05:18 PM". The vibration fired on time, and waking went straight to "Walk 1 done" with the Rest button.
- **Back-swipe during rest:** the session survived. The rest vibration fired, the walking icon showed on the watch face, and tapping it returned to "Rest done".
- **End:** the confirm dialog appeared. On confirm: Finished screen; the service, notification and wake lock were all gone.
- **Idle + screen off:** it returns to the watch face.
- **Real watch:** installed, launched, and the layout looks right.

## Known limitations / shortcuts

1. **A reboot mid-session loses that session.** `elapsedRealtime` timestamps are meaningless after a reboot. A process kill is handled: the session is restored.
2. **No burn-in pixel shifting in ambient.** The ambient text is small and changes every interval.
3. **UI strings are hard-coded English,** not in `strings.xml`.
4. **Debug build only;** no release signing is set up.

## Chat history summary

1. Installed Claude Code plugins: `ponytail`, `mattpocock-skills`, `i-have-adhd` (from the `ayghri/i-have-adhd` marketplace; turn on with `/i-have-adhd`).
2. Built the first timer from the Wear OS template. The user caught two bugs:
   - a missing `setContent` import;
   - a Settings button that was never shown.

   Both were fixed after building with Android Studio's JDK.
3. Git set up: `7349d7d` first version; the user added `.idea` to `.gitignore` (`9059997`).
4. Cleanup (`e6600a6`): removed the template tile/complication and unused dependencies, simplified the code, added the first version of this file.
5. Polish pass (this commit): foreground service, Ongoing Activity, ambient mode, progress ring, theme, icon, confirm dialog, unit tests, real-watch install.
   - Bug found and fixed along the way: Wear M3's `CircularProgressIndicator` watches its `progress` lambda via `snapshotFlow`. A lambda that captures plain values never updates, so the ring stayed full; it must read a `State` (see the comment in `TimerScreen`).

6. User tested on the real watch: vibrations worked but felt short. Made them longer and full strength, and added the repeating reminder buzz. Verified on the emulator: reminders every 20 s, they stop the moment Rest is tapped, and the rest reminders follow the same rule.

7. README added (`a961af9`). Then the user asked for a licence: personal use allowed, business use not, and no reliance on others' licences.
   - Chose **PolyForm Noncommercial 1.0.0** (`LICENSE.md`, verbatim text plus a `Required Notice` line). It also permits noncommercial organisations (charities, schools, government); the README says so.
   - Replaced the Material `directions_walk` icon (Apache 2.0) with an original stick-figure drawing, used for the launcher, splash, notification and watch-face icon. It was checked on the emulator.
   - Still Apache 2.0, and unavoidable: the AndroidX/Compose/Kotlin libraries, downloaded at build time, and the Gradle wrapper in the repo. Apache 2.0 allows any use and doesn't conflict with the licence.

8. Added optional **Heart rate & steps** mode (Settings switch, default on; off = the original simple timer).
   - Health Services `ExerciseType.WALKING` with `HEART_RATE_BPM` + `STEPS_TOTAL`, filtered by both granted permissions and watch capabilities.
   - Permissions are requested before the session starts. If all health permissions are denied, the session runs in simple mode.
   - `Session.tracksHealth` is fixed per session. The foreground service type is `health` in that mode, `specialUse` otherwise.
   - UI: live "♥ 112 · 1,234 steps" (shows "--" while the sensor warms up or after 15 s without a reading). Finished screen: avg/max heart rate and total steps.
   - Verified on the emulator with synthetic sensors: the permission prompts, live data (including with the screen off), the finished stats, and that simple mode has no health line and uses the `specialUse` type. Unit tests: 6.
   - Not yet checked on the real watch.

9. **Session summary** (Finished screen, heart rate & steps mode):
   - heart-rate graph (rests shaded, min/max y-labels, 0:00→length x-labels, "■ rest" key);
   - HR min/avg/max;
   - total steps;
   - steps per walk min/avg/max.

   Implementation:
   - `Session.intervals` records every walk/rest that ends. A cut-short one is marked `complete = false` and left out of per-walk stats.
   - `Health` keeps:
     - `hrSeries`, downsampled to 1 point per 5 s for the graph; stats still use every sample;
     - raw `stepPoints` from the delta `DataType.STEPS`, about 1/s.
   - Steps are attributed to walks by timestamp.
   - Chart colours `#EE5A4F` (line) / `#3B9FE8` (rest band) passed the dataviz palette validator against black.
   - Bug found on the emulator and fixed:
     - What happened: merging step points "near the last point" chained a 1/s stream into one point, so steps per walk read 0.
     - Fix: store raw points.
     - A regression test now covers a steady 1/s stream across a walk boundary.
   - Unit tests: 10.

10. **History + crash-safe sessions** (user picked option 1 of: on-watch history / Samsung Health via phone / CSV export).
    - Every finished session is saved as a `SessionRecord` JSON file.
    - The History screen lists them newest first. Tap opens the detail (same summary); long-press or Delete removes one, with a confirm dialog.
    - The live session is saved on every state change, and health data at most every 30 s. On a kill, `START_STICKY` restarts the service, `WalkSession.init` restores the session, and missed cues fire late.
    - Added `kotlinx.serialization` (Apache 2.0).
    - Verified on the emulator:
      - the record was written and `live.json` cleared;
      - History list → detail → back → back;
      - `kill -9` mid-walk: Android restarted it in about 12 s, the session was restored (time, steps, health type), and the walk-end buzz fired on time;
      - long-press delete removed the file.
    - Unit tests: 15.

11. **Repo on GitHub:** `git@github.com:s3000-f/Walking-Companion.git`, branch `main`.
    - History was rewritten so every commit's author is `Soroush Fathi <8312854+s3000-f@users.noreply.github.com>`, with no Claude co-author lines. The first push used an invented noreply email that GitHub linked to a stranger's account.
    - Licence questions were answered: PolyForm Noncommercial plus separately sold commercial licences (dual licensing) fits "free for people, paid for businesses".
12. **Release signing.**
    - Key: `~/.android/walking-companion-release.jks` (alias `walking-companion`, RSA 4096, valid about 27 years).
    - Passwords are in `~/.gradle/gradle.properties` as `WALKING_*`.
    - SHA-256 certificate fingerprint: `47:60:A8:B1:6A:0C:32:7E:58:EC:D8:0A:87:D0:85:93:50:22:01:95:32:80:4A:0A:D3:C4:B5:CA:C1:ED:8C:C6`.
    - The release build has R8 optimization on: 2.4 MB vs 35.7 MB debug.
    - Tested on the emulator: full session with health, summary, history (serialization survives R8), and restore after force-stop. No crashes.
    - `*.jks` / `*.keystore` are gitignored.
    - **The user must back up the .jks + passwords.**
    - Watch: still has the debug build. It was disconnected when the release install was attempted. Switching from debug to release needs one uninstall, which wipes the watch's history.

## Next step

Do a real walk with heart rate & steps on. Compare the step count and heart rate against Samsung Health, check the summary graph looks right with real data, and check that the 20 s reminder interval feels right.
