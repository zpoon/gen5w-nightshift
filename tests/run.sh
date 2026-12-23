#!/bin/sh
# The scheduler against a pretend car (plain Java, no Android).
set -e
cd "$(dirname "$0")/.."
B=$(mktemp -d); trap 'rm -rf "$B"' EXIT
javac -encoding UTF-8 -Xlint:-options -source 8 -target 8 -d "$B" src/com/nemesis/nightshift/core/*.java src/com/nemesis/nightshift/Jobs.java tests/java/*.java
java -cp "$B" ShiftTest
java -cp "$B" com.nemesis.nightshift.JobsTest
