#!/usr/bin/env bash
# Private signing key of GMZ Connect in GitHub Actions, see docs/RELEASE.md.
#   app-signing.sh prepare       checks the secrets (from the environment) and writes the keystore to $RUNNER_TEMP
#   app-signing.sh check <apk>   checks that the APK is signed with this key and not with the public development key
set -euo pipefail

DEV_KEYSTORE=app/signing/gmz-shared.keystore  # public, password and alias are in app/mobile/build.gradle.kts
KEYSTORE=$RUNNER_TEMP/gmz-release.keystore
EXPECTED=$RUNNER_TEMP/gmz-certificate.sha256

fail() { echo "::error::$1" >&2; exit 1; }

dev_certificate() {
  [ -f "$DEV_KEYSTORE" ] || fail "$DEV_KEYSTORE doesn't exist"
  keytool -exportcert -keystore "$DEV_KEYSTORE" -storepass android -alias gmz | sha256sum | cut -d ' ' -f 1
}

case ${1:-} in
  prepare)
    missing=()
    for name in GMZ_KEYSTORE_BASE64 GMZ_KEYSTORE_PASSWORD GMZ_KEY_ALIAS GMZ_KEY_PASSWORD; do
      [ -n "${!name:-}" ] || missing+=("$name")
    done
    [ ${#missing[@]} -eq 0 ] || fail "Missing repository secrets: ${missing[*]}. Official releases need the private key, see docs/RELEASE.md"

    umask 077
    printf '%s' "$GMZ_KEYSTORE_BASE64" | base64 --decode > "$KEYSTORE" || fail "GMZ_KEYSTORE_BASE64 is not valid Base64"
    if ! keytool -exportcert -keystore "$KEYSTORE" -storepass:env GMZ_KEYSTORE_PASSWORD -alias "$GMZ_KEY_ALIAS" > "$EXPECTED.der"; then
      rm -f "$KEYSTORE" "$EXPECTED.der"
      fail "The keystore can't be opened. Check GMZ_KEYSTORE_PASSWORD and GMZ_KEY_ALIAS"
    fi
    sha256sum < "$EXPECTED.der" | cut -d ' ' -f 1 > "$EXPECTED"
    rm -f "$EXPECTED.der"
    if [ "$(cat "$EXPECTED")" = "$(dev_certificate)" ]; then
      rm -f "$KEYSTORE"
      fail "The secrets contain the public development key. Create a private key with tools/create-signing-key.ps1"
    fi
    echo "Private key found, SHA-256 of its certificate: $(cat "$EXPECTED")"
    ;;
  check)
    APK=$2
    APKSIGNER=${APKSIGNER:-$(printf '%s\n' "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -n 1)}
    report=$("$APKSIGNER" verify --verbose --print-certs "$APK") || fail "The signature of $APK is not valid"
    printf '%s\n' "$report" | grep -E '^Verified using|certificate (DN|SHA-256)' || true
    found=$(printf '%s\n' "$report" | tr -d '\r' | sed -n 's/.*certificate SHA-256 digest: *\([0-9a-fA-F]\{64\}\).*/\1/p' | tr 'A-F' 'a-f' | sort -u)
    [ -n "$found" ] || fail "apksigner reported no certificate"
    [ "$found" != "$(dev_certificate)" ] || fail "$APK is signed with the public development key"
    [ "$found" = "$(cat "$EXPECTED")" ] || fail "$APK is signed with another key: $found"
    echo "$APK is signed with the private key"
    ;;
  *)
    fail "usage: app-signing.sh prepare | check <apk>"
    ;;
esac
