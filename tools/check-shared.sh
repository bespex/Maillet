#!/usr/bin/env bash
# Desktop and Android keep copies of a few data files and test cases (see android/docs/EINSTELLUNGEN-AUF-DEM-SERVER.md).
# This fails when a pair has drifted apart.
set -euo pipefail
cd "$(dirname "$0")/.."
status=0
check() {
  if cmp -s "$1" "$2"; then echo "same:      $2"; else echo "DIFFERENT: $1  <>  $2" >&2; status=1; fi
}
check desktop/src-tauri/data/empty-moments-v1.json android/app/src/main/assets/empty-moments.json
check desktop/src-tauri/data/mail-providers-v1.json android/app/src/main/assets/mail-providers.json
check desktop/src-tauri/data/folder-roles-v1.json android/app/src/main/assets/folder-roles.json
check desktop/src-tauri/src/base/settings-merge-cases.json android/mailcore/src/test/resources/settings-merge-cases.json
check desktop/src-tauri/data/code-words-v1.json android/mailcore/src/main/resources/run/bespex/maillet/core/code-words.json
check desktop/src-tauri/src/features/otp/code-cases.json android/mailcore/src/test/resources/code-cases.json
check desktop/src-tauri/src/mail/unsubscribe-cases.json android/mailcore/src/test/resources/unsubscribe-cases.json
check desktop/src-tauri/src/mail/invite-cases.json android/mailcore/src/test/resources/invite-cases.json
check desktop/src-tauri/src/mail/classify-cases.json android/mailcore/src/test/resources/classify-cases.json
exit $status
