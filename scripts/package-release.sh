#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."

: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
: "${RHYTHMOS_RELEASE_KEYSTORE:?Set RHYTHMOS_RELEASE_KEYSTORE to the release keystore path}"
: "${RHYTHMOS_RELEASE_KEY_ALIAS:?Set RHYTHMOS_RELEASE_KEY_ALIAS to the signing key alias}"
: "${RHYTHMOS_RELEASE_STORE_PASSWORD:?Export RHYTHMOS_RELEASE_STORE_PASSWORD}"
: "${RHYTHMOS_RELEASE_KEY_PASSWORD:?Export RHYTHMOS_RELEASE_KEY_PASSWORD}"
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi

output=${RHYTHMOS_RELEASE_APK:-Rhythmos.apk}
tools="$ANDROID_HOME/build-tools/36.0.0"
temporary=$(mktemp -d "$(dirname -- "$output")/.rhythmos-release-XXXXXX")
trap 'rm -f -- "$temporary/aligned.apk" "$temporary/signed.apk"; rmdir -- "$temporary"' EXIT

./gradlew :app:assembleRelease "$@"
"$tools/zipalign" -f -P 16 4 app/build/outputs/apk/release/app-release-unsigned.apk "$temporary/aligned.apk"
"$tools/apksigner" sign --ks "$RHYTHMOS_RELEASE_KEYSTORE" --ks-key-alias "$RHYTHMOS_RELEASE_KEY_ALIAS" \
    --ks-pass env:RHYTHMOS_RELEASE_STORE_PASSWORD --key-pass env:RHYTHMOS_RELEASE_KEY_PASSWORD \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
    --out "$temporary/signed.apk" "$temporary/aligned.apk"

"$tools/zipalign" -c -P 16 4 "$temporary/signed.apk"
certificate=$("$tools/apksigner" verify --print-certs "$temporary/signed.apk" |
    sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
if [[ -n ${RHYTHMOS_EXPECTED_SIGNER_SHA256:-} && "$certificate" != "$RHYTHMOS_EXPECTED_SIGNER_SHA256" ]]; then
    printf 'The signing certificate differs from the installed release certificate.\n' >&2
    exit 1
fi

badging=$("$tools/aapt" dump badging "$temporary/signed.apk")
if [[ "$badging" == *application-debuggable* ]]; then
    printf 'Expected a non-debuggable release APK.\n' >&2
    exit 1
fi
mv -f -- "$temporary/signed.apk" "$output"
printf '%s\n' "$badging" | sed -n '/^package:/p; /^sdkVersion:/p; /^native-code:/p'
printf 'Signing certificate SHA-256 %s\n' "$certificate"
sha256sum "$output"
