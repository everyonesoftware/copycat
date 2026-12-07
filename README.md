# Copycat

Copycat is a native Android app for turning a live walk-around scan into a rough 3D model. It uses ARCore Depth and camera tracking, not saved photos or an imported video. Reconstruction and viewing run on the device. The old photo projects are hidden, not deleted.

## Try a scan

1. On a device that supports ARCore Depth, such as a Pixel 10, open **Scan an object**. Allow camera access and install or update Google Play Services for AR if prompted.
2. Leave a matte, textured object still in good light. Choose its approximate size, move the phone gently to establish tracking, and aim at the center of the object from about half a meter away. Tap **Start scan**.
3. Walk slowly around it; make a higher pass to capture the top. Tap **Finish scan**, then drag to rotate and pinch to zoom. You can reopen the result from **Saved models**.

Models are app-private, untextured surface meshes. Missing surfaces are left open. Nearby surfaces may appear in the scan, and there is no print-ready export yet. To test offline, finish initial AR setup before enabling airplane mode.

Original is the default theme. Marmalade, Black Tie, Patchwork, Blue Point, and Silver Sage pair a cat coat with an app palette and adaptive launcher icon.

## Downloads

| Platform | Download |
| --- | --- |
| Android | [Latest release](https://github.com/everyonesoftware/copycat/releases/latest) |

Pushes to `main` use [workflows-common](https://github.com/everyonesoftware/workflows-common) for signed releases. The version is `0.1.N` and the Android build code is `N`, the number of commits reachable from the exact build commit. Pull requests validate without release credentials. Debug builds use `org.everyonesoftware.copycat.debug`.

## Development

With JDK 21, Android SDK 36, and a full Git checkout, run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` (use `gradlew.bat` on Windows). Install the debug APK on a Depth-capable physical device to validate live scanning. Launcher alias switching uses Android Common’s `launcher-icons` library.

The in-app APK updater uses Android Common’s `updates-ui` library for download, verification, and Android installer handoff. Gradle resolves both Android Common libraries from the public Maven mirror; no sibling checkout is required.