# Walking Companion

An interval-walking timer for Wear OS and Android phones. Walk for a few minutes, rest briefly, repeat. Your watch or phone buzzes when each walk or rest ends, so you never have to look at it.

Built for and tested on a Galaxy Watch 5 Pro. **[Download the latest release](https://github.com/s3000-f/Walking-Companion/releases/latest)**

| Ready | Walking | Resting | Screen dimmed |
| :---: | :---: | :---: | :---: |
| ![Ready screen with Start, History and Settings](docs/screenshots/ready.png) | ![Walk countdown with progress ring, heart rate and steps](docs/screenshots/walk.png) | ![Rest countdown in blue](docs/screenshots/rest.png) | ![Dimmed always-on screen showing when the walk ends](docs/screenshots/ambient.png) |
| **Ending** | **Summary** | **History** | **Settings** |
| ![End session confirmation](docs/screenshots/end.png) | ![Summary with heart-rate graph and stats](docs/screenshots/summary.png) | ![List of past sessions](docs/screenshots/history.png) | ![Walk and rest length, heart rate & steps switch](docs/screenshots/settings.png) |

<sub>Screenshots from the Wear OS emulator. Heart rate and steps there are simulated, which is why the graph is a sawtooth.</sub>

## Features

- **Walk → rest → walk cycle:** tap to start a walk (default 3 min). When it ends, tap to rest (default 30 s). Then walk again or end.
- **Vibration cues you can tell apart:**
  - end of walk: two long pulses;
  - end of rest: three shorter pulses.
- **Reminder buzz:** if you miss the cue, it repeats every 20 seconds until you tap (up to about 3.5 minutes).
- **Total timer:** counts from your first walk until you end the session. The summary also shows how many walks you completed.
- **Heart rate & steps (on by default):** see your live heart rate and step count while walking. At the end you get:
  - a heart-rate graph for the whole session, with rests shaded;
  - heart rate min / avg / max;
  - total steps;
  - steps per walk: min / avg / max over your completed walks.

  The data comes straight from the watch's sensors via Wear OS Health Services. Turn it off in Settings for the simple timer.
- **Works with the screen off:** the timer keeps running and buzzes on time while your arm is down. Swiping away or leaving the app doesn't stop it either.
- **Always-on display:** while the screen is dimmed, it shows the exact time the current interval ends. Raise your wrist and the buttons are right there.
- **Watch face shortcut:** during a session, a walking icon on the watch face takes you back to the app.
- **History:** every finished session is saved on the watch.
  - Open **History** to see past sessions by date; tap one for its full summary and graph.
  - Delete a session with a long-press in the list, or the button on its page.
- **Survives being killed:** a session in progress is saved as you go. If Android kills the app mid-walk, it comes back by itself within seconds and picks up where it left off.
- **Settings:** walk length (1–60 min), rest length (5–600 s), and the heart rate & steps switch. They're remembered.
- **No accidental endings:** ending a session asks for confirmation.
- **Standalone watch app:** works without a phone, an account or internet.
- **Phone app (optional):**
  - the same walk/rest timer and vibration cues on your phone, counting steps with the phone's step sensor (phones have no heart-rate sensor);
  - every session you finish on the watch is copied to the phone over Bluetooth, so one history holds both, with a full-width heart-rate chart;
  - each session shows which device recorded it.
  - Sessions go only from your watch to your own phone, through Google Play services; nothing is uploaded to a server.

## Installing

1. Download `WalkingCompanion-<version>.apk` from the [latest release](https://github.com/s3000-f/Walking-Companion/releases/latest).
2. On the watch, turn on **Settings → Developer options → Wireless debugging**. Pair it with your computer using `adb pair`, using the pairing code the watch shows.
3. Install:
   ```bash
   adb install WalkingCompanion-<version>.apk
   ```

The app stays installed permanently; you can turn wireless debugging off again afterwards. Requires Wear OS 4 or later (API 34+).

## Using it

1. Open **Walking Companion** and tap **Start**. The first time, the watch asks for a few permissions:
   - **physical activity** (steps) and **heart rate**: only if heart rate & steps is on;
   - **notifications**: for the watch-face shortcut.

   The timer works even if you deny all of them.
2. Walk. When the watch buzzes twice, tap **Rest**.
3. When it buzzes three times, tap **Walk** to go again, or **End session** to finish.
4. When you end a session you'll see its summary. Every session is also saved: tap **History** on the start screen to see past sessions.
5. To change the walk or rest length, or switch heart rate & steps off, tap **Settings** on the start screen.

## Building

Requirements:

- Android Studio (recent; the project uses AGP 9.3 and Kotlin 2.2)
- Android SDK platform 37
- A Wear OS device or emulator running API 34+

### In Android Studio

Open the project, pick the `app` configuration and your watch or emulator, then press Run.

### From the command line

Android Studio's bundled JDK works if you don't have one installed:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # macOS

./gradlew :shared:testDebugUnitTest   # unit tests
./gradlew :app:assembleDebug          # watch: app/build/outputs/apk/debug/app-debug.apk
./gradlew :mobile:assembleDebug       # phone: mobile/build/outputs/apk/debug/mobile-debug.apk

adb devices                        # find your watch's serial
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

To install on a real watch, turn on **Developer options → Wireless debugging** on the watch and pair it with `adb pair` first.

### Release builds (for daily use)

A release build is signed with your own key, which lets you update the app later without losing its history. It's also optimized: about 2.4 MB instead of about 36 MB.

1. Create a key once:
   ```bash
   keytool -genkeypair -keystore ~/.android/walking-companion-release.jks -storetype PKCS12 \
     -alias walking-companion -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Your Name"
   ```
2. Add these lines to `~/.gradle/gradle.properties` (outside the repo, never committed):
   ```properties
   WALKING_STORE_FILE=/Users/you/.android/walking-companion-release.jks
   WALKING_STORE_PASSWORD=...
   WALKING_KEY_ALIAS=walking-companion
   WALKING_KEY_PASSWORD=...
   ```
3. Build and install:
   ```bash
   ./gradlew :app:assembleRelease :mobile:assembleRelease
   adb -s <watch-serial> install -r app/build/outputs/apk/release/app-release.apk
   adb -s <phone-serial> install -r mobile/build/outputs/apk/release/mobile-release.apk
   ```
   The watch and phone apps must share the application id and signing key, or the watch can't send sessions to the phone.

**Back up the key file and its password together.** Android only accepts updates signed with the same key. Lose it, and the only way to update is to uninstall, which deletes your history. Without these settings, release builds are left unsigned, so anyone can still clone and build.

## How it works

```
 UI (Compose)  ──tap──▶  WalkSession (StateFlow<Session>)  ◀──collects──  WalkService
     ▲                          │                                        │
     └──────── observes ────────┘                        wake lock, vibration, timers,
                                                         notification + Ongoing Activity
```

- **`Session`** is an immutable value that holds the phase and timestamps. Every transition (`start`, `rest`, `walk`, `end`, `advance`) is a pure function, so the logic is unit-tested without Android. Repeated taps are ignored, so a double tap can't restart a rest.
- **`WalkService`** is a foreground service. While a countdown runs, it holds a partial wake lock so the CPU can't sleep through the end of an interval. It vibrates, advances the session, and repeats the cue until you respond. It stops itself when the session ends.
- **`HealthTracker`** runs a Health Services *walking* exercise only when heart rate & steps is on. It streams the data into a pure `Health` value that's unit-tested like `Session`. Each step reading carries its own timestamp, and the session keeps a timeline of every walk and rest. So steps are credited to the right walk even when the watch delivers them late with the screen off. If sensors or permissions are unavailable, the session quietly continues as a plain timer.
- **`SessionStore`** keeps history as small JSON files in the app's private storage, one per session (about 10 KB per hour of walking). Each session is turned into a compact `SessionRecord` with times relative to its start. The live session is saved too, and restored if the app is killed. A reboot mid-session is detected and that session is dropped, because its timestamps no longer mean anything.
- **Watch → phone sync:** when a session ends (and once per app launch, to catch up older sessions) the watch puts its `SessionRecord` JSON into the Wear Data Layer at `/session/<id>`. Play services delivers it when the phone is in range, and the phone's `WatchSyncService` saves it into the same history store.
- **`MainActivity`** (watch) draws the UI with Wear Compose Material 3: timer, settings, summary, history and detail screens. It switches to a low-power layout in ambient mode.
- All timing uses `SystemClock.elapsedRealtime()`, so it doesn't drift and isn't affected by clock changes.

## Project layout

```
shared/   (used by both apps)
├── session/Session.kt          # pure session + health stats, transitions
├── session/History.kt          # SessionRecord, live snapshot, JSON storage, sync path
├── session/WalkSession.kt      # the live session (StateFlow), saving, history
├── session/IntervalService.kt  # foreground service base: wake lock, vibration, reminders
├── session/Format.kt           # time, date and title text
└── test/…/SessionTest.kt, HistoryTest.kt
app/      (Wear OS)
├── session/WalkService.kt      # Health Services tracking + Ongoing Activity
├── session/HealthTracker.kt    # Health Services exercise: heart rate, steps
├── session/PhoneSync.kt        # sends finished sessions to the phone
└── presentation/MainActivity.kt, theme/Theme.kt
mobile/   (phone)
├── WalkService.kt              # phone step detector tracking
├── WatchSyncService.kt         # receives watch sessions
└── MainActivity.kt             # timer, summary, history, settings
```

## Known limitations

- A reboot in the middle of a session loses that session; finished ones are kept.
- No export beyond the phone copy. Sessions sync one way (watch → phone); deleting on one side doesn't delete on the other.
- The phone timer can't control a session running on the watch, or the other way round.
- The on-screen text is English only.
- Walks tracked with heart rate & steps don't appear in Samsung Health's history.
- Heart rate & steps don't run alongside another app's workout, so don't start one in Samsung Health at the same time.

## License

Copyright (c) 2026 Soroush Fathi.

Walking Companion is **source-available** under the [PolyForm Noncommercial License 1.0.0](LICENSE.md).

- ✅ **Allowed:** personal use, plus hobby projects, study, research and other noncommercial purposes. You may modify it and share it on the same terms.
- ❌ **Not allowed:** use by or for a business, or for any commercial purpose, unless the author has given you a separate license.

The license also lets charities, schools, public research organisations and government bodies use it, as long as the use is noncommercial. Contact the author for commercial licensing.

All code, artwork and the app icon in this repository are original work by the author.

### Third-party software

These tools carry their own Apache 2.0 licence, which allows any use and does not change the terms above:

- **Libraries (not stored in this repo):** the apps are built with Kotlin, kotlinx.serialization, kotlinx.coroutines, AndroidX, Jetpack Compose and Compose for Wear OS. Gradle downloads them at build time.
- **Google Play services Wearable** (`play-services-wearable`, for watch → phone sync) is the exception: it's under the [Android Software Development Kit License](https://developer.android.com/studio/terms), not Apache 2.0. It is downloaded at build time and not stored in this repo.
- **Gradle wrapper (stored in this repo):** `gradlew`, `gradlew.bat` and `gradle/wrapper/`. It's standard build tooling from the Gradle project.
