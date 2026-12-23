#!/system/bin/sh
# Nightshift's service: waits for Android, then becomes the scheduler (bin/nightshift.jar, plain
# Java run by app_process as root; there is no app).
export PATH=/data/nemesis/bin:/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin:$PATH
umask 022
HOME_DIR=${NS_HOME:-/data/nemesis/apps/nightshift}
while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done
export CLASSPATH=$HOME_DIR/bin/nightshift.jar
exec app_process /system/bin com.nemesis.nightshift.Main
