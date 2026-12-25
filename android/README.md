# Maillet Android

The Android companion of [Maillet](../README.md): a mail inbox that makes you decide. Every new mail
gets a quick decision (done, keep, file, noise) instead of piling up, one-time login codes show up
right in the inbox, and you can write, reply and forward with attachments. Everything runs directly
over IMAP and SMTP against your mail providers; there is no server of ours in between.

Status: active development (`0.4.0+`). Reading, deciding, writing, replying, forwarding with
attachments, one-time login codes, notifications and shared IMAP settings with Maillet Desktop
(`0.9.0+`) work. The concept, decisions and open points (in German) are in [`docs/`](docs/) and
[`../TODO.md`](../TODO.md).

## Install

Requires **Android 13 or newer**.

- **Automatic updates with [Obtainium](https://obtainium.imranr.dev/):** import
  [`obtainium-spexlets.json`](https://bespex.github.io/obtainium-spexlets.json) (tracks the
  `android-v*` GitHub releases of Daylet, Maillet and Tasqlet).
- **Direct APK:** download `maillet-<version>.apk` from the
  [releases](https://github.com/bespex/Maillet/releases) named *Maillet Android* (`android-v*`),
  open it on your phone and allow your browser to install apps when Android asks.
- **F-Droid / IzzyOnDroid:** planned (a dedicated be spex F-Droid repository and IzzyOnDroid listing
  are in preparation).

> **Google Play Protect notice:** Because the APK is signed with our own release key and installed
> outside the Play Store, Google Play Protect may ask for confirmation on first install. You can
> verify the downloaded file with the `.sha256` checksum or `gh attestation verify` from the release.

## First-time setup & sync with Desktop

1. Add your mail account: pick your provider (mailbox.org, Posteo, Fastmail, Gmail with an app
   password, GMX, etc.) or enter IMAP/SMTP details manually.
2. **Sync with Maillet Desktop (`0.9.0+`):** add the same IMAP account on both devices. Mailbox
   state (read, starred, archived/filed) lives on your IMAP server, and shared Maillet settings and
   rules sync automatically via IMAP.

## Build from source

Requires Java 21 and the Android SDK (`local.properties` with `sdk.dir`, API 36).

```sh
../tools/check-shared.sh
./gradlew :mailcore:test testDebugUnitTest lintDebug assembleDebug
```

A release is built and published by `.github/workflows/android-release.yml` when a tag
`android-v<versionName>` is pushed (matching `versionName` in `app/build.gradle.kts` and accompanied
by `release-notes/android-<versionName>.md`). The signing key is stored in repository secrets and
never committed.

## License

MIT, see [`../LICENSE`](../LICENSE).

The motifs of the empty inbox are icons from [Lucide](https://lucide.dev), ISC License, see
[`docs/licenses/lucide.txt`](docs/licenses/lucide.txt).
