# MooInfo signed restart updates

[English README](README.md) · [简体中文 README](README.zh-CN.md)

## User flow

Starting with 1.2.1, FlatLaf macOS Dark, automatic checks and silent verified downloads are enabled by default for new profiles. Existing preferences remain unchanged; both options can be changed in Settings. The manual check uses the same download and verification process. Only published, non-prerelease GitHub releases are discovered. The archive, length and SHA-256 must match a manifest signed by the independent MooInfo Ed25519 public key embedded in the client. The manifest binds repository, tag, commit and all four target assets. An unsigned, missing, corrupt or unsupported update offers the official release page instead; it is never executed.

After explicitly choosing Restart and update, the app stages the complete native image beside its installation, creates an independent helper runtime, waits for helper acknowledgement, saves settings, and exits. The helper waits for the original process identity to exit, locks the profile, makes a bounded snapshot of `~/.MooInfo/config`, then swaps the two application directories and relaunches the native app. The new bootstrap validates the transaction and only acknowledges successful startup after the main UI and initial overview have initialized. If the new process exits before readiness and the profile lock is free, the previous app is restored. If settings changed, it is not relaunched and the snapshot is preserved; if the process is still running or readiness is uncertain, both apps and the snapshot are retained. No process is forcibly killed and no profile data is overwritten.

The profile lock is obtained before packaged app initialization. Development/IDE launches are not eligible for restart replacement. macOS requires the original app name, bundle identity and a writable, non-linked installation directory with bundled Java. Portable Windows/Linux require the original directory name and a user-owned location; installer-managed system paths are manual-only. Apple Developer ID/notarization is separate from the update signature; no Gatekeeper bypass is performed.

## Cleanup and recovery

Private cache: `~/.MooInfo/restart-updates`. Sibling transition stages: `.mooinfo-restart-update-<UUID>`. Each stage contains a plan, log, previous application, settings snapshot and startup receipts. Completed stages (with matching ready/completed receipts) are removed after seven days, stale known cache parts after one day; older archives are subject to bounded cleanup. Uncertain, incomplete and recovery-required stages are never removed by the janitor. Cleanup runs on startup and every 24 hours.

For a failed update, close MooInfo, preserve the transition stage and the profile, inspect `update.log` and any startup logs. If the new settings differ, reinstall the newer version or manually recover the saved configuration after making a separate backup. Do not delete the recovery record or replace live files while the app is running. Versions 1.1.6 and earlier require a one-time manual installation of a current [official package](https://github.com/rememberber/MooInfo/releases/latest); 1.1.7 was the first signed-channel release. Restart-update ZIPs are internal updater assets, not regular installers.

## Release pipeline

The ordinary installers remain DMG/EXE/DEB and portable archives. Each platform requires its primary installer before publishing. If JavaPackager omits a macOS DMG, the native packaging stage creates and verifies a drag-to-Applications DMG directly from the signed application image without Finder automation. A missing Windows EXE or Linux DEB fails the build. Every native build also creates a complete restart-update ZIP, preserving relative symlinks and executable modes; the Java extractor verifies layout, identity and local macOS codesign. The GitHub tag job signs all four exact archive hashes, creates a draft, uploads all assets and publishes only once the complete set is present. Manual workflow dispatch builds artifacts only, never overwrites an official release.

The key is product-specific and is not shared with WePush or MooTool. Keep the private key outside the repository and configure `MOOINFO_OTA_SIGNING_KEY_ID=mooinfo-java-ota-v1` and `MOOINFO_OTA_SIGNING_KEY_PKCS8_BASE64` in repository Actions secrets before publishing. Only the SPKI public key is bundled. Never rotate or regenerate the key without a trust migration plan. The signing script refuses a wrong key or missing architecture. The branch version metadata and official download links may be promoted only after the release is public and validated.

Local validation:
```sh
mvn -B -ntp -Djava.awt.headless=true test
python3 -m unittest discover -s scripts -t .
```
