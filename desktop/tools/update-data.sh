#!/bin/sh
# Copies the data files Maillet ships (the offline copy) from the Data repository
# (github.com/bespex/Data, `main` branch) into src-tauri/data/. Run before a release.
#
#   tools/update-data.sh            from GitHub
#   tools/update-data.sh ../../../Data    from a local clone
set -eu
root="$(cd "$(dirname "$0")/.." && pwd)"
base="https://raw.githubusercontent.com/bespex/Data/main"
get() { # <path in Data> <target file>
  if [ -n "${1:-}" ] && [ -n "${local:-}" ]; then cp "$local/$1" "$root/src-tauri/data/$2"; else curl -fsSL "$base/$1" -o "$root/src-tauri/data/$2"; fi
  echo "src-tauri/data/$2"
}
local="${1:-}"
mkdir -p "$root/src-tauri/data"
get folder-roles/v1/roles.json folder-roles-v1.json
get mail-providers/v1/providers.json mail-providers-v1.json
get empty-moments/v1/moments.json empty-moments-v1.json
