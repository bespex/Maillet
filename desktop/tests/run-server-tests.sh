#!/usr/bin/env bash
# Runs the tests that need a mail server (marked #[ignore]) against throwaway containers: Dovecot for IMAP,
# smtp4dev for SMTP. Each group starts on a fresh server, because the tests move and delete mails.
# Usage: desktop/tests/run-server-tests.sh   (needs Docker, Python 3 and a Rust toolchain)
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
cd "$here/../src-tauri"

gmail=""
cleanup() { [ -z "$gmail" ] || kill "$gmail" 2>/dev/null || true; docker rm -f maillet-imap maillet-smtp >/dev/null 2>&1 || true; }
trap cleanup EXIT

start_imap() {
  docker rm -f maillet-imap >/dev/null 2>&1 || true
  docker run -d --name maillet-imap -e USER_PASSWORD=testpass -p 127.0.0.1:31143:31143 -p 127.0.0.1:31993:31993 dovecot/dovecot:latest >/dev/null
  for _ in $(seq 1 40); do
    if python3 "$here/dovecot/seed.py" "$1" >/dev/null 2>&1; then return 0; fi
    sleep 1
  done
  echo "Dovecot did not come up" >&2; docker logs maillet-imap | tail -20 >&2; return 1
}

echo "== IMAP commands, new mail while connected"
start_imap initial
cargo test --locked imap_commands -- --ignored
cargo test --locked new_mail_against -- --ignored

echo "== Gmail: what is deleted for good goes to the trash"
start_imap initial
python3 "$here/dovecot/gmail.py" & gmail=$!
for _ in $(seq 1 40); do (exec 3<>/dev/tcp/127.0.0.1/31994) 2>/dev/null && break; sleep 0.25; done
cargo test --locked gmail_keeps -- --ignored
kill "$gmail"; gmail=""

echo "== Tidying the old inbox"
start_imap old
cargo test --locked old_inbox -- --ignored

echo "== Sending (draft, undo, SMTP, copy in Sent)"
start_imap initial
docker rm -f maillet-smtp >/dev/null 2>&1 || true
docker run -d --name maillet-smtp -e ServerOptions__TlsMode=StartTls -p 127.0.0.1:31025:25 -p 127.0.0.1:31080:80 rnwood/smtp4dev >/dev/null
for _ in $(seq 1 60); do curl -fsS -o /dev/null http://127.0.0.1:31080/api/messages 2>/dev/null && break; sleep 1; done
cargo test --locked send_flow -- --ignored

echo "== Searching in all folders"
cargo test --locked search_on -- --ignored

echo "== Invitations"
cargo test --locked invite_behind -- --ignored
echo "All server tests passed."
