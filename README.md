# Copycat

Copycat is a native Android app for scanning objects, rooms, and buildings into 3D models. The first development milestone captures and saves real camera photos locally with separate guidance for each subject. It does not reconstruct models or export 3D files yet.

Original is the default theme. Marmalade, Black Tie, Patchwork, Blue Point, and Silver Sage pair a cat coat with an app palette and adaptive launcher icon.

## Development

With JDK 17+ and Android SDK 36, run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` (use `gradlew.bat` on Windows). Install the resulting debug APK on a test device to try camera capture. Capture projects remain in app-private storage.