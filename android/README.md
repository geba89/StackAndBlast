# Stack & Blast for Android

Native Android version (Kotlin, Jetpack Compose). The rules are shared with iOS and described in
[`Docs/GAME_DESIGN_1.2.md`](../Docs/GAME_DESIGN_1.2.md). Android 8.0 (API 26) and later.

## Build

Needs JDK 21 or later (the tests need it) and an Android SDK with platform 37. Open this folder in Android Studio, or:

```bash
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug
```

Debug builds always show Google's test ads.

## Test

```bash
./gradlew testDebugUnitTest lintDebug
./gradlew testDebugUnitTest --tests '*ScreensTest*' -Pscreenshots=/tmp/shots   # also saves pictures
```

- `GameEngineTest`, `FairPlayTest`, `PieceGeneratorTest`, `TutorialLessonTest`, `ProgressTest`: ports of the Swift tests.
- `DailyParityTest`: compares pieces, boards and scores with output of the real Swift engine
  (`app/src/test/resources/*.json`). If the Swift rules change, those files must be made again from Swift.
- `ScreensTest`: plays the real app on the computer (Robolectric), without an emulator.

## Code

| Package | Contents |
|---|---|
| `model`, `engine` | Rules, no Android |
| `data` | Settings, coins, missions, scores, saved games |
| `services` | Ads and consent, sound, haptics, connection, reminders, rating |
| `game` | `GameViewModel`, and `BoardScene`, which draws the board |
| `ui` | Screens |

Texts are in `res/values` and `res/values-pl`; the Polish wording follows the iOS app.

## Before a Play release

1. **AdMob:** add an *Android* app with a rewarded and an interstitial ad unit. Copy `admob.properties.example`
   to `admob.properties` and fill in the IDs. Release builds stop without them, and reject test IDs and the iOS IDs.
2. **Privacy message:** publish a European regulations message for the Android app in AdMob. Without it, players
   in the EEA and the UK may get no ads.
3. **Upload key:** create one and add `keystore.properties` with `storeFile` (path from this folder),
   `storePassword`, `keyAlias` and `keyPassword`. Without it the release build is unsigned.
4. **Build:** `./gradlew bundleRelease`, then upload `app/build/outputs/bundle/release/app-release.aab`. Raise
   `versionCode` in `app/build.gradle.kts` for every upload.
5. **Store page:** `tools/play_release.py` fills in texts and pictures and uploads the bundle as a draft on the internal
   test track (see its first lines). Pictures: `ScreensTest` with `-Pscreenshots=DIR`, then
   `tools/store/frame_screenshots.py` and `tools/store/feature_graphic.py`.
6. **Play Console:** Data safety, content rating, "contains ads", target audience, privacy policy, store texts.
7. **Optional:** Firebase and Play Games are not connected. Implement `Analytics` and `Leaderboards`
   (`services/Analytics.kt`) and set them in `AppContainer`; the leaderboard button then appears by itself.

`admob.properties`, `keystore.properties` and key files are ignored by git. Keep them that way.
