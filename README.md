# VECTROX for Android

VECTROX is a portrait, swipe-controlled territory capture game. Close a trail from edge to edge to capture territory while dodging Batons and Sparkies. The native Kotlin edition uses the original VECTROX artwork, Pixeloid typefaces, TV static, and arcade audio. CRT scanlines, static, sound, and vibration have separate settings. Runs and high scores are stored locally. The bundled Pixeloid fonts are by GGBotNet. [Font license](app/src/main/assets/licenses/Pixeloid-OFL.txt) · [Pixeloid project](https://ggbot.itch.io/pixeloid-font)

## Build and play

Use JDK 17, Android SDK 35, and Android Build Tools 35.0.0. Set `JAVA_HOME` and `ANDROID_HOME`, or open this directory in Android Studio and select the installed SDK. The app supports Android 10 and later.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Tap **New Game**, wait for the countdown, and swipe to steer. The top-right button pauses a run. **Continue** resumes the current run or restores the last checkpoint after relaunch.

`Game.kt` and `Board.kt` implement the simulation independently of Android. `ArcadeView.kt` draws the board and reads swipes. `MainActivity.kt` connects game state to the native controls, app lifecycle, and local save store.

## Release and PkLauncher

[`VERSION`](VERSION) uses `MAJOR.MINOR.PATCH`. It sets the APK version name, version code, and release tag. The package ID is `com.pixelkarma.vectrox`.

```sh
./release.sh --dry-run
./release.sh --build-only
```

For signed builds, set `VECTROX_KEYSTORE` to the keystore path and `VECTROX_KEYSTORE_PASSWORD_FILE` to the password file. The default alias is `vectrox`. Override it with `VECTROX_KEY_ALIAS` and set `VECTROX_KEY_PASSWORD_FILE` if the key has a separate password. Keep these files outside the repo and use the same signing key for every release.

The build-only command runs the game tests and verifies the signed APK in `build/release/`. To publish when ready, push the release commit on `main` to `pixelkarma/vectrox`, sign in to GitHub CLI, and run `./release.sh --publish`. It creates a stable release with one signed APK and checks that GitHub lists it as the latest release.

After publishing the first release, copy [the app icon](app/src/main/res/drawable-nodpi/vectrox_icon.png) to `catalog-icons/vectrox.png` in PkLauncher and add this entry to its `catalog.json`. PkLauncher picks up the catalog change after it reaches the launcher repo's `main` branch.

```json
{
  "name": "VECTROX",
  "description": "Capture territory and dodge enemies in a retro CRT arcade game.",
  "icon": "catalog-icons/vectrox.png",
  "releases": "https://github.com/pixelkarma/vectrox/releases",
  "packageId": "com.pixelkarma.vectrox",
  "versionFormat": "major-minor-patch"
}
```

## License

See the [VECTROX Independent Implementation License](LICENSE.md).
