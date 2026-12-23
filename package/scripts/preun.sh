#!/system/bin/sh
# Gives back the wake timer and the power hold if they're ours. The state folder stays (an update
# runs this too): the jobs and limits are there.
HOME_DIR=${NS_HOME:-/data/nemesis/apps/nightshift}
sh "$HOME_DIR/bin/nightshift" release
exit 0
