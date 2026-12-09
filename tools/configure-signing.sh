#!/usr/bin/env bash
# Local trusted machine only. No signing key is ever included in source control.
set -euo pipefail
umask 077
repo="${1:?Usage: bash tools/configure-signing.sh OWNER/REPO [existing-keystore]}"
key="${2:-$HOME/.harmon-signing/harmon-release.jks}"
mkdir -p "$(dirname "$key")"
if [[ ! -f "$key" ]]; then
  echo 'Creating permanent signing key. Save its password and back up the file securely.'
  keytool -genkeypair -keystore "$key" -storetype PKCS12 -alias harmon -keyalg RSA -keysize 4096 -validity 36500 -dname 'CN=Gaganatha, O=Harmon, C=LK'
fi
read -rsp 'Keystore password: ' password; echo
# PKCS12 uses the same password for key and store; check before uploading.
keytool -list -keystore "$key" -storepass "$password" -alias harmon >/dev/null
base64 < "$key" | tr -d '\n' | gh secret set HARMON_KEYSTORE_BASE64 --repo "$repo"
printf '%s' "$password" | gh secret set HARMON_KEYSTORE_PASSWORD --repo "$repo"
printf '%s' harmon | gh secret set HARMON_KEY_ALIAS --repo "$repo"
printf '%s' "$password" | gh secret set HARMON_KEY_PASSWORD --repo "$repo"
unset password
echo 'Signing secrets configured. Keep the same signing key permanently; never commit or share it.'
