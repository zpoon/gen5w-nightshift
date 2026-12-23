#!/system/bin/sh
# The calls it needs are looked up by name when it runs; this only refuses a unit that isn't a Gen5W.
[ -f /system/framework/automotive.jar ] || { echo "This isn't a Gen5W head unit."; exit 1; }
exit 0
