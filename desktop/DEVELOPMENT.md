# Maillet — Development

Technical notes for building, packaging and extending Maillet. User documentation lives in [README.md](README.md) and [docs/](docs/): [accounts](docs/accounts.md), [rules](docs/rules.md), [local API](docs/api.md) and [configuration files](docs/configuration.md).

## How It Works

Maillet is built in layers; dependencies only point downwards:

| Layer | Path | Job |
|---|---|---|
| App | `src-tauri/src/app/` | tray icon (StatusNotifierItem via `ksni`), windows, Tauri commands, watcher tasks |
| Features | `src-tauri/src/features/` | look at new mails and attach *findings*; OTP detection (`features/otp/`) is one feature among others |
| Mail core | `src-tauri/src/mail/` | check mailboxes, keep the unread mails (`MailStore`), read, mark and move mails |
| Base | `src-tauri/src/base/` | configuration, keyring, log, connection status |

- **Watcher:** one IMAP connection per account. On connect it loads the newest 200 unread mails (header plus the first 4 KB of the body for the preview, `BODY.PEEK`, so nothing is marked as read), then waits in **IDLE** ([RFC 2177](https://tools.ietf.org/html/rfc2177)). After every wake-up it re-syncs the unread list, so mails read or moved elsewhere disappear. IDLE is re-issued every 5 minutes; commands time out after 30 s; failed connections reconnect with exponential backoff (5 s … 5 min).
- **Features:** mails arriving while Maillet runs go through the feature pipeline (`features::Feature`). A feature may ask for the full body; it is fetched once for all features. The OTP feature matches the user's rules, then searches the mail without a rule (`detect.rs`; the words in `data/code-words-v1.json` and the test mails in `code-cases.json` are shared with Android's `Codes.kt`, `tools/check-shared.sh` compares them), and opens the code popup. A missed code or a false alarm: add the mail, made anonymous, to `code-cases.json` first.
- **Invitations:** `mail/invite.rs` reads the calendar file of a mail (time zones from the file itself); Android's `Invite.kt` does the
  same, both are held to `invite-cases.json`. The list knows an invitation by the heads of the mail's parts, the details come when it is read.
- **Unsubscribing:** `mail/unsubscribe.rs` reads the ways out of a newsletter from its headers and takes the simplest one, only on the user's click. Android's `Unsubscribe.kt` does the same; both are held to `unsubscribe-cases.json`.
- **Commands:** reading, marking and archiving use a second connection per account (the watcher sits in IDLE), kept for reuse for up to 4 minutes. *Erledigt* marks the mail as read and moves it to the `\Archive` folder, Gmail's `\All`, or a folder named *Archive*/*Archiv*. Deleting moves to `\Trash`.
- **Numbering:** a mail id holds the UIDVALIDITY its UID belongs to. Every command on one mail opens the mailbox anew and compares it (`SameNumbering`); after a renumbering nothing is done and the watcher reads the mailbox again.
- **Quitting while sending:** `compose::hold_exit` holds the exit until the waiting mail is out (undo still works; quitting twice does not wait). `~/.local/share/maillet/sending.json` notes the subject of what is under way, so that the next start can tell about a mail that was cut off.
- **Old inbox:** `app/tidy.rs`. After setting up an account (and once after the update that brought it), a window asks about inbox mails without a star older than a fixed day: move them to the archive (`Commands::archive_old`, chunks of 200, read state untouched, undo by Message-ID with `restore_old`), hide them (`old_before` in the account), or show everything. The day is fixed in the account, it never moves.
- **Microsoft 365:** `mail/graph.rs` offers the same operations through Microsoft Graph (device code sign-in, polling every minute, immutable ids mapped to numeric uids). `Commands` and the watcher pass Graph accounts on to it; the app does not distinguish. User guide: [docs/outlook.md](docs/outlook.md). `cargo test graph` runs it against a fake Graph server.
- **Tray:** the number of mails under *In view* (inbox without star and without bulk mail, read or not, plus the inbox mails not loaded) is drawn into the icon. The window reports the number per account (`report_blick`), because only it knows exactly what it shows; until it has, the store counts the same rule itself (`MailStore::blick_counts`). It is zero exactly when the window says everything is decided; a left click opens the window at the icon. Built on StatusNotifierItem directly, because libappindicator does not report left clicks. On X11 the window activates itself like a pager would (`_NET_ACTIVE_WINDOW`), otherwise focus-stealing prevention keeps it unfocused. The click delivers the screen coordinates of the icon, so on X11 the window opens at the icon whether the panel is at the top or bottom (tested on Cinnamon/X11, 2026-11-11; KDE and GNOME still to test); under Wayland the compositor places it.
- **One instance, and Spex:** `app/instance.rs`, on the crate `bespex-spexlet` of the kit (lock, socket and message form; `docs/interop.md` there). The first Maillet holds a lock and listens on `$XDG_RUNTIME_DIR/bespex/maillet.sock` (0600); a second start only brings its window to the front. Over the same socket Spex finds and reads loaded mails (`find_mails`, `read_mails`; they stay unread, one-time codes and link addresses are cut out by `otp/hide.rs`) and opens a mail with text, subject and perhaps a receiver, or as the answer to a listed mail (`compose`); checking and sending are up to the user. Everything Spex uses is a tool in `ai::TOOLS`, listed with `tools` and called with `call`; the same names as requests of their own stay for an older Spex. What each takes and answers is described in `docs/TECHNIK.md` of Spex. The other way round, *As a task* / *As an idea* at a summary (`spex_cards` in `app/spex.rs`) hands cards to the window of Spex; only the click there puts them into Tasqlet. The glasses in the top bar (`spex_inbox`) open that window with the inbox as what the next request is about. `SPEX_CONFIG_DIR` moves the socket to a folder of its own for tests.
- **Tasqlet:** `app/links.rs`. *As a task* in an open mail runs `tasqlet add --plain --link mid:<Message-ID> --name … -- <subject>`; the button is there when `tasqlet` is in the `PATH`. The way back is `maillet mid:<Message-ID>` (`MimeType` in `maillet.desktop`): a running Maillet gets it as `open_mail` over the socket, otherwise it waits for the page. The mail is searched for in all folders of all accounts (`Commands::find_mail`). Such an address may come from any website, so only a clean Message-ID gets through, and all it does is show a mail. An AppImage is not registered with the desktop by itself.
- **Address book:** `app/contacts.rs`, on the crate `bespex-dav` of the kit. One CardDAV account of its own, independent of the mail accounts, only read: at the start, every hour, and five minutes after a failure. What was read is kept in `~/.local/share/maillet/contacts.json`. The contacts give address suggestions while writing, their mails count as mails from people (`SenderKinds`; the user's own correction and noreply addresses come first), and the open mail warns when somebody uses the name of a contact at an address that is neither in the address book nor one the user has written to.
- **Shared accounts:** `~/.config/bespex/accounts.json` (kit, `docs/interop.md`). Maillet writes down its accounts there without the password, except switched-off ones and Microsoft 365, and offers those of the other apps for the address book. Their password is read only after the click; Maillet checks it and keeps a copy of its own.
- **AI assistants:** `maillet mcp` (`app/ai.rs`, server from `bespex-spexlet`) serves `list_mails`, `read_mails` and `find_contact` (people of the address book to a name, `bespex_dav::find`) over MCP (stdio). Every call goes over the socket to the running Maillet, which is started if there is none; `list_mails` asks the mail servers for a folder of all accounts (at most 500 mails per account; words are looked for in people, subject and the beginning of the text), and `read_mails` also takes the ids of that list. Spex gets the same tools directly over the socket, and those marked `For::Family` (`compose`, `open_mail`, `trash_mail`), which `maillet mcp` neither lists nor calls. Codes and links are cut out as above, and nothing is marked as read.
- Bodies are decoded with `mail-parser` (multipart, quoted-printable, base64, charsets); cut-off MIME parts of the preview are closed before parsing.

## Translations

User-facing texts of the Maillet window, the settings window (keys `set.*`, static texts marked with `data-t`, `data-t-html`, `data-t-title`, `data-t-ph`), the tray menu, notifications, account status lines and window titles live in `dist/i18n/<code>.json` (flat `key → text`, `{name}` placeholders, `_one` for the singular). English (`en.json`) is the default and the fallback for missing keys; German (`de.json`) is available. The language is chosen under *Settings → General* and stored as `language` in `config.json`.

To add a language: copy `en.json` to `<code>.json`, translate the values, and add the file to `TABLES` in `src-tauri/src/base/i18n.rs`. A unit test checks that every table has the same keys.

## Building from Source

Requirements: Linux with GTK 3 and WebKit2GTK 4.1, a StatusNotifierItem tray (Cinnamon, KDE, XFCE; GNOME with the AppIndicator extension); Rust 1.90+.

```bash
sudo apt install build-essential pkg-config \
  libwebkit2gtk-4.1-dev libgtk-3-dev \
  librsvg2-dev libssl-dev libdbus-1-dev

git clone https://github.com/bespex/Maillet.git
cd Maillet/desktop
./run.sh              # debug build of the working tree, then start it
./run.sh --release    # optimized build, as packaged
```

### Tests

In `src-tauri/`:

```bash
cargo test                    # unit tests
cargo clippy --all-targets
```

All server tests in one go (starts and removes the containers itself, a fresh server per group): `desktop/tests/run-server-tests.sh`. The workflow `.github/workflows/desktop.yml` runs it, `cargo test`, `cargo clippy -D warnings` and a lookup of known holes in the dependencies on every push and pull request; `tools/check-shared.sh` checks that the files shared with Android are still the same.

**Integration test against a local IMAP server** (Dovecot in Docker, no real mailbox involved):

```bash
docker run -d --name maillet-imap -e USER_PASSWORD=testpass \
  -p 127.0.0.1:31143:31143 -p 127.0.0.1:31993:31993 dovecot/dovecot:latest
python3 tests/dovecot/seed.py initial         # 4 unread mails, 1 read, folder "Archive"
cargo test imap_commands -- --ignored         # preview, read/unread, archive, delete
cargo test new_mail_against -- --ignored      # a mail that arrives while the command connection is open
python3 tests/dovecot/seed.py old             # 60 mails from 30 days ago (some read, some starred) and 2 from today
cargo test old_inbox -- --ignored             # tidying the old inbox: move in chunks, read state kept, undo
docker rm -f maillet-imap
```

**Sending** needs an SMTP test server next to it (smtp4dev: takes every mail, delivers none, lists them on port 31080):

```bash
docker run -d --name maillet-smtp -e ServerOptions__TlsMode=StartTls \
  -p 127.0.0.1:31025:25 -p 127.0.0.1:31080:80 rnwood/smtp4dev
cargo test send_flow -- --ignored             # draft, undo, SMTP, copy in Sent, draft removed
docker rm -f maillet-smtp
```

To try the whole app against it, add an account *127.0.0.1:31993, SSL, accept self-signed certificate, user `test@maillet.example`, password `testpass`*; for sending add SMTP *127.0.0.1:31025, STARTTLS*. `seed.py otp` delivers a mail with a login code, `seed.py seen-first` marks a mail as read from "another client"; `seed.py old` makes an old inbox to tidy up (*Settings → Accounts → account → Old inbox*).

## Packaging & Releases

```bash
cargo install tauri-cli --version "^2" --locked
cargo tauri build --bundles deb      # → target/release/bundle/deb/ (add appimage for the AppImage)
```

The menu entry in the package comes from `src-tauri/maillet.desktop` (a Tauri template, `Categories=Network;Email;`). It is wired up for deb via `bundle.linux.deb.desktopTemplate`. For a local run, copy the file to `~/.local/share/applications/` and fill in `Exec` and `Icon`.

A package built locally only runs on systems with the same or a newer glibc. Official releases are therefore built by GitHub Actions on Ubuntu 24.04 ([`.github/workflows/release.yml`](.github/workflows/release.yml)):

1. Bump `version` in `src-tauri/tauri.conf.json` and `src-tauri/Cargo.toml`.
2. Write a *What's new* section, grouped by feature area as in earlier releases, into `release-notes/<version>.md`: it becomes the text of the release.
3. Commit, then tag and push: `git tag v0.4.0 && git push origin v0.4.0`
4. The workflow tests, builds the `.deb` and the signed AppImage, and publishes a GitHub release with both, `latest.json` (read by the AppImage's updater) and `SHA256SUMS`. It needs the repository secret `TAURI_SIGNING_PRIVATE_KEY` (the updater key, see `plugins.updater.pubkey`).

Started by hand (Actions → Release → Run workflow) it does everything except publishing. The steps are [shared by all be spex apps](https://github.com/bespex/.github).

## Screenshots

The images in `docs/images/` are rendered from `dist/` in headless Chrome, with demo data instead of the app ([`docs/screenshots/mock-tauri.js`](docs/screenshots/mock-tauri.js)). No real accounts, senders or codes end up in them. After UI changes, run:

```bash
python3 docs/screenshots/make.py                # all, light and dark
python3 docs/screenshots/make.py rule-editor    # single image
```

The demo data and the scenario for each image are in `mock-tauri.js`; size and page in `make.py`.

## Architecture

```
dist/                  — Windows (HTML/CSS/JS, no build step)
├── app.html           — the Maillet window (inbox, tasks, mailboxes)
├── index.html         — settings
├── code.html          — code popup
├── about.html         — about
├── i18n/              — translations, shared with the backend
├── kit/               — shared be spex kit (look.js, look-early.js apply it)
src-tauri/src/
├── main.rs            — entry point
├── app/               — state, Tauri commands, watcher tasks
│   ├── tray.rs        — tray icon and menu (StatusNotifierItem via ksni)
│   ├── windows.rs     — Maillet window, settings, about, code popup
│   ├── shortcut.rs    — global shortcut (X11)
│   ├── instance.rs    — single instance and the socket for Spex
│   ├── ai.rs          — the tools for Spex and, over `maillet mcp`, for AI assistants
│   ├── contacts.rs    — address book over CardDAV, accounts shared with the other apps
│   ├── attachments.rs — view and save attachments
│   └── updates.rs     — AppImage updates
├── features/          — look at new mails, attach findings
│   ├── notify.rs      — desktop notifications for mails from people
│   └── otp/           — one-time codes and login links
│       ├── rules.rs, rule_store.rs — rule model, matching, rules.json
│       ├── catalog.rs — rule catalog from GitHub, with local cache
│       ├── suggest.rs — rule suggested from an open mail
│       ├── api.rs     — local HTTP API
│       ├── detect.rs — finds codes without a rule; words and cases shared with Android
│       ├── hide.rs    — cuts codes and link addresses out of texts for Spex
│       └── popup.rs   — code popup window
├── mail/              — mail core
│   ├── imap.rs        — IMAP: watcher (IDLE) and command connection
│   ├── graph.rs       — Microsoft 365 / Outlook.com via Graph
│   ├── store.rs       — the mails of all accounts
│   ├── model.rs, parse.rs — mail model, MIME parsing
│   ├── sanitize.rs    — makes mail HTML safe to show
│   └── classify.rs    — person/bulk detection and the user's corrections
└── base/              — configuration, keyring, log, status
    ├── config.rs, migrate.rs, status.rs, log.rs
    └── i18n.rs, notify.rs, open.rs, html.rs
```

| Component | Technology |
|---|---|
| Desktop framework | [Tauri v2](https://v2.tauri.app/) |
| Async runtime | [Tokio](https://tokio.rs/) |
| IMAP client | [async-imap](https://crates.io/crates/async-imap) |
| MIME parsing | [mail-parser](https://crates.io/crates/mail-parser) |
| TLS | native-tls (OpenSSL) |
| HTTP API | [axum](https://crates.io/crates/axum) |
| Secrets | [keyring](https://crates.io/crates/keyring) (Secret Service) |

## Rule Matching

| Field | Meaning |
|---|---|
| `sender` | Comma-separated globs (`*` = any text), case-insensitive. Empty = any sender |
| `subject` | Pattern: literal text, `*` = any text, whitespace = any whitespace, `{code}` = the code. Case-insensitive, matched anywhere in the subject |
| `body` | Code rules only, if the subject has no `{code}`: pattern containing `{code}`. Empty = first token matching `code_pattern` |
| `code_pattern` | Regex for the code itself (default `[A-Za-z0-9-]{4,12}`) |
| `link_prefix` | Link rules only: the first `http(s)://` URL starting with this (case-insensitive) is offered |

A rule needs a sender or a subject. Each account checks the rules tagged with its tag or `*`, in order; the first match wins. The full schema is in [docs/configuration.md](docs/configuration.md).

## Local HTTP API

Endpoints, token handling and a Tampermonkey example: [docs/api.md](docs/api.md). The server is in `src-tauri/src/api.rs`.

## Look (be spex kit)

Colour theme and style come from the shared be spex kit (`dist/kit`, fetched with `tools/update-kit.sh <tag>`): colour theme and style are chosen separately, as in every be spex app. They are picked in the settings under *Theme*. While the settings window is open the main window stays open so the choice is visible at once; closing the settings gives the focus back. The choice is stored as `appearance` in `config.json`, and all windows follow immediately (`dist/look.js`). Without a choice Maillet follows the system's light/dark setting (`auto`). Maillet offers the style axes shape, outline and bars. An earlier light/dark choice is carried over once (paper/graphite).

**Shared data** (`bespex/Data`): folder roles (`folder-roles/v1`), mail providers (`mail-providers/v1`) and the sayings of the empty inbox (`empty-moments/v1`). A copy ships in `src-tauri/data/` (refresh with `tools/update-data.sh [path to a local Data clone]` before a release); at the start the app uses the cached download or the copy, then fetches the newest file from `main` in the background (`src-tauri/src/base/data.rs`). The newest valid one wins; a file that breaks a rule is ignored as a whole.

