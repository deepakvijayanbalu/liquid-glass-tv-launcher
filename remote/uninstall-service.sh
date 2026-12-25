#!/usr/bin/env bash
set -euo pipefail

PLIST_LABEL="com.cleanyourtv.remote"
PLIST_PATH="$HOME/Library/LaunchAgents/${PLIST_LABEL}.plist"
UID_NUM="$(id -u)"

launchctl bootout "gui/${UID_NUM}" "$PLIST_PATH" 2>/dev/null || true
rm -f "$PLIST_PATH"
echo "Removed ${PLIST_LABEL} LaunchAgent."
