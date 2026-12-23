#!/usr/bin/env bash
# Start the Maillet desktop app as it is in the working tree (see desktop/run.sh).
#
#   ./run.sh [ARGS...]            debug build, then start it; no hot reload
#   ./run.sh --release [ARGS...]  optimized build, then start it
#
# Quit a running Maillet first.
exec "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/desktop/run.sh" "$@"
