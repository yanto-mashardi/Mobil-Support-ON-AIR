# Permanent signing and release

Use a trusted personal Linux/WSL computer with Java 17 (keytool), GitHub CLI,
Git and GNU coreutils. A VPS is a fallback only when the owner can secure it
and make an encrypted offline backup. Do not create the production key in CI.

1. The setup script prompts for GitHub CLI authentication if needed. On a headless VPS, open https://github.com/login/device on a phone or personal computer, enter the fresh code displayed in the terminal and authorize. Do not cancel the waiting terminal.
2. Clone this repository into a normal working directory, then run
   `bash scripts/setup-signing.sh` from the approved main branch.
3. Choose a unique strong password (at least 12 characters), retain it in a
   password manager, and securely back up the PKCS#12 file stored outside Git
   at `~/.on-air-signing/on-air-signing.p12`. The script never replaces an existing key.
4. Confirm BACKUP after making the encrypted offline backup. The script
   uploads four encrypted Actions secrets via stdin and sets the public
   SHA-256 certificate fingerprint as repository variable
   `ON_AIR_SIGNER_SHA256`. Never send passwords, private key, or base64
   keystore to chat or store them in source control. The script starts
   the Signed Android Release workflow on main.
5. Wait for the workflow to succeed; only then download the signed APK from
   GitHub Releases. Compare the public signer printed by the script with
   release-info.txt. Keep the backup for future upgrades.

The release workflow checks the signer against the pinned fingerprint,
application ID and build version. For subsequent releases it also verifies
the previous published APK has the same signer and a lower versionCode.
It never overwrites an existing release. To release a new version, increment
versionName and versionCode, merge and test the code, then dispatch
`gh workflow run release-android.yml -R yanto-mashardi/Mobil-Support-ON-AIR --ref main`.
Keep the same package and keystore. Never re-run key generation for a new version.

If an older debug APK has another signing certificate, Android requires one
uninstall before installing the production APK. Record settings first.
Subsequent signed updates should retain app data; actual device installation
must be tested.

For failed provisioning, re-run on the computer containing the original
keystore. The existing fingerprint must match. Do not remove the pinned
fingerprint or generate another key. If GitHub lists secrets but the key
is lost, stop and recover the original offline backup.
