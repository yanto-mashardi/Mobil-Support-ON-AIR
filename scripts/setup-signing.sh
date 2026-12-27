#!/usr/bin/env bash
# Run on the owner's trusted computer (Linux/WSL), not a CI runner.
set +x
set -euo pipefail
umask 077
export LC_ALL=C
repo=yanto-mashardi/Mobil-Support-ON-AIR
dir="$HOME/.on-air-signing"
key="$dir/on-air-signing.p12"
alias=on-air

for cmd in gh keytool sha256sum base64; do
  command -v "$cmd" >/dev/null || { echo "Missing dependency: $cmd" >&2; exit 1; }
done
[[ -t 0 ]] || { echo "Run interactively from a trusted terminal." >&2; exit 1; }
if ! gh auth status --hostname github.com; then
  echo "Login GitHub satu kali. Pada VPS, buka https://github.com/login/device di HP atau komputer."
  echo "Masukkan kode baru yang muncul pada terminal, lalu Authorize. Jangan tekan Ctrl+C."
  gh auth login --hostname github.com --web --git-protocol https
  gh auth status --hostname github.com
fi
pin=$(gh variable list -R "$repo" --json name,value --jq '.[] | select(.name=="ON_AIR_SIGNER_SHA256") | .value')
existing=$(gh secret list -R "$repo" --json name --jq '.[].name')
if [[ -z "$pin" ]] && grep -q '^ON_AIR_KEY' <<< "$existing"; then
  echo "Unpinned signing secrets already exist. Verify the existing certificate manually before proceeding." >&2
  exit 1
fi
if [[ ! -e "$key" ]]; then
  if [[ -n "$pin" ]] || grep -q '^ON_AIR_KEY' <<< "$existing"; then
    echo "Existing signing configuration found. Restore the original keystore; do not generate a replacement." >&2
    exit 1
  fi
  mkdir -p "$dir"
  chmod 700 "$dir"
  echo "Creating permanent keystore. Set a strong unique password and keep it in your password manager."
  keytool -genkeypair -storetype PKCS12 -keystore "$key" -alias "$alias" \
    -keyalg RSA -keysize 3072 -validity 14610 -dname "CN=ON-AIR Mobile"
fi
[[ -f "$key" && ! -L "$key" ]] || { echo "Keystore invalid." >&2; exit 1; }
chmod 600 "$key"
read -rs -p 'Enter the keystore password (hidden): ' ON_AIR_SETUP_PASSWORD
echo
export ON_AIR_SETUP_PASSWORD
trap 'unset ON_AIR_SETUP_PASSWORD' EXIT
[[ ${#ON_AIR_SETUP_PASSWORD} -ge 12 ]] || { echo "Use a strong password of at least 12 characters." >&2; exit 1; }
fingerprint=$(keytool -exportcert -storetype PKCS12 -keystore "$key" -alias "$alias" \
  -storepass:env ON_AIR_SETUP_PASSWORD | sha256sum | cut -d' ' -f1)
[[ "$fingerprint" =~ ^[a-f0-9]{64}$ ]] || exit 1
if [[ -n "$pin" && "${pin,,}" != "$fingerprint" ]]; then
  echo "Signer mismatch. Restore the original keystore. No secrets changed." >&2
  exit 1
fi
printf 'Keystore: %s\nPublic certificate SHA-256: %s\n' "$key" "$fingerprint"
echo "Make an encrypted offline backup of this file and retain the password separately."
read -r -p 'Type BACKUP after securely backing up the keystore: ' ack
[[ "$ack" == BACKUP ]] || { echo "No GitHub changes."; exit 1; }
# Pin first. Subsequent retries can only upload the same certificate.
if [[ -z "$pin" ]]; then
  gh variable set ON_AIR_SIGNER_SHA256 -R "$repo" --body "$fingerprint"
fi
base64 -w0 "$key" | gh secret set ON_AIR_KEYSTORE_BASE64 -R "$repo"
printf '%s' "$ON_AIR_SETUP_PASSWORD" | gh secret set ON_AIR_KEYSTORE_PASSWORD -R "$repo"
printf '%s' "$alias" | gh secret set ON_AIR_KEY_ALIAS -R "$repo"
printf '%s' "$ON_AIR_SETUP_PASSWORD" | gh secret set ON_AIR_KEY_PASSWORD -R "$repo"
unset ON_AIR_SETUP_PASSWORD
echo "Signing configuration saved. No private material committed."
gh workflow run release-android.yml -R "$repo" --ref main
echo "Build requested. View: https://github.com/$repo/actions/workflows/release-android.yml"
