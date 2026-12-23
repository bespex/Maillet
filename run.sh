#!/usr/bin/env bash
# Start the Daylet desktop app as it is in the working tree (see desktop/run.sh).
#
#   ./run.sh [ARGS...]            with hot reload
#   ./run.sh --release [ARGS...]  optimized build, then start it
#
# ARGS go to daylet: --show opens the popover at once, --toggle shows or hides it.
exec "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/desktop/run.sh" "$@"
