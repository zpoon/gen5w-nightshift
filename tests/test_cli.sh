#!/bin/sh
# The scripts, with stand-ins for the unit's commands. NS_SH=mksh for the unit's shell.
set -e
cd "$(dirname "$0")/.."; P=$PWD/package; SH=${NS_SH:-sh}
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
export NS_STATE=$T/state NS_HOME=$T/home; mkdir "$T/home" "$T/b"; cp -R "$P/." "$T/home"
printf '#!/bin/sh\necho "$CLASSPATH|$*" >> %s/calls\n' "$T" > "$T/b/app_process"; printf '#!/bin/sh\necho 1\n' > "$T/b/getprop"; chmod +x "$T"/b/*
export PATH=$T/b:$PATH
no() { echo "FAILED: $1"; exit 1; }
$SH "$P/scripts/post.sh"; [ -f "$T/state/config" ] || no config
echo gap=45 > "$T/state/config"; $SH "$P/scripts/post.sh"; grep -q gap=45 "$T/state/config" || no "the owner's limits are kept"
echo at=07:00 > "$T/j"; N="$SH $T/home/bin/nightshift"
$N add my.pkg night "$T/j"; cmp "$T/j" "$T/state/jobs/my.pkg/night.job" || no add
$N add ../x night "$T/j" 2>/dev/null && no "a bad package name"; $N add my.pkg ../../x "$T/j" 2>/dev/null && no "a bad job name"; $N add my.pkg n /none 2>/dev/null && no "no file"
$N remove my.pkg night; [ ! -f "$T/state/jobs/my.pkg/night.job" ] || no remove
[ "$($N status)" = "not running yet" ] || no status
$SH "$P/svc/nightshift.sh"; grep -q "home/bin/nightshift.jar|/system/bin com.nemesis.nightshift.Main$" "$T/calls" || no service
$SH "$P/scripts/preun.sh"; grep -q "Main release$" "$T/calls" || no release
echo "scripts ok ($SH)"
