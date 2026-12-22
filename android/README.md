# Maillet Android

The Android companion of [Maillet](https://github.com/bespex/Maillet): a mail inbox that makes you decide.
Every new mail gets a quick decision (done, task, file it, pin it, noise) instead of piling up, and you can
write, reply and forward. Everything runs over IMAP and SMTP against any mail service that offers them; there
is no server of ours in between.

Status: first release 0.1.0 in preparation. Mail reading, deciding, writing, replying, forwarding and
notifications work; search, contacts and attachments are still to come. The concept, the decisions and the
open points (in German) are in [`docs/`](docs/) and [`../TODO.md`](../TODO.md).

## Install

Download the APK from the [releases](https://github.com/bespex/Maillet/releases) (tags `android-v…`) page and open it on a phone with Android 13 or newer.
Add an account: pick your mail service from the list, or enter the servers yourself. Services that only allow
OAuth2 sign-in (Outlook.com) are not supported yet.

## Build

Needs the Android SDK (`local.properties` with `sdk.dir`) and Java 21.

```sh
./gradlew :mailcore:test assembleDebug
```

A release is built by the `Release` workflow when a tag `v<version>` is pushed; the signing key is a secret of the
repository.

## License

MIT, see [LICENSE](LICENSE).

The motifs of the empty inbox are icons from [Lucide](https://lucide.dev), ISC License, see [docs/licenses/lucide.txt](docs/licenses/lucide.txt).
