#!/usr/bin/env bash
set -euo pipefail
umask 077
bash scripts/verify-release-inputs.sh
sha=$(git --no-replace-objects rev-parse HEAD)
version=0.1.$(git --no-replace-objects rev-list --count "$sha")
[[ ${RELEASE_VERSION:?} == "$version" && ${RELEASE_ARTIFACT_DIR:?} == release-stage/android ]]
test ! -e "$RELEASE_ARTIFACT_DIR"

for name in RELEASE_KEYSTORE_BASE64 RELEASE_KEYSTORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD; do
  [[ -n ${!name:-} ]] || { printf 'Missing %s\n' "$name" >&2; exit 1; }
done
scratch=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/copycat-sign.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
printf '%s' "$RELEASE_KEYSTORE_BASE64" | base64 --decode > "$scratch/key.jks"
unset RELEASE_KEYSTORE_BASE64

env -u RELEASE_KEYSTORE_PASSWORD -u RELEASE_KEY_ALIAS -u RELEASE_KEY_PASSWORD \
  bash gradlew --no-daemon :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease

sdk=${ANDROID_HOME:?}
if [[ ${OS:-} == Windows_NT ]]; then
  sdk=$(cygpath -u "$sdk")
  signer="$sdk/build-tools/36.0.0/apksigner.bat"
  key=$(cygpath -m "$scratch/key.jks")
else
  signer="$sdk/build-tools/36.0.0/apksigner"
  key="$scratch/key.jks"
fi
mkdir -p "$RELEASE_ARTIFACT_DIR"
apk=copycat-$version.apk
"$signer" sign --ks "$key" --ks-type JKS --ks-key-alias "$RELEASE_KEY_ALIAS" \
  --ks-pass env:RELEASE_KEYSTORE_PASSWORD --key-pass env:RELEASE_KEY_PASSWORD \
  --out "$RELEASE_ARTIFACT_DIR/$apk" apps/android/app/build/outputs/apk/release/app-release-unsigned.apk
rm -f -- "$RELEASE_ARTIFACT_DIR/$apk.idsig"
unset RELEASE_KEYSTORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD
digest=$(sha256sum "$RELEASE_ARTIFACT_DIR/$apk" | cut -d' ' -f1)
printf '{"version":"%s","sourceSha":"%s","sha256":"%s"}\n' "$version" "$sha" "$digest" > "$RELEASE_ARTIFACT_DIR/build.json"
mkdir "$scratch/verified"
if [[ ${OS:-} == Windows_NT ]]; then target=$(cygpath -m "$scratch/verified"); else target="$scratch/verified"; fi
node scripts/prepare-android-release.mjs "$RELEASE_ARTIFACT_DIR" "$target" "$version" "$sha" "v$version"