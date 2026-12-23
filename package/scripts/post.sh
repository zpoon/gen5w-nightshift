#!/system/bin/sh
STATE=${NS_STATE:-/data/nemesis/state/nightshift}
HOME_DIR=${NS_HOME:-/data/nemesis/apps/nightshift}
umask 022
mkdir -p "$STATE/jobs"
chmod 755 "$STATE" "$STATE/jobs" "$HOME_DIR/bin/nightshift" 2>/dev/null
# the owner's limits: written once, kept across updates
[ -f "$STATE/config" ] || cat "$HOME_DIR/config.default" > "$STATE/config"
exit 0
