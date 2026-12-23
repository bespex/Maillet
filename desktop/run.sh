#!/usr/bin/env bash
# Build Maillet as it is in the working tree and start it.
#
#   ./run.sh [ARGS...]            debug build (quick to build)
#   ./run.sh --release [ARGS...]  optimized build, as packaged
#
# The frontend in dist/ is embedded into the binary; no dev server is needed.
# ARGS go to maillet.

set -euo pipefail

repo="$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")"

profile=()
case "${1:-}" in
  -h | --help)
    sed -n '2,8s/^# \{0,1\}//p' "$0"
    exit 0
    ;;
  --release)
    profile=(--release)
    shift
    ;;
esac

command -v cargo >/dev/null || { echo "run.sh: cargo not found" >&2; exit 1; }

# A second start would only show the window of the running one, not this build.
# SPEX_CONFIG_DIR (tests) has an instance of its own.
if [[ -z "${SPEX_CONFIG_DIR:-}" ]] && pids="$(pgrep -x maillet)"; then
  echo "run.sh: Maillet is already running (PID ${pids//$'\n'/, }); this start would only show its window." >&2
  echo "        Save an open draft, quit Maillet from its tray menu and start again." >&2
  exit 1
fi

cd "$repo/src-tauri"
exec cargo run "${profile[@]}" -- "$@"
