#!/usr/bin/env bash
# Uploads the release key in ~/keystores to the GitHub repository as Actions secrets,
# so the release workflow signs with the same key as local builds.
#
# Values travel through pipes into `gh secret set`, never through arguments or
# output, so nothing shows up in the process list or in a terminal log. Safe to run
# again: it overwrites the secrets with the same values.
#
#   scripts/setup-secrets.sh
set -euo pipefail

REPO="${BORDEAUX_REPO:-Marukiee/Bordeaux}"
DIR="${BORDEAUX_KEYSTORES:-$HOME/keystores}"

for file in bordeaux-release.jks bordeaux-release.password; do
  [ -s "$DIR/$file" ] || { echo "missing $DIR/$file (run scripts/android-keystore.sh first)" >&2; exit 1; }
done

set_secret() { # name, then the value on stdin
  gh secret set "$1" --repo "$REPO" >/dev/null
  echo "set $1"
}
b64() { base64 <"$1" | tr -d '\n'; }
text() { tr -d '[:space:]' <"$1"; }

b64 "$DIR/bordeaux-release.jks" | set_secret ANDROID_KEYSTORE_B64
text "$DIR/bordeaux-release.password" | set_secret ANDROID_KEYSTORE_PASSWORD
printf '%s' bordeaux | set_secret ANDROID_KEY_ALIAS
# A PKCS12 keystore has one password for the store and the key.
text "$DIR/bordeaux-release.password" | set_secret ANDROID_KEY_PASSWORD

echo "done, names only:"
gh secret list --repo "$REPO"
