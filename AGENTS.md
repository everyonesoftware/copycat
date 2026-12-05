# Copycat engineering notes

- Android client: `apps/android/app`. Verify with `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.
- Capture files are private by default. Do not present saved photos as reconstructed geometry, coverage measurements, or printable files.
- Preserve the distinction between observed, inferred, and unscanned geometry when reconstruction lands.
- Default to Original. Keep the saved palette and Android launcher alias in sync, with exactly one launcher entry enabled.
- Derive version `0.1.N` from the full history at the build SHA. Do not add signing credentials to the repository.