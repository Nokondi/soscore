# SOScore

Android music notation creator and editor, built for tablets first. Reads and writes MusicXML.

See [docs/PLAN.md](docs/PLAN.md) for the implementation plan.

## Status

Phase 0 (foundations and rendering trial). The app shows a built-in sample score drawn by our own
layout engine with the Bravura music font. You can zoom, scroll, select symbols in Edit mode, and see
which pitch a tap maps to in Add mode. Editing, file open/save, and MusicXML come in later phases.

## Building

Requirements: Android Studio (recent stable), which provides the JDK and Android SDK.

```sh
./gradlew test            # unit tests, including screenshot tests (all on the JVM, no emulator needed)
./gradlew assembleDebug   # build the debug APK
./gradlew installDebug    # install on a connected device or running emulator
```

Or open the folder in Android Studio and run the `app` configuration.

## Screenshot tests

`core/render` draws every page of the MusicXML test suite and compares it with the reference images in
`core/render/src/test/screenshots/`. When a change is meant to alter the drawing:

```sh
./gradlew :core:render:compareRoborazziDebug   # writes before/after images to core/render/build/outputs/roborazzi
./gradlew :core:render:recordRoborazziDebug    # saves the new reference images, to commit with the change
```

Look through the comparison images before recording.

## Accessibility checks on a device

`app/src/androidTest` runs Google's Accessibility Test Framework, the checks Accessibility Scanner makes, on every
screen and dialog: touch targets, names, overlapping controls, cut-off text and text contrast. They need a device or
emulator, as they use its accessibility services.

```sh
ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest
```

- **Use a test device or emulator only:** each test starts from an empty Library, so it deletes SOScore's drafts and
  recent files on the device.
- The one result let through is a symbol in the score smaller than 48dp (the test says why).

## Benchmarks

`benchmark` holds Macrobenchmark tests, run against a release-like `benchmark` build of the app on a device or
emulator. `ScrollBenchmark` opens the 50-page test score, as a file shared from another app, and records frame times
while scrolling it.

```sh
ANDROID_SERIAL=emulator-5554 ./gradlew :benchmark:connectedBenchmarkAndroidTest
```

- Set `ANDROID_SERIAL` when several devices are connected: connected tests otherwise run on all of them.
- The run installs the `benchmark` build over the debug one (same signing key; the app's data is kept), and leaves it
  installed afterwards. Install the debug build again with `./gradlew installDebug`.
- Results are in `benchmark/build/outputs/connected_android_test_additional_output/`.
- Add `-Pandroid.testInstrumentationRunnerArguments.talkback=true` to also measure with TalkBack on. It turns TalkBack
  on for the run, waits until it's running, and puts the device's accessibility settings back afterwards, so use it
  only on a test device.

## Releasing

Release builds for Google Play are app bundles signed with an upload key. Play re-signs them with the app signing key
it keeps (Play App Signing).

1. **Once: make an upload key.** Keep it outside the repository, and back it up with its password somewhere safe:
   losing it means asking Google to reset it.

   ```sh
   keytool -genkeypair -v -storetype PKCS12 -keystore ../soscore-upload.jks -alias upload        -keyalg RSA -keysize 4096 -validity 10000
   ```

2. **Once: tell Gradle where it is.** Create `keystore.properties` in the repository's root. Git ignores it. Paths
   are relative to the repository's root. A PKCS12 key has one password, so both passwords are the same.

   ```properties
   storeFile=../soscore-upload.jks
   storePassword=…
   keyAlias=upload
   keyPassword=…
   ```

3. **Each release:** raise `versionCode` (and `versionName`) in `app/build.gradle.kts`, run the checks, then build
   the bundle. Without `keystore.properties` it's built unsigned, which Play won't take.

   ```sh
   ./gradlew bundleRelease   # app/build/outputs/bundle/release/app-release.aab
   ```

4. Upload it in the Play Console. [docs/play-listing.md](docs/play-listing.md) has the store listing, the answers to
   the app content declarations, and the steps for internal testing. The privacy policy is
   [docs/privacy.md](docs/privacy.md).

## Code checks

CI runs all of these; run them locally before pushing.

```sh
./gradlew spotlessApply   # format all Kotlin and Gradle files (ktlint, Android Studio style)
./gradlew spotlessCheck   # check formatting without changing files
./gradlew detekt          # static analysis, including Compose rules
./gradlew lint            # Android lint
```

- Formatting rules live in [.editorconfig](.editorconfig). The Gradle daemon caches that file, so
  run `./gradlew --stop` after editing it.
- Detekt overrides live in [config/detekt/detekt.yml](config/detekt/detekt.yml). Each one says why.
- `BravuraData.kt` and `Glyph.kt` are generated and excluded from both tools.

## Project layout

| Module | What it contains |
|---|---|
| `core/model` | Score model: pitches, durations, clefs, keys, time signatures, measures, parts. Plain Kotlin. |
| `core/layout` | Turns a score into positioned glyphs and lines (in staff spaces). Plain Kotlin. |
| `core/render` | Compose `ScoreView` that draws a layout with Bravura and handles zoom, pan and taps. |
| `core/musicxml` | Reads and writes MusicXML, plain and compressed (`.mxl`). Plain Kotlin. |
| `core/editing` | The edits made to a score, with undo and redo. Plain Kotlin. |
| `core/playback` | What a score sounds like: its notes in time, with tempo, ties, repeats and dynamics. Plain Kotlin. |
| `app` | The Android app: editor screen, view model, sample score. |
| `benchmark` | Macrobenchmark tests of the app's speed on a device: scrolling the 50-page score. |
| `tools` | `gen_bravura_metrics.py` regenerates the glyph metrics in `core/layout` from Bravura's metadata. `measure_scrolling.sh` measures how smoothly a long score scrolls on a device. `svg_to_vector.py` makes the launcher icon's layers from `art/logo.svg`. |

## Licenses

The Bravura font (`core/render/src/main/res/font/bravura.otf`) is © Steinberg Media Technologies GmbH,
licensed under the SIL Open Font License 1.1. See [licenses/Bravura-OFL.txt](licenses/Bravura-OFL.txt).
