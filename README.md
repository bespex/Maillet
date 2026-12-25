# Maillet

**Your mail, rethought: a quick look, a clear decision, an empty inbox.**

Maillet is a mail client that lives in the system tray and organises mail around what you do with it. See
what's new at a glance, decide each mail with one click, keep what matters and track the answers you wait for.
One-time passwords appear the moment they arrive.

You read, decide and write mail in Maillet: new mails, replies and forwards, with attachments. An Android app
with the same way of working is in [`android/`](android/README.md).

**Website:** https://bespex.github.io/maillet/ · part of [be spex](https://bespex.github.io) – small, focused apps for Linux

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="desktop/docs/images/maillet-home-dark.png">
  <img src="desktop/docs/images/maillet-home-light.png" width="700" alt="Maillet's overview: a tab per mailbox, a pinned mail, a fresh login code and the new mails as cards, newsletters in a list below">
</picture>

## Install

### Desktop (Linux)

Ubuntu 24.04+, Linux Mint 22+, Debian 13+ (`x86_64`).

- **APT repository (recommended):** set up the [be spex APT repository](https://bespex.run/apt/)
  once so updates arrive with `sudo apt upgrade`:
  ```sh
  sudo apt install maillet
  ```
- **`.deb` package:** download `maillet_*_amd64.deb` from the
  [latest release](https://github.com/bespex/Maillet/releases/latest) and run
  `sudo apt install ./maillet_*_amd64.deb`.
- **AppImage:** download `Maillet_*_amd64.AppImage` from the same release, make it executable
  (`chmod +x Maillet_*_amd64.AppImage`) and run it. Maillet checks for newer versions and offers to
  replace the AppImage in place (does not use zsync; for a menu entry use an AppImage manager such
  as [Gear Lever](https://flathub.org/apps/it.mijorus.gearlever)).

To uninstall: `sudo apt remove maillet`. Your settings in `~/.config/maillet/` are kept.

### Android

Requires **Android 13 or newer** (see [`android/README.md`](android/README.md)).

- **Obtainium (automatic updates):** import
  [`obtainium-spexlets.json`](https://bespex.github.io/obtainium-spexlets.json) in
  [Obtainium](https://obtainium.imranr.dev/) (tracks the `android-v*` releases).
- **Direct APK:** download `maillet-<version>.apk` from the
  [releases](https://github.com/bespex/Maillet/releases) named *Maillet Android*, open it on your
  phone and allow installation from your browser.
- **F-Droid / IzzyOnDroid:** planned.

> **Google Play Protect:** On first install outside the Play Store, Play Protect may ask for
> confirmation. You can verify the APK against its `.sha256` file or with
> `gh attestation verify <file> --owner bespex`.

### First-time setup & sync Desktop ↔ Phone

1. Start **Maillet** from your application menu and add your IMAP/SMTP account under
   *Settings → Accounts* (see [Setting up accounts](desktop/docs/accounts.md)).
2. On Android, add the same IMAP/SMTP account. Mailbox state (read, starred, filed) lives on your
   mail server, and shared Maillet settings and rules sync automatically via IMAP between Maillet
   Desktop (`0.9.0+`) and Maillet Android (`0.4.0+`).

## Features

- **One click away** – Maillet sits in the tray and opens as a compact window: all your mailboxes, the new
  mails first.
- **People before noise** – newsletters and automatic mails are set apart, so the mails written to you stand
  out. A small label says what a mail was taken for; click it to see why, to unsubscribe, or to clear all mails
  of that sender.
- **Keep what matters** – star a mail to keep it under *Kept*, and mark a sent mail "waiting for answer": it
  shows its age and a nudge, and *Answer is here* when the reply arrives. The state lives on your mail server
  (stars and folders), so nothing is locked in.

  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="desktop/docs/images/maillet-kept-dark.png">
    <img src="desktop/docs/images/maillet-kept-light.png" width="700" alt="Maillet's Kept view: mails you starred and the answers you are waiting for">
  </picture>
- **Decide, file, archive** – every mail gets its place with one click or one key, and one step back if you
  change your mind. Mails you moved to the archive, spam or the trash come back from there. The aim is an empty
  inbox, not a full one.
- **Write** – new mail, reply to one or all and forward with attachments, Cc and Bcc, a sender account and address
  suggestions from your sent mail. A mail waits a few seconds before it leaves, so you can take it back.
- **Find** – search what is on screen, or every folder on your mail servers, by sender, recipient, subject or text.
- **One-time passwords** – login codes and magic links are recognised as they arrive and offered for copying
  or opening, without opening the mail. Codes in German and English mail are found without any setup, on the
  desktop and on the phone; for the rest, and for links, the desktop has a catalog of rules and you can write
  your own.

  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="desktop/docs/images/popup-code-dark.png">
    <img src="desktop/docs/images/popup-code-light.png" width="400" alt="Popup showing the code 482913 from a GitHub mail, with the buttons Copy and Copy and destroy">
  </picture>
- **Labels that help** – a code, an invitation or an answer you began is named by a small label with an arrow on the mail.
  Click it to copy the code, to see the appointment and hand it to your calendar, or to write on.
- **One after the other** – *Done* in an open mail brings up the next one in *In view*; *Undo* stays at hand.
- **All your mailboxes** – mailbox.org, Posteo, Fastmail, Gmail, GMX, your company account and most others with IMAP. New mail
  arrives at once (IMAP IDLE), without polling.
- **Private by default** – Maillet talks to your mail servers and nobody else. Passwords are kept in the
  system keyring.

## Usage

1. Start **Maillet** from your application menu. Its icon appears in the system tray.
2. Click the tray icon and choose **Settings**. Under **Accounts**, click **+ Add account** and enter your
   mail server, username and password. **Test connection** checks them before you save. For Gmail, Proton
   Mail and others, see [Setting up accounts](desktop/docs/accounts.md).
3. Click the tray icon to open Maillet: new mails come first. Read a mail, then decide: keep it, file it or
   archive it, or write an answer.
4. One-time passwords need no setup. If a service's codes are not found, open **One-Time Passwords** in the
   settings and click **+** next to the service under **Catalog**, or create your own rule under **Rules**, see [Rules](desktop/docs/rules.md).

Day to day:

- **Code popup:** Enter or a click copies the code and marks the mail as read, Esc dismisses it. *Copy and destroy* also deletes the
  mail. Several codes at once are stacked, and each disappears after two minutes.
- **Attachments:** *View* opens an attachment with the program registered for its type, on a temporary copy
  that never lands in your Downloads folder. *Save* asks where to store it.
- **Autostart:** *Settings → General → Start Maillet at login* starts Maillet with your desktop.
- **Tray menu:** *Check now* checks all mailboxes immediately; the menu also opens *Settings* and *About*.
- **Popup or sidebar:** under *Settings → General → Window* Maillet opens either as a popup at the tray
  icon or as a sidebar over the full height of the screen, on the side of the tray icon or an edge you
  pick. The choice holds for the tray click and the global shortcut alike. Clicking elsewhere hides the
  popup and sends the sidebar behind other windows; pinned (📌), either stays in front while you work
  elsewhere.
- **Connection problems** show up on the account card and as a desktop notification. Maillet reconnects on
  its own.
- **No popup for a code?** The *Log* tab shows every checked mail and why each rule did or didn't match.
  See [Why wasn't a code detected?](desktop/docs/rules.md#why-wasnt-a-code-detected)

### AI assistants (MCP)

`maillet mcp` lets an AI assistant list and read your mails over MCP (stdio); it cannot send, move or
delete anything, and reading does not mark a mail as read. Login codes and link addresses are left
out. What the assistant reads goes to its provider, so connect it only if you want that.
Claude Code: `claude mcp add --scope user maillet -- maillet mcp`.

## Privacy & security

- **Everything stays on your computer.** Maillet talks only to your mail servers. The only other request
  loads the rule catalog from GitHub.
- **Codes are not stored.** The *Log* tab keeps sender, subject and rule results in memory only, with codes
  masked.
- **Viewed attachments** are read-only copies in `$XDG_RUNTIME_DIR` (memory, emptied at logout) and are
  removed when Maillet quits or starts, or after a day at the latest.
- **Your passwords stay safe.** They're kept in the system keyring (GNOME Keyring, KWallet), never in a plain
  text file.

## Documentation

- [Setting up accounts](desktop/docs/accounts.md): IMAP settings for common providers, connection problems
- [Rules](desktop/docs/rules.md): code and link rules, patterns, catalog, sharing rules, why a code wasn't detected
- [Codes from your browser](desktop/docs/api.md): the local HTTP API for Tampermonkey and other scripts
- [Configuration files](desktop/docs/configuration.md): where settings, rules and passwords are stored
- [Rule catalog](catalog/README.md): format and how to contribute

## Build from source

One repository for both apps: `desktop/` (this app) and [`android/`](android/README.md); the rule catalog is in `catalog/`.

See [desktop/DEVELOPMENT.md](desktop/DEVELOPMENT.md): building from source, tests, releases, architecture.

## License

MIT – see [LICENSE](LICENSE). © 2026 Bert Speckels. Maillet started as a fork of
[OTP Scout](https://github.com/Skrrytch/OTP-Scout).

The motifs of the empty inbox are icons from [Lucide](https://lucide.dev), ISC License, see [docs/licenses/lucide.txt](desktop/docs/licenses/lucide.txt).
