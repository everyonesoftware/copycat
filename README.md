# Copycat

Copycat is a native Android app for scanning objects, rooms, and buildings into 3D models. The first development milestone captures and saves real camera photos locally with separate guidance for each subject. It does not reconstruct models or export 3D files yet.

Original is the default theme. Marmalade, Black Tie, Patchwork, Blue Point, and Silver Sage pair a cat coat with an app palette and adaptive launcher icon.

## Downloads

| Platform | Download |
| --- | --- |
| Android | [Latest release](https://github.com/everyonesoftware/copycat/releases/latest) |

Pushes to `main` use [workflows-common](https://github.com/everyonesoftware/workflows-common) for signed releases. The version is `0.1.N` and the Android build code is `N`, the number of commits reachable from the exact build commit. Pull requests validate without release credentials. Debug builds use `org.everyonesoftware.copycat.debug`.

## Development

With JDK 21, Android SDK 36, and a full Git checkout, run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` (use `gradlew.bat` on Windows). Install the resulting debug APK on a test device to try camera capture. Capture projects remain in app-private storage. Launcher alias switching uses Android Common’s `launcher-icons` library.

The in-app APK updater uses Android Common’s `updates-ui` library for download, verification, and Android installer handoff. Gradle resolves both Android Common libraries from the public Maven mirror; no sibling checkout is required.