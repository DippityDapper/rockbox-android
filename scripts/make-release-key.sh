#!/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
STORE="${1:-$HOME/dev/keys/rockbox-release.jks}"
ALIAS=rockbox

if [ -e "$STORE" ]; then
  echo "$STORE already exists, so nothing was changed."
  exit 1
fi
if [ -e "$ROOT/keystore.properties" ]; then
  echo "$ROOT/keystore.properties already exists, so nothing was changed."
  exit 1
fi

read -r -s -p "Choose a password for the release key (at least 8 characters, no backslashes): " PASS
echo
read -r -s -p "Type it again: " AGAIN
echo
if [ "$PASS" != "$AGAIN" ]; then
  echo "The two passwords don't match."
  exit 1
fi
if [ "${#PASS}" -lt 8 ] || [[ "$PASS" == *\\* ]]; then
  echo "Use at least 8 characters and no backslashes."
  exit 1
fi

mkdir -p "$(dirname "$STORE")"
export ROCKBOX_KEY_PASS="$PASS"
keytool -genkeypair -keystore "$STORE" -storetype PKCS12 -alias "$ALIAS" \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Rockbox" \
  -storepass:env ROCKBOX_KEY_PASS -keypass:env ROCKBOX_KEY_PASS
chmod 600 "$STORE"

umask 077
printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' "$STORE" "$PASS" "$ALIAS" "$PASS" > "$ROOT/keystore.properties"

echo
echo "Release key: $STORE"
echo "Build settings: $ROOT/keystore.properties (git ignores it)"
echo "Back up the key file and keep the password safe. Every future update must be signed with this key."
