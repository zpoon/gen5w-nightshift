#!/system/bin/sh
S=/data/nemesis/state/nightshift.hello
mkdir -p $S
echo "$(date) awake for $NIGHTSHIFT_JOB" >> $S/nights.txt
sh /data/nemesis/apps/nightshift/bin/nightshift check >> $S/nights.txt
